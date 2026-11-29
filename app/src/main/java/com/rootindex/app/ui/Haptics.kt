package com.rootindex.app.ui

import android.content.SharedPreferences
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Short vibration feedback for taps, so the phone "answers" when a button is pressed.
 *
 * Uses the system's own haptic effects (no extra permission), so each tap feels the way the rest of the
 * phone does. Android's own "Touch vibration" system setting still applies on top: if the person turned
 * that off for the whole phone, this app stays silent too. The in-app switch (Settings -> Haptic feedback)
 * is remembered between launches.
 */
class Haptics internal constructor(
    private val view: View,
    private val prefs: SharedPreferences
) {
    var enabled by mutableStateOf(prefs.getBoolean(KEY, true))
        private set

    /** Turn the feedback on or off. Turning it on plays one tap so the person can feel what they chose. */
    fun setEnabled(on: Boolean) {
        enabled = on
        prefs.edit().putBoolean(KEY, on).apply()
        if (on) click()
    }

    /** Lightest tick: tabs, back arrow, list rows, secondary buttons. */
    fun tick() = play(HapticFeedbackConstants.CLOCK_TICK)

    /** Firmer click: the main button on a screen. */
    fun click() = play(HapticFeedbackConstants.VIRTUAL_KEY)

    /** Switches and checkboxes. Android 14+ has a dedicated on/off feel; older versions get a tick. */
    fun toggle(on: Boolean) = play(
        if (Build.VERSION.SDK_INT >= 34) {
            if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
    )

    /** Something finished well. */
    fun confirm() = play(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
    )

    /** Something was refused or failed. */
    fun reject() = play(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
    )

    private fun play(constant: Int) {
        if (enabled) view.performHapticFeedback(constant)
    }

    private companion object {
        const val KEY = "haptics_enabled"
    }
}

val LocalHaptics = staticCompositionLocalOf<Haptics> {
    error("Haptics is provided by RootTheme")
}
