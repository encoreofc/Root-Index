package com.hermessu.app.data.server

import com.hermessu.app.data.device.DeviceIdentity
import com.hermessu.app.data.extract.PartitionCatalog
import com.hermessu.app.data.extract.PartitionExtractor
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/**
 * What may be shared with the RootIndex server, and how the conversation about it is written and read.
 *
 * Pure Kotlin, no phone and no network, so unit tests reach all of it. The allow-list below is a copy of
 * the Worker's own (`PARTS` and `partInfo` in worker.js): the Worker throws a whole report away when one
 * partition is not on its list, so the app must never offer one that is not.
 *
 * Identity and calibration partitions, user data, the system partitions and everything not named below can never be shared:
 * they are not on the list, so [pick] never returns them.
 */
object UploadRules {

    /**
     * Largest image the Worker accepts: what R2 takes in one PUT (about 4.99 GiB). Up to 95 MB the file goes
     * through the Worker; anything bigger goes straight to R2 on an address the Worker hands out, because
     * Cloudflare's free plan takes a request body of at most 100 MB (the server decides which way, per file).
     */
    const val MAX_RAW = 5_000_000_000L

    const val MAX_PARTS = 64

    /** Free space the phone must keep beyond the file itself while it is read into the app's cache. */
    const val SPARE_BYTES = 200_000_000L

    /** Groups of the partition table that may be shared at all (the name must also be on the list below). */
    private val SHAREABLE = setOf(
        PartitionCatalog.Group.BOOT,
        PartitionCatalog.Group.BOOTLOADER,
        PartitionCatalog.Group.FIRMWARE
    )

    /**
     * Bootloader and firmware images: the same bytes on every phone of one build. No common header exists, so
     * only size and SHA-256 are checked. Copy of `OPEN_NAMES` / `OPEN_PREFIX` / `isOpen` in worker.js.
     * Identity and calibration (efs, persist, modemst*, nvram...), user data and the system partitions are not here.
     */
    private val OPEN_NAMES = setOf(
        "xbl", "xbl_config", "abl", "aboot", "sbl1", "sbl2", "sbl3", "rpm", "tz", "hyp", "devcfg", "keymaster", "cmnlib", "cmnlib64",
        "qupfw", "uefisecapp", "imagefv", "multiimgoem", "multiimgqti", "lk", "lk2", "preloader", "bootloader", "bl1", "bl2", "bl31",
        "sspm", "pi_img", "gz", "aop", "aop_config", "shrm", "featenabler", "toolsfv", "uefi",
        "modem", "radio", "bluetooth", "dsp", "adsp", "cdsp", "slpi", "mdm", "apdp", "msadp", "splash", "logo", "non-hlos",
        "firmware", "scp", "apusys", "spmfw", "mcupm", "dpm"
    )
    private val OPEN_PREFIX = Regex("(xbl|sbl|tee|fw_|md1|md3|cam_vpu)[a-z0-9_.+-]*")

    private val ANDROID = "ANDROID!".toByteArray(Charsets.US_ASCII)
    private val VENDOR = "VNDRBOOT".toByteArray(Charsets.US_ASCII)
    private val AVB = "AVB0".toByteArray(Charsets.US_ASCII)
    private val DTBO = byteArrayOf(0xd7.toByte(), 0xb7.toByte(), 0xab.toByte(), 0x1e)

    private val SLOT_SUFFIX = Regex("_(a|b)$")
    private val VBMETA = Regex("vbmeta(_[a-z0-9]+){0,3}")
    private val HEX64 = Regex("[0-9a-f]{64}")

    /** Partitions whose ramdisk a root tool can modify. These get the "already patched?" check. */
    private val ROOT_PATCHABLE = setOf("boot", "init_boot", "recovery")

    /** The vbmeta header: libavb flags, a big-endian 32-bit number at this offset, 0 on a stock image. */
    private const val VBMETA_FLAGS_AT = 120

    /** "boot_a" becomes "boot". Same rule as the server's `normPart`. */
    fun partOf(node: String): String = node.trim().lowercase(Locale.ROOT).replace(SLOT_SUFFIX, "")

    /** The first bytes a file of this partition must start with, or null when it may not be shared at all. */
    fun magicOf(part: String): ByteArray? = when (part) {
        "boot", "init_boot", "recovery" -> ANDROID
        "vendor_boot", "vendor_kernel_boot" -> VENDOR
        "dtbo" -> DTBO
        else -> if (VBMETA.matches(part)) AVB else null
    }

    /** A bootloader or firmware image: shared with size and hash checks only. */
    fun isOpen(part: String): Boolean = (part in OPEN_NAMES || OPEN_PREFIX.matches(part)) && !part.contains("dump")

    fun allowed(part: String): Boolean = magicOf(part) != null || isOpen(part)

    fun magicMatches(part: String, head: ByteArray): Boolean {
        if (isOpen(part)) return true
        val magic = magicOf(part) ?: return false
        return head.size >= magic.size && magic.indices.all { head[it] == magic[it] }
    }

    fun isRootPatchable(part: String): Boolean = part in ROOT_PATCHABLE

    fun isVbmeta(part: String): Boolean = VBMETA.matches(part)

    /**
     * True when the vbmeta [head] still has its flags at 0. A vbmeta that was changed to switch verification
     * off (the usual step when rooting) is not the manufacturer's file and must not be shared.
     */
    fun vbmetaFlagsClear(head: ByteArray): Boolean {
        if (head.size < VBMETA_FLAGS_AT + 4) return false
        for (i in 0 until 4) if (head[VBMETA_FLAGS_AT + i].toInt() != 0) return false
        return true
    }

    // ───────────────────────────── choosing ─────────────────────────────

    class Picked(val node: String, val part: String, val sha256: String, val size: Long)

    class Skip(val node: String, val reason: String)

    class Selection(val picked: List<Picked>, val skipped: List<Skip>)

    /**
     * From the partitions just saved, the ones that may be offered: boot chain, bootloader and firmware only, the
     * slot that is running, saved and compared with the partition, on the server's list, and of a size it accepts.
     * Everything in those groups that is left out comes back in [Selection.skipped] with the reason. Other
     * partitions (identity, user data, system) are not mentioned at all.
     */
    fun pick(items: List<PartitionExtractor.Item>, activeSlot: String): Selection {
        val picked = ArrayList<Picked>()
        val skipped = ArrayList<Skip>()
        val seen = HashSet<String>()
        for (item in items) {
            val p = item.partition
            if (p.group !in SHAREABLE) continue
            val part = partOf(p.node)
            if (!allowed(part)) {
                skipped += Skip(p.node, "Not on the list of partitions that can be shared.")
                continue
            }
            if (p.slot.isNotEmpty() && p.slot != activeSlot) {
                skipped += Skip(p.node, "This slot is not the one running, so it is not shared.")
                continue
            }
            val sha = item.sha256
            if (item.outcome != PartitionExtractor.Outcome.OK || sha == null || !HEX64.matches(sha)) {
                skipped += Skip(p.node, "Only a copy that was saved and checked is shared.")
                continue
            }
            val size = p.size
            if (size == null || size < 1L || size > MAX_RAW) {
                skipped += Skip(p.node, "The size is not one the server accepts.")
                continue
            }
            if (!seen.add(part)) {
                skipped += Skip(p.node, "Another copy of this partition is already in the list.")
                continue
            }
            if (picked.size >= MAX_PARTS) {
                skipped += Skip(p.node, "Too many files for one upload.")
                continue
            }
            picked += Picked(p.node, part, sha, size)
        }
        return Selection(picked, skipped)
    }

    // ───────────────────────────── choosing, straight from the phone ─────────────────────────────

    /** A partition to read live: its hash is not known yet, it is computed while the bytes are read. */
    class LivePick(val node: String, val part: String, val path: String, val size: Long)

    class LiveSelection(val picked: List<LivePick>, val skipped: List<Skip>)

    /**
     * Same rules as [pick], for sharing straight from the running phone without saving anything first:
     * boot chain, bootloader and firmware only, the running slot only, on the server's list, a size it accepts, and a path that is a
     * block device (nothing else is ever read through su). [partitions] is the whole partition table.
     */
    fun pickLive(partitions: List<PartitionCatalog.Partition>, activeSlot: String): LiveSelection {
        val picked = ArrayList<LivePick>()
        val skipped = ArrayList<Skip>()
        val seen = HashSet<String>()
        for (p in partitions) {
            if (p.group !in SHAREABLE) continue
            val part = partOf(p.node)
            if (!allowed(part)) {
                skipped += Skip(p.node, "Not on the list of partitions that can be shared.")
                continue
            }
            if (p.slot.isNotEmpty() && p.slot != activeSlot) {
                skipped += Skip(p.node, "This slot is not the one running, so it is not shared.")
                continue
            }
            if (!p.path.startsWith("/dev/block/") || p.path.contains("..")) {
                skipped += Skip(p.node, "This is not a block device the app reads.")
                continue
            }
            val size = p.size
            if (size == null || size < 1L || size > MAX_RAW) {
                skipped += Skip(p.node, "The size is not one the server accepts.")
                continue
            }
            if (!seen.add(part)) {
                skipped += Skip(p.node, "Another copy of this partition is already in the list.")
                continue
            }
            if (picked.size >= MAX_PARTS) {
                skipped += Skip(p.node, "Too many files for one upload.")
                continue
            }
            picked += LivePick(p.node, part, p.path, size)
        }
        return LiveSelection(picked, skipped)
    }

    // ───────────────────────────── talking to the server ─────────────────────────────

    class Declared(val part: String, val sha256: String, val size: Long)

    /**
     * The body of `POST /v1/report`. Part names and hashes are plain ASCII, so nothing needs escaping. The
     * identity carries what the phone says about its bootloader ([ShareGate.Proof]); the server refuses a
     * report without it.
     */
    fun reportJson(identity: DeviceIdentity, images: List<Declared>, proof: ShareGate.Proof): String =
        "{\"identity\":" + identity.toJson().removeSuffix("}") +
            ",\"bootloader_locked\":" + proof.locked + ",\"verified_boot\":\"" + proof.verifiedBoot + "\"}" +
            ",\"images\":[" +
            images.joinToString(",") { "{\"part\":\"${it.part}\",\"sha256\":\"${it.sha256}\",\"size\":${it.size}}" } +
            "]}"

    /**
     * One image of the report reply. [status] is the server's word: upload, have, counted, voted, full, too_big or
     * revoked. A small file is uploaded to [uploadPath] on the server. A big one is sent to [putUrl] (an address on
     * R2) and then [finishPath] is called on the server.
     */
    class Answer(
        val part: String,
        val sha256: String,
        val status: String,
        val uploadPath: String?,
        val putUrl: String? = null,
        val finishPath: String? = null
    )

    /** Only an R2 address of the form https://<32 hex>.r2.cloudflarestorage.com/... is ever sent bytes. */
    private val R2_URL = Regex("https://[0-9a-f]{32}\\.r2\\.cloudflarestorage\\.com/[A-Za-z0-9._~/%-]{1,300}\\?[A-Za-z0-9._~%&=-]{1,2000}")

    /** Null when [text] is not a `/v1/report` reply. */
    fun parseReport(text: String): List<Answer>? {
        try {
            val list = JSONObject(text).optJSONArray("images") ?: return null
            val out = ArrayList<Answer>()
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val path = o.optString("upload_url", "")
                val put = o.optString("put_url", "")
                val finish = o.optString("finish_url", "")
                out += Answer(
                    part = o.optString("part", ""),
                    sha256 = o.optString("sha256", ""),
                    status = o.optString("status", ""),
                    // The path is joined to the app's fixed server address, never used as an address itself.
                    uploadPath = path.takeIf { it.startsWith("/v1/blob/") },
                    putUrl = put.takeIf { R2_URL.matches(it) },
                    finishPath = finish.takeIf { it.startsWith("/v1/finish/") }
                )
            }
            return out
        } catch (_: JSONException) {
            return null
        }
    }

    class Ack(val tier: String, val installs: Int, val networks: Int)

    /** Null when [text] is not the reply of a finished `PUT /v1/blob/...`. */
    fun parseAck(text: String): Ack? {
        try {
            val o = JSONObject(text)
            if (!o.optBoolean("ok", false)) return null
            return Ack(o.optString("tier", ""), o.optInt("installs", 0), o.optInt("networks", 0))
        } catch (_: JSONException) {
            return null
        }
    }

    /** The server's error code in words. Unknown codes are shown as they are. */
    fun errorText(code: String, detail: String? = null): String = when {
        code == "rate_limited" -> "Too many uploads from this phone or network. Try again later."
        code == "hash_mismatch" -> "The server computed a different SHA-256, so it refused the file."
        code == "size_mismatch" || code == "size_conflict" -> "The server disagrees about the file size."
        code == "bad_magic" -> "The server did not recognise the file header."
        code == "vbmeta_modified" -> "The server saw that this vbmeta has been changed."
        code == "storage_full" -> "The server's free storage is full. Nothing more is accepted for now."
        code == "checksum_missing" -> "Storage did not report a SHA-256 for the file, so the server could not confirm it and deleted it."
        code == "not_uploaded" -> "The server did not find the file in storage after the upload."
        code == "r2_baddigest" || code == "r2_invaliddigest" || code == "r2_xamzcontentsha256mismatch" ->
            "Storage computed a different SHA-256, so it refused the file."
        code == "r2_requestexpired" || code == "r2_expiredtoken" || code == "r2_accessdenied" ->
            "The upload address expired or was refused. Start again."
        code.startsWith("r2_") -> "Storage refused the file: ${code.removePrefix("r2_")}."
        code == "not_temp_root_source" -> "The server only accepts files from phones with a locked bootloader and green verified boot."
        code == "bad_ticket" -> "The upload permission expired. Start again."
        code == "too_large" -> "The file is larger than the server accepts."
        code == "revoked" -> "The server has withdrawn this file."
        code == "partition_not_allowed" -> "The server does not accept this partition" + (detail?.let { ": $it" } ?: ".")
        code.startsWith("http_5") ->
            "The server stopped while handling the file. On Cloudflare's free plan a large file can pass its CPU limit."
        else -> "The server refused it: $code."
    }
}
