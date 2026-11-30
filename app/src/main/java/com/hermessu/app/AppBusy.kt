package com.hermessu.app

/**
 * Tells the updater whether the app is in the middle of something that must not be cut off
 * (flashing, patching, restoring, unlocking...). An install restarts the app, so while this
 * returns a reason the update waits.
 *
 * The screen state lives in MainViewModel, which registers itself here. When that ViewModel is gone
 * (process restarted by a background job), none of those operations can be running, so "idle" is right.
 */
object AppBusy {
    @Volatile
    private var provider: (() -> String?)? = null

    fun register(p: () -> String?) {
        provider = p
    }

    fun unregister(p: () -> String?) {
        if (provider === p) provider = null
    }

    /** A short reason, or null when it is safe to restart the app. */
    fun reason(): String? = provider?.invoke()
}
