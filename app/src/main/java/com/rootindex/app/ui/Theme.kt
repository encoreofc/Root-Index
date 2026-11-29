package com.rootindex.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.rootindex.app.data.model.Status

/** White glass surfaces, ink as the only accent. Emerald / crimson / copper / slate carry meaning only. */
object C {
    val bg = Color(0xFFF4F6F5)
    val glass = Color(0xC7FFFFFF)
    val glassEdge = Color(0xFFFFFFFF)
    val solid = Color(0xFFFDFEFE)
    val line = Color(0x14101418)
    val text = Color(0xFF101418)
    val muted = Color(0xFF59626B)
    val ink = Color(0xFF14191E)
    val onInk = Color(0xFFFFFFFF)
    val ok = Color(0xFF08714E)
    val bad = Color(0xFFAE1F3B)
    val mixed = Color(0xFF8E4A24)
    val unknown = Color(0xFF5B6773)
}

object T {
    val title = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.Medium, color = C.text, lineHeight = 44.sp, letterSpacing = (-0.5).sp)
    val hero = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 30.sp)
    val h2 = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 26.sp)
    val body = TextStyle(fontSize = 17.sp, color = C.text, lineHeight = 25.sp)
    val small = TextStyle(fontSize = 15.5.sp, color = C.muted, lineHeight = 22.sp)
    val section = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.muted)
    val tag = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)
    val mono = TextStyle(fontSize = 14.sp, fontFamily = FontFamily.Monospace, color = C.muted, lineHeight = 20.sp)
}

fun Status.color(): Color = when (this) {
    Status.PROVEN -> C.ok
    Status.MIXED -> C.mixed
    Status.FAILED -> C.bad
    Status.UNVERIFIED -> C.unknown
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
