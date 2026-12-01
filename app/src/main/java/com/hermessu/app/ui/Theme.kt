package com.hermessu.app.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Which look the person chose: follow the phone, always light, or always dark. */
object ThemeState {
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2
    private const val KEY = "theme_mode"

    var mode by mutableIntStateOf(SYSTEM)
        private set

    fun load(prefs: SharedPreferences) {
        mode = prefs.getInt(KEY, SYSTEM).coerceIn(SYSTEM, DARK)
    }

    fun update(prefs: SharedPreferences, value: Int) {
        mode = value.coerceIn(SYSTEM, DARK)
        prefs.edit().putInt(KEY, mode).apply()
    }
}

/**
 * The design system. It follows the iOS "grouped" look: a soft grey page, white rounded groups on it,
 * one blue tint for everything that can be pressed, and system-style red / green / orange for state.
 *
 * Every colour is a getter that reads [dark], so the whole app re-draws in the other look the moment the
 * theme changes, and no screen needs to know which look is active. All text colours are at least 4.5:1
 * on the surface they sit on, in both looks, and no state is shown by colour alone.
 */
object C {
    var dark by mutableStateOf(false)

    private fun pick(light: Long, dark: Long) = Color(if (this.dark) dark else light)

    // Surfaces. Dark is a lifted near-black (never pure #000) with a faint cool cast — the look a
    // serious security or systems tool uses so content has room to glow against it.
    val bg get() = pick(0xFFF2F2F7, 0xFF08080B)
    val card get() = pick(0xFFFFFFFF, 0xFF18181D)
    val cardTop get() = pick(0xFFFFFFFF, 0xFF1E1E24)
    val solid get() = card
    val navBar get() = pick(0xFFF9F9FB, 0xFF0A0A0D)
    /** The floating tab-bar capsule and the folded (unselected) tabs inside it. */
    val pill get() = pick(0xFFFFFFFF, 0xFF1E1E24)
    val glassTop get() = card
    val glassBottom get() = card
    val chip get() = pick(0xFFE9E9EE, 0xFF232329)
    val segSelected get() = pick(0xFFFFFFFF, 0xFF3A3A41)

    /** The faint top-to-bottom lift every [Panel] paints with, so a flat colour never reads as a
     *  pasted-on rectangle. Barely visible on its own; it is what makes a dark UI feel machined. */
    fun cardBrush(): Brush = Brush.verticalGradient(listOf(cardTop, card))

    // Strokes and tracks
    val line get() = pick(0x333C3C43, 0x73565660)
    val edgeTop get() = line
    val edgeBottom get() = line
    val track get() = pick(0xFFE0E0E6, 0xFF3A3A3C)
    val switchOff get() = pick(0xFFE0E0E6, 0xFF39393D)
    val switchOn get() = pick(0xFF34C759, 0xFF30D158)
    val shadowAmbient get() = pick(0x14000000, 0x00000000)
    val shadowSpot get() = pick(0x1F000000, 0x00000000)

    // Text
    val text get() = pick(0xFF000000, 0xFFF5F5F7)
    val muted get() = pick(0xFF636366, 0xFF95959D)

    /** The tint: every pressable thing. 5.5:1 on white, 6.1:1 on the dark card. A single confident
     *  accent carried everywhere, never diluted with a second "brand" colour. */
    val ink get() = pick(0xFF0A5FD9, 0xFF5B8CFF)
    val onInk get() = pick(0xFFFFFFFF, 0xFF06070C)
    val accent get() = ink
    val inkSoft get() = ink.copy(alpha = 0.14f)
    /** The accent at low alpha, for a colour-matched glow behind a badge, button or active step. */
    val inkGlow get() = ink.copy(alpha = if (dark) 0.5f else 0.32f)

    // Signals
    val ok get() = pick(0xFF1B7F4B, 0xFF3DDC84)
    val bad get() = pick(0xFFC62828, 0xFFFF6B6B)
    val mixed get() = pick(0xFFA85A00, 0xFFFFB648)
    val unknown get() = muted
    val okGlow get() = ok.copy(alpha = if (dark) 0.42f else 0.26f)
    val badGlow get() = bad.copy(alpha = if (dark) 0.42f else 0.26f)

    // The terminal is always dark, like a real one.
    val termBg = Color(0xFF0B0C0E)
    val termText = Color(0xFFE6E8EB)
    val termDim = Color(0xFF8B9098)
    val termGreen = Color(0xFF32D74B)
    val termBlue = Color(0xFF64B5FF)
    val termRed = Color(0xFFFF6B6B)
    val termYellow = Color(0xFFFFD60A)
    val termKey = Color(0xFF26282D)
}

/**
 * Type scale after iOS: 34 large title, 17 body and headline, 15 secondary, 13 footnote.
 * Getters, so the colour follows the current look.
 */
object T {
    val title get() = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, color = C.text, lineHeight = 40.sp, letterSpacing = 0.3.sp)
    val hero get() = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.text, lineHeight = 30.sp)
    val h2 get() = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 23.sp)
    val body get() = TextStyle(fontSize = 17.sp, color = C.text, lineHeight = 23.sp)
    val small get() = TextStyle(fontSize = 15.sp, color = C.muted, lineHeight = 21.sp)
    val section get() = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.muted, lineHeight = 18.sp, letterSpacing = 0.2.sp)
    val tag get() = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)
    val mono get() = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Monospace, color = C.muted, lineHeight = 19.sp)
}

@Composable
fun RootTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    val context = LocalContext.current
    val prefs = remember { context.applicationContext.getSharedPreferences("hermessu_ui", Context.MODE_PRIVATE) }
    remember(prefs) { ThemeState.load(prefs) }
    val haptics = remember(view) { Haptics(view, prefs) }

    val systemDark = isSystemInDarkTheme()
    val dark = when (ThemeState.mode) {
        ThemeState.LIGHT -> false
        ThemeState.DARK -> true
        else -> systemDark
    }
    C.dark = dark

    val scheme = if (dark) {
        darkColorScheme(
            primary = C.ink, onPrimary = C.onInk, secondary = C.ink, onSecondary = C.onInk,
            background = C.bg, onBackground = C.text, surface = C.card, onSurface = C.text,
            surfaceVariant = C.chip, onSurfaceVariant = C.muted, error = C.bad,
            surfaceContainerHigh = C.card, surfaceContainerLow = C.card, outline = C.line, outlineVariant = C.line
        )
    } else {
        lightColorScheme(
            primary = C.ink, onPrimary = C.onInk, secondary = C.ink, onSecondary = C.onInk,
            background = C.bg, onBackground = C.text, surface = C.card, onSurface = C.text,
            surfaceVariant = C.chip, onSurfaceVariant = C.muted, error = C.bad,
            surfaceContainerHigh = C.card, surfaceContainerLow = C.card, outline = C.line, outlineVariant = C.line
        )
    }

    CompositionLocalProvider(LocalHaptics provides haptics) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
