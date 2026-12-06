package com.hermessu.app.manager

import android.util.Log
import com.hermessu.app.data.device.RootProbe
import com.hermessu.app.data.su.RootShell
import com.hermessu.app.data.su.SuPolicies
import java.util.concurrent.TimeUnit

/**
 * What the manager pages know about the root engine of THIS phone.
 *
 * The pages were written against a kernel-level root solution that answers instantly through a system call.
 * HermesSU's engine is the root daemon of a patched boot image, and it can only be asked through `su`,
 * which takes a moment. This object asks once in the background ([refresh]), keeps the answer, and lets
 * [Natives] and the pages read it without ever blocking the screen.
 */
object RootEngine {

    private const val TAG = "RootEngine"
    private const val QUICK_SECONDS = 20L

    @Volatile var ready: Boolean = false
        private set

    /** True only once a command has really run as uid 0 for this app. */
    @Volatile var hasRoot: Boolean = false
        private set

    /** What the daemon calls itself, such as `31.1-hermessu`; empty when there is no root. */
    @Volatile var versionName: String = ""
        private set

    /** The daemon's numeric version (`magisk -V`); 0 when unknown. */
    @Volatile var versionCode: Int = 0
        private set

    @Volatile private var policies: Map<Int, SuPolicies.Policy>? = null
    private val refreshLock = Any()

    /** Blocking. Call from a background thread. */
    fun refresh() = synchronized(refreshLock) {
        try {
            when (val result = RootProbe.probe()) {
                is RootProbe.Result.Granted -> {
                    hasRoot = true
                    versionName = result.version.orEmpty()
                    versionCode = readVersionCode()
                }
                else -> {
                    hasRoot = false
                    versionName = ""
                    versionCode = 0
                }
            }
            policies = null
        } catch (e: Exception) {
            Log.w(TAG, "root probe failed", e)
            hasRoot = false
        } finally {
            ready = true
        }
    }

    private fun readVersionCode(): Int = try {
        val process = RootShell.command("magisk -V").start()
        val text = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(QUICK_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            0
        } else {
            text.trim().lineSequence().firstOrNull()?.trim()?.toIntOrNull() ?: 0
        }
    } catch (e: Exception) {
        0
    }

    /** Drops the cached allow list, so the next read asks the daemon again. */
    fun invalidatePolicies() {
        policies = null
    }

    private fun loadedPolicies(): Map<Int, SuPolicies.Policy> {
        policies?.let { return it }
        val loaded = when (val result = SuPolicies.list()) {
            is SuPolicies.ListResult.Ok -> result.policies.associateBy { it.uid }
            is SuPolicies.ListResult.Failed -> emptyMap()
        }
        policies = loaded
        return loaded
    }

    /** Whether the allow list lets [uid] use root. Blocking on the first call after a change. */
    fun isAllowed(uid: Int): Boolean = loadedPolicies()[uid]?.allowed == true

    /** Number of apps the allow list lets use root. */
    fun allowedCount(): Int = loadedPolicies().values.count { it.allowed }

    /**
     * Allows or forgets [uid]. A denied app has no row at all, which is the same as a new app.
     * Returns whether the daemon accepted the change.
     */
    fun setAllowed(uid: Int, allow: Boolean): Boolean {
        // Below 2000 are system uids, and 9999 is the placeholder of the default (non-root) profile.
        if (uid < 2000 || uid == 9999) return false
        val written = if (allow) SuPolicies.set(uid, true) else SuPolicies.remove(uid)
        invalidatePolicies()
        return written is SuPolicies.WriteResult.Done
    }
}
