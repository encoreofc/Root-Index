package com.hermessu.app.data.extract

import com.hermessu.app.data.extract.PartitionCatalog.Entry
import com.hermessu.app.data.extract.PartitionCatalog.Origin
import com.hermessu.app.data.extract.PartitionCatalog.Partition
import com.hermessu.app.data.su.RootShell
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Reads the partitions of THIS phone out to files through `su`.
 *
 * Everything that touches the phone goes through one door, [exec] / [runLong], so the rest is plain
 * text handling that the unit tests can reach: [parseScan], [parseSha], [sumsText], [manifestText].
 *
 * Root writes the files, so each one is `chmod`-ed afterwards and progress, hashes and the manifest are
 * read back through root too: an app cannot count on seeing files another uid created on shared storage.
 */
object PartitionExtractor {

    const val DEFAULT_BASE = "/storage/emulated/0/Download"

    private const val PID_FILE = "/data/local/tmp/rootindex-extract.pid"
    private const val SCAN_SECONDS = 60L
    private const val POLL_MILLIS = 700L

    enum class Phase(val label: String) {
        COPY("Copying"),
        HASH("Computing SHA-256"),
        VERIFY("Comparing with the partition")
    }

    /**
     * OK: saved, and matches the partition when checking is on. NOT_CONFIRMED: saved, but a hash or the
     * comparison could not be made. MISMATCH: saved, but differs from the partition. FAILED / CANCELLED:
     * nothing was kept.
     */
    enum class Outcome { OK, NOT_CONFIRMED, MISMATCH, FAILED, CANCELLED }

    data class Item(
        val partition: Partition,
        val outcome: Outcome,
        val sha256: String?,
        val detail: String?
    ) {
        val saved: Boolean
            get() = outcome == Outcome.OK || outcome == Outcome.NOT_CONFIRMED || outcome == Outcome.MISMATCH
    }

    /** [copied] is the bytes of the current partition written so far, [doneBytes] those of finished ones. */
    data class Progress(
        val partition: Partition,
        val phase: Phase,
        val copied: Long,
        val doneBytes: Long,
        val totalBytes: Long,
        val index: Int,
        val total: Int
    )

    data class Info(val model: String, val fingerprint: String, val slot: String, val time: Long)

    class RunResult(val items: List<Item>, val cancelled: Boolean, val manifestSaved: Boolean)

    sealed interface ScanResult {
        data class Ready(val scan: PartitionCatalog.Scan) : ScanResult
        data class NoRoot(val detail: String?) : ScanResult
        data class Failed(val reason: String) : ScanResult
    }

    /** Stops a run from another thread: marks it, then kills the copy or hash that is running right now. */
    class Cancel {
        @Volatile
        var requested: Boolean = false
            private set

        @Volatile
        internal var hook: (() -> Unit)? = null

        fun cancel() {
            requested = true
            val h = hook
            if (h != null) Thread { runCatching { h() } }.start()
        }
    }

    // ───────────────────────────── scanning ─────────────────────────────

    /**
     * One line per node: `P|B|name|size|path` for /dev/block/by-name, `P|M|...` for logical partitions
     * mapped from super. The character § stands for a dollar sign, so Kotlin does not try to read the
     * shell variables as its own templates; it is swapped back before the script runs.
     */
    private val SCAN_SCRIPT = """
        dir=
        for d in /dev/block/by-name /dev/block/bootdevice/by-name /dev/block/platform/*/by-name /dev/block/platform/*/*/by-name; do
          if [ -d "§d" ]; then dir="§d"; break; fi
        done
        if [ -n "§dir" ]; then
          for f in "§dir"/*; do
            [ -e "§f" ] || continue
            n="§{f##*/}"
            s="§(blockdev --getsize64 "§f" 2>/dev/null)"
            echo "P|B|§n|§s|§f"
          done
        fi
        for f in /dev/block/mapper/*; do
          [ -e "§f" ] || continue
          n="§{f##*/}"
          if [ "§n" = control ]; then continue; fi
          s="§(blockdev --getsize64 "§f" 2>/dev/null)"
          echo "P|M|§n|§s|§f"
        done
    """.trimIndent().replace('§', '$')

    /** Reads the partition table. Blocking; call from a background thread. */
    fun scan(baseDir: String = DEFAULT_BASE): ScanResult {
        val id = exec("id", SCAN_SECONDS)
        if (!(id.ok && Regex("""(^|\n)uid=0\(""").containsMatchIn(id.output))) {
            return ScanResult.NoRoot(id.output.trim().ifBlank { null }?.take(160))
        }
        val out = exec(SCAN_SCRIPT, SCAN_SECONDS)
        val entries = parseScan(out.output)
        if (entries.isEmpty()) {
            return ScanResult.Failed("No partitions were found under /dev/block on this phone.")
        }
        return ScanResult.Ready(PartitionCatalog.build(entries, slotSuffix(), freeBytes(baseDir)))
    }

    fun parseScan(output: String): List<Entry> = output.lineSequence().mapNotNull { raw ->
        val line = raw.trim()
        if (!line.startsWith("P|")) return@mapNotNull null
        val f = line.split('|', limit = 5)
        if (f.size < 5 || f[2].isEmpty()) return@mapNotNull null
        val origin = when (f[1]) {
            "B" -> Origin.BLOCK
            "M" -> Origin.MAPPER
            else -> return@mapNotNull null
        }
        Entry(f[2], f[3].trim().toLongOrNull(), origin, f[4])
    }.toList()

    /** Free bytes where [path] will be written: asks the nearest folder that already exists. */
    fun freeBytes(path: String): Long? {
        var f: File? = File(path)
        while (f != null && !f.exists()) f = f.parentFile
        return f?.usableSpace?.takeIf { it > 0L }
    }

    fun defaultFolder(model: String, millis: Long, base: String = DEFAULT_BASE): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(millis))
        val name = PartitionCatalog.safeName(model.ifBlank { "phone" })
        return "$base/RootIndex/$name-$stamp"
    }

    // ───────────────────────────── running ─────────────────────────────

    /**
     * Copies each of [list] to `<outDir>/<node>.img`, hashes it and, when [verify] is on, hashes the
     * partition again and compares. Blocking. [onProgress] fires about once a second while copying and at
     * every phase change, [onItem] once per finished partition. Stops early, without error, on [cancel].
     */
    fun run(
        list: List<Partition>,
        outDir: String,
        verify: Boolean,
        info: Info,
        cancel: Cancel,
        onProgress: (Progress) -> Unit,
        onItem: (Item) -> Unit
    ): RunResult {
        val items = ArrayList<Item>()
        cancel.hook = { exec("kill -9 \$(cat ${sh(PID_FILE)}) 2>/dev/null", 10L) }
        try {
            val made = exec("mkdir -p ${sh(outDir)} && chmod 777 ${sh(outDir)}", 20L)
            if (!made.ok) {
                val why = lastLine(made.output) ?: "The folder could not be created."
                for (p in list) {
                    val item = Item(p, Outcome.FAILED, null, why)
                    items += item
                    onItem(item)
                }
                return RunResult(items, false, false)
            }

            val totalBytes = list.sumOf { it.size ?: 0L }
            var done = 0L
            for ((index, p) in list.withIndex()) {
                if (cancel.requested) break
                val item = extractOne(p, index, list.size, done, totalBytes, outDir, verify, cancel, onProgress)
                items += item
                onItem(item)
                done += p.size ?: 0L
                if (item.outcome == Outcome.CANCELLED) break
            }

            val manifestSaved = items.any { it.saved } && writeManifest(outDir, info, items, verify)
            return RunResult(items, cancel.requested, manifestSaved)
        } finally {
            cancel.hook = null
            exec("rm -f ${sh(PID_FILE)}", 10L)
        }
    }

    private fun extractOne(
        p: Partition,
        index: Int,
        total: Int,
        doneBytes: Long,
        totalBytes: Long,
        outDir: String,
        verify: Boolean,
        cancel: Cancel,
        onProgress: (Progress) -> Unit
    ): Item {
        val file = "$outDir/${PartitionCatalog.safeName(p.node)}.img"
        fun report(phase: Phase, copied: Long) =
            onProgress(Progress(p, phase, copied, doneBytes, totalBytes, index, total))

        fun drop(outcome: Outcome, detail: String?): Item {
            exec("rm -f ${sh(file)}", 20L)
            return Item(p, outcome, null, detail)
        }

        // copy
        report(Phase.COPY, 0L)
        val copy = runLong("dd if=${sh(p.path)} of=${sh(file)} bs=1048576") {
            fileSize(file)?.let { report(Phase.COPY, it) }
        }
        if (cancel.requested) return drop(Outcome.CANCELLED, null)
        val written = fileSize(file)
        if (!copy.ok || written == null || written == 0L) {
            return drop(Outcome.FAILED, lastLine(copy.output) ?: "The copy did not finish.")
        }
        val expected = p.size
        if (expected != null && expected > 0L && written != expected) {
            return drop(
                Outcome.FAILED,
                "Short copy: ${PartitionCatalog.formatSize(written)} of ${PartitionCatalog.formatSize(expected)}."
            )
        }
        exec("chmod 666 ${sh(file)}", 10L)

        // hash of the file
        report(Phase.HASH, written)
        val fileHash = runLong("sha256sum ${sh(file)}") { }
        if (cancel.requested) return drop(Outcome.CANCELLED, null)
        val sha = parseSha(fileHash.output)
            ?: return Item(p, Outcome.NOT_CONFIRMED, null, "SHA-256 could not be computed.")
        if (!verify) return Item(p, Outcome.OK, sha, null)

        // hash of the partition, compared
        report(Phase.VERIFY, written)
        val partHash = runLong("sha256sum ${sh(p.path)}") { }
        if (cancel.requested) return drop(Outcome.CANCELLED, null)
        val back = parseSha(partHash.output)
            ?: return Item(p, Outcome.NOT_CONFIRMED, sha, "The partition could not be read back to compare.")
        return when {
            back == sha -> Item(p, Outcome.OK, sha, null)
            p.group == PartitionCatalog.Group.DATA ->
                Item(p, Outcome.MISMATCH, sha, "Changed while it was copied. Expected for a live partition.")
            else -> Item(p, Outcome.MISMATCH, sha, "The copy differs from the partition.")
        }
    }

    // ───────────────────────────── manifest ─────────────────────────────

    private fun writeManifest(outDir: String, info: Info, items: List<Item>, verify: Boolean): Boolean {
        val sums = writeText("$outDir/SHA256SUMS", sumsText(items))
        val manifest = writeText("$outDir/manifest.txt", manifestText(info, items, verify, outDir))
        return sums && manifest
    }

    /** `sha256sum -c` compatible: one "hash  file" line per saved partition. */
    fun sumsText(items: List<Item>): String {
        val lines = items.filter { it.saved && it.sha256 != null }
            .map { "${it.sha256}  ${PartitionCatalog.safeName(it.partition.node)}.img" }
        return if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n")
    }

    fun manifestText(info: Info, items: List<Item>, verify: Boolean, folder: String): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(info.time))
        val sb = StringBuilder()
        sb.append("Root Index partition extract\n")
        sb.append("Date:    ").append(stamp).append('\n')
        sb.append("Device:  ").append(info.model).append('\n')
        sb.append("Build:   ").append(info.fingerprint).append('\n')
        sb.append("Slot:    ").append(info.slot.ifEmpty { "none" }).append('\n')
        sb.append("Checked: ").append(if (verify) "compared with the partition" else "SHA-256 only").append('\n')
        sb.append("Folder:  ").append(folder).append("\n\n")
        for (item in items) {
            sb.append(item.partition.node).append("  ")
                .append(PartitionCatalog.formatSize(item.partition.size)).append("  ")
                .append(item.outcome.name).append("  ")
                .append(item.sha256 ?: "-")
            if (item.detail != null) sb.append("  # ").append(item.detail)
            sb.append('\n')
        }
        return sb.toString()
    }

    /** The 64-digit hash `sha256sum` prints first on a line, or null when it printed none. */
    fun parseSha(output: String): String? =
        Regex("^([0-9a-f]{64})", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
            .find(output)?.groupValues?.get(1)?.lowercase(Locale.ROOT)

    /** The line of [output] that says what went wrong, shortened; null when there is no text. */
    fun lastLine(output: String): String? {
        val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val line = lines.firstOrNull {
            it.contains("dd:", true) || it.contains("error", true) || it.contains("No space", true)
        } ?: lines.lastOrNull()
        return line?.take(160)
    }

    // ───────────────────────────── the phone's door ─────────────────────────────

    private data class Exec(val ok: Boolean, val output: String)

    /** One command through `su -c`. */
    private fun exec(command: String, timeoutSeconds: Long): Exec = try {
        val process = RootShell.command(command).start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            Exec(false, output.ifBlank { "Timed out waiting for su." })
        } else {
            Exec(process.exitValue() == 0, output)
        }
    } catch (e: Exception) {
        Exec(false, e.message ?: e.javaClass.simpleName)
    }

    /**
     * A command that can take minutes. It runs in the background of the root shell with its pid written to
     * a file, so [Cancel] can kill it even though killing `su` itself would leave it running.
     * [tick] is called about every [POLL_MILLIS] while it runs.
     */
    private fun runLong(command: String, tick: () -> Unit): Exec = try {
        val process = RootShell.command(longScript(command, PID_FILE)).start()
        var text = ""
        val reader = Thread {
            text = runCatching { process.inputStream.bufferedReader().readText() }.getOrDefault("")
        }
        reader.start()
        while (!process.waitFor(POLL_MILLIS, TimeUnit.MILLISECONDS)) tick()
        reader.join(3000L)
        Exec(process.exitValue() == 0, text)
    } catch (e: Exception) {
        Exec(false, e.message ?: e.javaClass.simpleName)
    }

    internal fun longScript(command: String, pidFile: String): String =
        "$command &\necho \$! > ${sh(pidFile)}\nwait \$!"

    private fun fileSize(path: String): Long? =
        exec("stat -c %s ${sh(path)}", 10L).takeIf { it.ok }?.output?.trim()?.toLongOrNull()

    /** Writes [text] to [path] as root and makes it readable by everyone. */
    private fun writeText(path: String, text: String): Boolean = try {
        val process = RootShell.command("cat > ${sh(path)} && chmod 666 ${sh(path)}").start()
        process.outputStream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        if (process.waitFor(20L, TimeUnit.SECONDS)) {
            process.exitValue() == 0
        } else {
            process.destroyForcibly()
            false
        }
    } catch (_: Exception) {
        false
    }

    /** Slot of the running system, read without root. "" when the phone is not A/B. */
    private fun slotSuffix(): String {
        val suffix = getprop("ro.boot.slot_suffix")
        if (suffix == "_a" || suffix == "_b") return suffix
        return when (getprop("ro.boot.slot")) {
            "a", "_a" -> "_a"
            "b", "_b" -> "_b"
            else -> ""
        }
    }

    private fun getprop(name: String): String? = try {
        val process = ProcessBuilder("getprop", name).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        process.waitFor(5L, TimeUnit.SECONDS)
        text.trim().ifBlank { null }
    } catch (_: Exception) {
        null
    }

    /** Single-quotes a path for the su shell. */
    internal fun sh(path: String): String = "'" + path.replace("'", "'\\''") + "'"
}
