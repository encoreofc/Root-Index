package com.hermessu.app.data.device

import android.content.Context
import android.system.Os
import com.hermessu.app.data.local.LocalRoot
import java.io.File
import java.util.concurrent.TimeUnit

/** How long root lasts on this phone. */
enum class RootHold { PERMANENT, TEMPORARY, JAILBREAK, UNKNOWN }

/** What a boot image file holds, as far as it can be told: root inside it, no root, or not readable. */
enum class BootImageKind { PATCHED, STOCK, UNKNOWN }

/**
 * Finds out whether root on THIS phone lives in the boot image on disk (permanent) or only in the running
 * system (temporary, or a "jailbreak" where KernelSU is loaded into the running kernel after boot).
 *
 * The rule is one question: does the boot image this phone would start from next time carry a root
 * solution? Read-only: the partition is copied to a private folder through `su`, looked at, and the copy
 * is deleted. Needs root already working; call from a background thread.
 *
 * Limits, stated plainly: KernelSU installed by swapping the kernel itself (not its ramdisk) looks like a
 * stock image here and would be called a jailbreak. When the image cannot be read or unpacked the answer is
 * UNKNOWN, never a guess.
 */
object BootState {

    fun hold(context: Context, kind: RootProbe.Kind): RootHold {
        // APatch only works from a patched kernel on disk.
        if (kind == RootProbe.Kind.APATCH) return RootHold.PERMANENT
        return when (inspectLive(context)) {
            BootImageKind.PATCHED -> RootHold.PERMANENT
            BootImageKind.STOCK ->
                if (kind == RootProbe.Kind.KERNELSU) RootHold.JAILBREAK else RootHold.TEMPORARY
            BootImageKind.UNKNOWN -> RootHold.UNKNOWN
        }
    }

    /**
     * Copies the partition this phone would start from next time to a private folder through `su`, looks
     * at the copy with [classify] and deletes it. Needs root already working; blocking.
     */
    fun inspectLive(context: Context): BootImageKind {
        val target = LocalRoot.detectTarget() ?: return BootImageKind.UNKNOWN
        val work = File(context.cacheDir, "boot-live-${System.nanoTime()}")
        work.deleteRecursively()
        if (!work.mkdirs()) return BootImageKind.UNKNOWN
        try {
            val image = File(work, "live.img")
            if (LocalRoot.backup(target, image) !is LocalRoot.ReadResult.Done) return BootImageKind.UNKNOWN
            return classify(context, image)
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * Says whether [image] already carries a root solution. Read-only: the file is unpacked in a private
     * scratch folder, never changed. Anything that cannot be read or unpacked is UNKNOWN, never a guess.
     */
    fun classify(context: Context, image: File): BootImageKind {
        val tool = File(context.applicationInfo.nativeLibraryDir, "libbootimg.so")
        if (!tool.exists() || !image.isFile) return BootImageKind.UNKNOWN
        // One folder per call: the home screen and the restore screen may ask at the same moment.
        val work = File(context.cacheDir, "boot-state-${System.nanoTime()}")
        work.deleteRecursively()
        if (!work.mkdirs()) return BootImageKind.UNKNOWN
        try {
            val copy = File(work, "boot.img")
            Os.symlink(image.absolutePath, copy.absolutePath)

            val bin = File(work, "magiskboot")
            Os.symlink(tool.absolutePath, bin.absolutePath)
            if (run(work, bin, "unpack", "boot.img") != 0) return BootImageKind.UNKNOWN
            if (!File(work, "ramdisk.cpio").isFile) return BootImageKind.UNKNOWN

            // Exit code of `cpio test` (documented by Magisk): 0 stock, otherwise bit 0 = patched by Magisk and
            // bit 1 = patched by an unsupported tool. Only the plain 0 and 1 are acted on; 2 and 3 stay UNKNOWN.
            when (run(work, bin, "cpio", "ramdisk.cpio", "test")) {
                1 -> return BootImageKind.PATCHED
                0 -> Unit
                else -> return BootImageKind.UNKNOWN
            }
            // KernelSU in module form carries its module inside the ramdisk.
            return if (run(work, bin, "cpio", "ramdisk.cpio", "exists kernelsu.ko") == 0) {
                BootImageKind.PATCHED
            } else {
                BootImageKind.STOCK
            }
        } catch (_: Exception) {
            return BootImageKind.UNKNOWN
        } finally {
            work.deleteRecursively()
        }
    }

    /** Exit code of the tool, or -1 when it could not run or took too long. */
    private fun run(dir: File, bin: File, vararg args: String): Int = try {
        val process = ProcessBuilder(listOf(bin.absolutePath) + args)
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            -1
        } else {
            process.exitValue()
        }
    } catch (_: Exception) {
        -1
    }
}
