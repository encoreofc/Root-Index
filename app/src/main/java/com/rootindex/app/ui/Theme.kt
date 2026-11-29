package com.rootindex.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Soft lavender, flat cards, one purple accent. No gradients, no borders, no glow. */
object C {
    val bg = Color(0xFFF3EEF8)
    val card = Color(0xFFFAF7FC)
    val solid = Color(0xFFFEFCFF)
    val navBar = Color(0xFFF7F2FA)
    val line = Color(0x14241A3A)
    val text = Color(0xFF221A2E)
    val muted = Color(0xFF766E85)
    val accent = Color(0xFF8E5FB8)
    val ink = Color(0xFF2A2036)
    val onInk = Color(0xFFFFFFFF)
    val ok = Color(0xFF2E7D4F)
    val bad = Color(0xFFC0392B)
    val mixed = Color(0xFFB2642A)
    val unknown = Color(0xFF766E85)
}

object T {
    val title = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Medium, color = C.text, lineHeight = 40.sp, letterSpacing = (-0.5).sp)
    val hero = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 30.sp)
    val h2 = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 26.sp)
    val body = TextStyle(fontSize = 17.sp, color = C.text, lineHeight = 25.sp)
    val small = TextStyle(fontSize = 15.5.sp, color = C.muted, lineHeight = 22.sp)
    val section = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.muted)
    val tag = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)
    val mono = TextStyle(fontSize = 14.sp, fontFamily = FontFamily.Monospace, color = C.muted, lineHeight = 20.sp)
}

@Composable
fun RootTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = C.ink,
            onPrimary = C.onInk,
            background = C.bg,
            onBackground = C.text,
            surface = C.bg,
            onSurface = C.text,
            surfaceContainerHigh = C.solid,
            outline = C.line,
            error = C.bad
        ),
        content = content
    )
}
