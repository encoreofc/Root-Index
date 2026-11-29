package com.rootindex.app.data.device

import com.rootindex.app.data.model.Signals
import com.rootindex.app.data.model.isGkiKernel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object SignalReader {
    suspend fun read(): Signals = withContext(Dispatchers.IO) {
        Signals(
            oemUnlockSupported = when (prop("ro.oem_unlock_supported")) {
                "1" -> true
                "0" -> false
                else -> null
            },
            gkiKernel = isGkiKernel(System.getProperty("os.version"))
        )
    }

    private fun prop(key: String): String = try {
        val p = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
        if (p.waitFor(3, TimeUnit.SECONDS)) p.inputStream.bufferedReader().readText().trim()
        else {
            p.destroyForcibly()
            ""
        }
    } catch (e: Exception) {
        ""
    }
}
