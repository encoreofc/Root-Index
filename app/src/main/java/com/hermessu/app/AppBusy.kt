package com.hermessu.app

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Tells the updater whether the app is in the middle of something that must not be cut off
 * (flashing, patching, restoring, unlocking, extracting partitions...). An install restarts the app, so
 * while this returns a reason the update waits.
 *
 * Each screen state that can be mid-operation registers its own probe, so several can be listening at
 * once. When a ViewModel is gone (process restarted by a background job), none of its operations can be
 * running, so a missing probe means "idle".
 */
object AppBusy {
    private val providers = CopyOnWriteArrayList<() -> String?>()

    fun register(p: () -> String?) {
        if (providers.none { it === p }) providers.add(p)
    }

    fun unregister(p: () -> String?) {
        providers.removeIf { it === p }
    }

    /** A short reason from the first probe that has one, or null when it is safe to restart the app. */
    fun reason(): String? {
        for (p in providers) {
            val r = p()
            if (r != null) return r
        }
        return null
    }
}
