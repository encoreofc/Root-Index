package com.hermessu.app.data.server

import android.content.Context
import com.hermessu.app.data.device.BootImageKind
import com.hermessu.app.data.device.BootState
import com.hermessu.app.data.device.DeviceIdentity
import com.hermessu.app.data.extract.PartitionCatalog
import com.hermessu.app.data.extract.PartitionExtractor
import com.hermessu.app.data.su.RootShell
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Shares the boot-chain, bootloader and firmware files with the RootIndex server. Blocking: call from a
 * background thread. Nothing here is started without the person pressing the button.
 *
 * Every file goes through the same gate before the server hears about it:
 *  1. it is read again through `su` and must hash to exactly what the extraction recorded,
 *  2. it must start with the header bytes its partition has,
 *  3. a vbmeta image must still have its flags at 0 (the manufacturer's file, not one prepared for rooting),
 *  4. a boot, init_boot or recovery image must be recognised as stock: one that already carries Magisk or
 *     KernelSU is never sent, and one that cannot be unpacked is not sent either.
 * Only then is it announced with `POST /v1/report` and, when the server asks for it, uploaded.
 *
 * The files are read through root, not straight from storage: root wrote them, and an app cannot count on
 * being allowed to read a file another uid created on shared storage. The working copies live in the app's
 * private cache and are deleted at the end, whatever happens.
 */
object Contribute {

    sealed interface State {
        data object Idle : State
        data class Working(val text: String) : State
        data class Done(val results: List<Result>) : State
        data class Failed(val message: String) : State
    }

    enum class Outcome { UPLOADED, ALREADY_HAVE, ALREADY_COUNTED, SKIPPED, FAILED }

    class Result(val node: String, val outcome: Outcome, val note: String)

    private class Staged(val pick: UploadRules.Picked, val file: File)

    /** The phone must be one that may share at all (locked bootloader, green verified boot): see [ShareGate]. */
    private fun shareProblem(): Pair<ShareGate.Proof?, String?> = when (val v = ShareGate.readThisPhone()) {
        is ShareGate.Verdict.Allowed -> v.proof to null
        is ShareGate.Verdict.Refused -> null to v.why
    }

    private fun identityProblem(identity: DeviceIdentity): String? = when {
        !identity.usable -> "This phone's build details could not be read: no fingerprint or model."
        !identity.hasDigest ->
            "This phone does not show its vbmeta digest, so its files cannot be filed under one exact build. " +
                "Nothing was sent."
        else -> null
    }

    /** Shares files that were saved by an extraction. */
    fun run(
        context: Context,
        api: ApiClient,
        identity: DeviceIdentity,
        folder: String,
        items: List<PartitionExtractor.Item>,
        activeSlot: String,
        onStep: (String) -> Unit
    ): State {
        identityProblem(identity)?.let { return State.Failed(it) }
        val (proof, refused) = shareProblem()
        if (proof == null) return State.Failed(refused ?: "This phone may not share files.")
        val selection = UploadRules.pick(items, activeSlot)
        val results = ArrayList<Result>()
        for (s in selection.skipped) results += Result(s.node, Outcome.SKIPPED, s.reason)
        if (selection.picked.isEmpty()) {
            return if (results.isEmpty()) {
                State.Failed("None of the saved files can be shared. Only boot, bootloader and firmware partitions of the running slot can.")
            } else {
                State.Done(results)
            }
        }

        val work = File(context.cacheDir, "contribute-${System.nanoTime()}")
        work.deleteRecursively()
        if (!work.mkdirs()) return State.Failed("The app's private folder could not be used.")
        try {
            // 1. Read and check each file. Nothing has been sent yet.
            val staged = ArrayList<Staged>()
            for ((i, pick) in selection.picked.withIndex()) {
                onStep("Checking ${pick.node} (${i + 1} of ${selection.picked.size})")
                val path = "$folder/${PartitionCatalog.safeName(pick.node)}.img"
                val why = stage(context, pick, path, work, staged)
                if (why != null) results += Result(pick.node, Outcome.SKIPPED, why)
            }
            if (staged.isEmpty()) return State.Done(results)
            return send(api, identity, proof, staged, results, onStep)
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * Shares the boot, bootloader and firmware partitions of the running slot straight from the partitions, through su. Nothing is saved
     * to the phone's storage: each partition is read into the app's private cache, checked,
     * and the cache is emptied at the end. Works with any root that lets this app run `su`, temporary or not.
     */
    fun runLive(
        context: Context,
        api: ApiClient,
        identity: DeviceIdentity,
        partitions: List<PartitionCatalog.Partition>,
        activeSlot: String,
        onStep: (String) -> Unit
    ): State {
        identityProblem(identity)?.let { return State.Failed(it) }
        val (proof, refused) = shareProblem()
        if (proof == null) return State.Failed(refused ?: "This phone may not share files.")
        val selection = UploadRules.pickLive(partitions, activeSlot)
        val results = ArrayList<Result>()
        for (s in selection.skipped) results += Result(s.node, Outcome.SKIPPED, s.reason)
        if (selection.picked.isEmpty()) {
            return if (results.isEmpty()) {
                State.Failed("No boot, bootloader or firmware partition of the running slot was found on this phone.")
            } else {
                State.Done(results)
            }
        }

        val work = File(context.cacheDir, "contribute-${System.nanoTime()}")
        work.deleteRecursively()
        if (!work.mkdirs()) return State.Failed("The app's private folder could not be used.")
        try {
            val staged = ArrayList<Staged>()
            for ((i, pick) in selection.picked.withIndex()) {
                onStep("Reading ${pick.node} (${i + 1} of ${selection.picked.size})")
                val why = stageLive(context, pick, work, staged)
                if (why != null) results += Result(pick.node, Outcome.SKIPPED, why)
            }
            if (staged.isEmpty()) return State.Done(results)
            return send(api, identity, proof, staged, results, onStep)
        } finally {
            work.deleteRecursively()
        }
    }

    /** Announces the staged files to the server and sends the ones it asks for. */
    private fun send(
        api: ApiClient,
        identity: DeviceIdentity,
        proof: ShareGate.Proof,
        staged: List<Staged>,
        results: MutableList<Result>,
        onStep: (String) -> Unit
    ): State {
        // Tell the server what there is. It answers, per file, whether it wants the bytes.
        onStep("Telling the server")
        val declared = staged.map { UploadRules.Declared(it.pick.part, it.pick.sha256, it.pick.size) }
        val body = UploadRules.reportJson(identity, declared, proof)
        val answers = when (val reply = api.post("/v1/report", body)) {
            is ApiClient.Reply.Ok -> UploadRules.parseReport(reply.body)
                ?: return State.Failed("The server's reply was not understood.")
            is ApiClient.Reply.Error -> return State.Failed(UploadRules.errorText(reply.code, reply.detail))
            is ApiClient.Reply.Offline -> return State.Failed("Could not reach the server: ${reply.reason}")
        }

        // Send what it asked for.
        for ((i, st) in staged.withIndex()) {
            val node = st.pick.node
            val answer = answers.firstOrNull { it.part == st.pick.part && it.sha256 == st.pick.sha256 }
            results += when (answer?.status) {
                "have" -> Result(node, Outcome.ALREADY_HAVE, "The server already holds this file and it is confirmed.")
                "counted" -> Result(node, Outcome.ALREADY_COUNTED, "Your earlier upload of this file already counts.")
                "revoked" -> Result(node, Outcome.SKIPPED, "The server has withdrawn this file.")
                "full" -> Result(node, Outcome.SKIPPED, "The server's free storage is full, so this file was not taken.")
                "too_big" ->
                    Result(node, Outcome.SKIPPED, "The server is not set up for files this big yet (needs the R2 settings in the Worker).")
                "voted" -> Result(node, Outcome.ALREADY_COUNTED, "The server already holds this big file; your report was counted without sending it again.")
                "upload" -> {
                    val path = answer?.uploadPath
                    val put = answer?.putUrl
                    val finish = answer?.finishPath
                    when {
                        put != null && finish != null -> {
                            onStep("Uploading ${st.pick.node} (${i + 1} of ${staged.size}), straight to storage")
                            uploadDirect(api, node, put, finish, st)
                        }
                        path != null -> {
                            onStep("Uploading ${st.pick.node} (${i + 1} of ${staged.size})")
                            upload(api, node, path, st.file)
                        }
                        else -> Result(node, Outcome.FAILED, "The server's reply had no upload address.")
                    }
                }
                else -> Result(node, Outcome.FAILED, "The server did not say what to do with this file.")
            }
        }
        return State.Done(results)
    }

    private fun upload(api: ApiClient, node: String, path: String, file: File): Result =
        when (val reply = api.putFile(path, file)) {
            is ApiClient.Reply.Ok -> ackResult(node, reply.body)
            is ApiClient.Reply.Error -> Result(node, Outcome.FAILED, UploadRules.errorText(reply.code, reply.detail))
            is ApiClient.Reply.Offline -> Result(node, Outcome.FAILED, "Could not reach the server: ${reply.reason}")
        }

    /**
     * A file too big for the Worker: the bytes go straight to R2 (which checks the SHA-256 it was told to expect),
     * then the Worker is asked to check what arrived and count it.
     */
    private fun uploadDirect(api: ApiClient, node: String, putUrl: String, finishPath: String, st: Staged): Result {
        when (val sent = api.putFileDirect(putUrl, st.file, st.pick.sha256)) {
            is ApiClient.Reply.Ok -> Unit
            is ApiClient.Reply.Error -> return Result(node, Outcome.FAILED, UploadRules.errorText(sent.code, sent.detail))
            is ApiClient.Reply.Offline -> return Result(node, Outcome.FAILED, "Could not reach the storage: ${sent.reason}")
        }
        return when (val done = api.post(finishPath, "{}")) {
            is ApiClient.Reply.Ok -> ackResult(node, done.body)
            is ApiClient.Reply.Error -> Result(node, Outcome.FAILED, UploadRules.errorText(done.code, done.detail))
            is ApiClient.Reply.Offline -> Result(node, Outcome.FAILED, "Could not reach the server: ${done.reason}")
        }
    }

    private fun ackResult(node: String, body: String): Result {
        val ack = UploadRules.parseAck(body) ?: return Result(node, Outcome.FAILED, "The server's reply was not understood.")
        val phones = if (ack.installs == 1) "1 phone has" else "${ack.installs} phones have"
        val tier = if (ack.tier == "confirmed") "confirmed" else "unverified until more phones send the same file"
        return Result(node, Outcome.UPLOADED, "Stored: $tier. $phones sent it.")
    }

    /** The phone must have room for a working copy of the file in the app's cache, and some to spare. */
    private fun noRoomFor(context: Context, size: Long): String? =
        if (context.cacheDir.usableSpace < size + UploadRules.SPARE_BYTES) {
            "Not enough free space on the phone to read this file (needs ${PartitionCatalog.formatSize(size + UploadRules.SPARE_BYTES)} free)."
        } else {
            null
        }

    /**
     * Runs one saved file through the gate. Returns null and adds it to [out] when it passed, or the reason
     * it did not (shown to the person as "Skipped").
     */
    private fun stage(
        context: Context,
        pick: UploadRules.Picked,
        path: String,
        work: File,
        out: MutableList<Staged>
    ): String? {
        noRoomFor(context, pick.size)?.let { return it }
        val raw = File(work, "${pick.part}.raw")
        val copy = copyThroughRoot(path, raw)
            ?: return "The saved file could not be read again."
        if (copy.bytes != pick.size || copy.sha256 != pick.sha256) {
            raw.delete()
            return "The saved file is no longer the one that was checked."
        }
        return checkAndPack(context, pick, copy, raw, work, out)
    }

    /**
     * Reads one partition live and runs it through the same gate. The hash is that of the bytes that were
     * read, which are the bytes that are sent. The partition must come out at exactly the
     * size the partition table gave.
     */
    private fun stageLive(
        context: Context,
        live: UploadRules.LivePick,
        work: File,
        out: MutableList<Staged>
    ): String? {
        noRoomFor(context, live.size)?.let { return it }
        val raw = File(work, "${live.part}.raw")
        val copy = copyThroughRoot(live.path, raw)
            ?: return "The partition could not be read through su. Some root setups do not let apps read block devices."
        if (copy.bytes != live.size) {
            raw.delete()
            return "Only ${copy.bytes} of ${live.size} bytes could be read."
        }
        val pick = UploadRules.Picked(live.node, live.part, copy.sha256, copy.bytes)
        return checkAndPack(context, pick, copy, raw, work, out)
    }

    /**
     * The gate every file passes, saved or live: header, vbmeta flags, stock check. The file is sent as it
     * is (the server's storage checks its SHA-256 while receiving it), so on success the working copy stays
     * until the end of the run; on any refusal it is deleted at once.
     */
    private fun checkAndPack(
        context: Context,
        pick: UploadRules.Picked,
        copy: Copied,
        raw: File,
        work: File,
        out: MutableList<Staged>
    ): String? {
        var kept = false
        try {
            if (!UploadRules.magicMatches(pick.part, copy.head)) {
                return "The file does not start with the header a ${pick.part} image has."
            }
            if (UploadRules.isVbmeta(pick.part) && !UploadRules.vbmetaFlagsClear(copy.head)) {
                return "This vbmeta has been changed (verification flags are set), so it is not the manufacturer's file."
            }
            if (UploadRules.isRootPatchable(pick.part)) {
                when (BootState.classify(context, raw)) {
                    BootImageKind.STOCK -> Unit
                    BootImageKind.PATCHED -> return "This image already carries a root tool. Only stock images are shared."
                    BootImageKind.UNKNOWN -> return "Could not tell whether this image is stock, so it is not shared."
                }
            }
            if (raw.length() > UploadRules.MAX_RAW) return "The file is larger than the server accepts."
            out += Staged(pick, raw)
            kept = true
            return null
        } finally {
            if (!kept) raw.delete()
        }
    }

    private class Copied(val bytes: Long, val sha256: String, val head: ByteArray)

    /**
     * `cat` through su into [to], hashing as it goes. Null when su fails, the file is bigger than the server
     * takes, or the stream ends badly. su's own messages go to the same stream, so a hash that does not match
     * is the signal that something other than the file came through.
     */
    private fun copyThroughRoot(path: String, to: File): Copied? {
        val process = try {
            RootShell.command("cat ${PartitionExtractor.sh(path)} 2>/dev/null").start()
        } catch (_: Exception) {
            return null
        }
        val md = MessageDigest.getInstance("SHA-256")
        val head = ByteArray(HEAD)
        var headLen = 0
        var total = 0L
        try {
            process.inputStream.use { input ->
                FileOutputStream(to).use { file ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        file.write(buf, 0, n)
                        md.update(buf, 0, n)
                        if (headLen < HEAD) {
                            val k = minOf(HEAD - headLen, n)
                            System.arraycopy(buf, 0, head, headLen, k)
                            headLen += k
                        }
                        total += n
                        if (total > UploadRules.MAX_RAW) {
                            process.destroyForcibly()
                            return null
                        }
                    }
                }
            }
            if (!process.waitFor(30L, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return null
            }
            if (process.exitValue() != 0) return null
        } catch (_: Exception) {
            process.destroyForcibly()
            return null
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        return Copied(total, sha, head.copyOf(headLen))
    }

    private const val BUFFER = 64 * 1024
    private const val HEAD = 256
}
