package com.rootindex.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.rootindex.app.data.model.Status

/** Ink-blue graphite surfaces, hairline outlines, one soft blue accent. Status colors carry meaning only. */
object C {
    val bg = Color(0xFF0F1319)
    val surface = Color(0xFF161B23)
    val surface2 = Color(0xFF1D232E)
    val outline = Color(0xFF2A313D)
    val text = Color(0xFFE8EBF0)
    val muted = Color(0xFF8A93A3)
    val accent = Color(0xFF7FB0FF)
    val onAccent = Color(0xFF0B1220)
    val ok = Color(0xFF4FB286)
    val warn = Color(0xFFD9A441)
    val bad = Color(0xFFD9615C)
}

object T {
    val title = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 31.sp)
    val h2 = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = C.text)
    val body = TextStyle(fontSize = 14.sp, color = C.text, lineHeight = 20.sp)
    val small = TextStyle(fontSize = 12.sp, color = C.muted, lineHeight = 17.sp)
    val section = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.muted)
    val mono = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = C.muted, lineHeight = 17.sp)
}

fun Status.color(): Color = when (this) {
    Status.CONFIRMED -> C.ok
    Status.LIKELY, Status.MIXED -> C.warn
    Status.NOT_POSSIBLE -> C.bad
    Status.UNVERIFIED -> C.muted
}

@Composable
fun RootTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            onPrimary = C.onAccent,
            background = C.bg,
            onBackground = C.text,
            surface = C.bg,
            onSurface = C.text,
            surfaceContainerHigh = C.surface2,
            outline = C.outline,
            error = C.bad
        ),
        content = content
    )
}
