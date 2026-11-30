package com.hermessu.app.data.device

import android.content.Context
import android.system.Os
import com.hermessu.app.data.local.LocalRoot
import java.io.File
import java.util.concurrent.TimeUnit

/** How long root lasts on this phone. */
enum class RootHold { PERMANENT, TEMPORARY, JAILBREAK, UNKNOWN }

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

    private enum class Image { PATCHED, STOCK, UNKNOWN }

    fun hold(context: Context, kind: RootProbe.Kind): RootHold {
        // APatch only works from a patched kernel on disk.
        if (kind == RootProbe.Kind.APATCH) return RootHold.PERMANENT
        return when (inspect(context)) {
            Image.PATCHED -> RootHold.PERMANENT
            Image.STOCK ->
                if (kind == RootProbe.Kind.KERNELSU) RootHold.JAILBREAK else RootHold.TEMPORARY
            Image.UNKNOWN -> RootHold.UNKNOWN
        }
    }

    private fun inspect(context: Context): Image {
        val tool = File(context.applicationInfo.nativeLibraryDir, "libbootimg.so")
        if (!tool.exists()) return Image.UNKNOWN
        val target = LocalRoot.detectTarget() ?: return Image.UNKNOWN
        val work = File(context.cacheDir, "boot-state")
        work.deleteRecursively()
        if (!work.mkdirs()) return Image.UNKNOWN
        try {
            val image = File(work, "boot.img")
            if (LocalRoot.backup(target, image) !is LocalRoot.ReadResult.Done) return Image.UNKNOWN

            val bin = File(work, "magiskboot")
            Os.symlink(tool.absolutePath, bin.absolutePath)
            if (run(work, bin, "unpack", "boot.img") != 0) return Image.UNKNOWN
            if (!File(work, "ramdisk.cpio").isFile) return Image.UNKNOWN

            // Exit code of `cpio test` (documented by Magisk): 0 stock, otherwise bit 0 = patched by Magisk and
            // bit 1 = patched by an unsupported tool. Only the plain 0 and 1 are acted on; 2 and 3 stay UNKNOWN.
            when (run(work, bin, "cpio", "ramdisk.cpio", "test")) {
                1 -> return Image.PATCHED
                0 -> Unit
                else -> return Image.UNKNOWN
            }
            // KernelSU in module form carries its module inside the ramdisk.
            return if (run(work, bin, "cpio", "ramdisk.cpio", "exists kernelsu.ko") == 0) Image.PATCHED else Image.STOCK
        } catch (_: Exception) {
            return Image.UNKNOWN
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
