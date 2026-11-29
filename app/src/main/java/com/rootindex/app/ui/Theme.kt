package com.rootindex.app.ui

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * One calm system: a pure white page, soft glass cards, near-black ink as the only accent.
 *
 * Colour is a signal, not decoration. The only colours in the app are ok / bad / mixed, and they appear
 * only as a small dot, an icon or a thin outline, so when red or amber shows up the person notices it.
 * Every text colour here is at least 4.5:1 on white, and no state is shown by colour alone.
 */
object C {
    // Surfaces
    val bg = Color(0xFFFFFFFF)
    val solid = Color(0xFFFFFFFF)
    val navBar = Color(0xFFFFFFFF)
    val glassTop = Color(0xFFFFFFFF)
    val glassBottom = Color(0xFFF5F5F7)
    val chip = Color(0xFFF0F0F3)

    // Strokes and tracks
    val line = Color(0x14000000)
    val edgeTop = Color(0x0D000000)
    val edgeBottom = Color(0x1A000000)
    val track = Color(0xFFE6E6EA)
    val switchOff = Color(0xFFE2E2E7)
    val shadowAmbient = Color(0x14000000)
    val shadowSpot = Color(0x1F000000)

    // Text and ink
    val text = Color(0xFF111114)
    val muted = Color(0xFF6B6B76)
    val ink = Color(0xFF111114)
    val onInk = Color(0xFFFFFFFF)

    /** Kept so older call sites still compile. The accent is simply the ink. */
    val accent = ink

    // Signals (all AA on white)
    val ok = Color(0xFF1B7F4B)
    val bad = Color(0xFFC62828)
    val mixed = Color(0xFFA85A00)
    val unknown = Color(0xFF6B6B76)
}

object T {
    val title = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 38.sp, letterSpacing = (-0.8).sp)
    val hero = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 30.sp)
    val h2 = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 25.sp)
    val body = TextStyle(fontSize = 17.sp, color = C.text, lineHeight = 25.sp)
    val small = TextStyle(fontSize = 15.5.sp, color = C.muted, lineHeight = 22.sp)
    val section = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.muted)
    val tag = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)
    val mono = TextStyle(fontSize = 14.sp, fontFamily = FontFamily.Monospace, color = C.muted, lineHeight = 20.sp)
}

@Composable
fun RootTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    val context = LocalContext.current
    val haptics = remember(view) {
        Haptics(view, context.applicationContext.getSharedPreferences("rootindex_ui", Context.MODE_PRIVATE))
    }

    CompositionLocalProvider(LocalHaptics provides haptics) {
        MaterialTheme(
            colorScheme = lightColorScheme(
                primary = C.ink,
                onPrimary = C.onInk,
                secondary = C.ink,
                onSecondary = C.onInk,
                background = C.bg,
                onBackground = C.text,
                surface = C.bg,
                onSurface = C.text,
                surfaceVariant = C.chip,
                onSurfaceVariant = C.muted,
                surfaceTint = Color.Transparent,
                surfaceContainerHigh = C.solid,
                outline = C.line,
                outlineVariant = C.line,
                error = C.bad
            ),
            content = content
        )
    }
}
