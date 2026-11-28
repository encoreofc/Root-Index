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

/** Near-black base, translucent "glass" surfaces, one blue accent. Green / red / yellow carry meaning only. */
object C {
    val bg = Color(0xFF0E1014)
    val surface = Color(0xCC1B1E25)
    val surfaceSolid = Color(0xFF15181E)
    val surface2 = Color(0xFF262A33)
    val outline = Color(0x17FFFFFF)
    val text = Color(0xFFF2F4F8)
    val muted = Color(0xFF9AA2B1)
    val accent = Color(0xFF8AB4FF)
    val onAccent = Color(0xFF08152E)
    val ok = Color(0xFF3CCB3A)
    val warn = Color(0xFFFFD426)
    val bad = Color(0xFFE5443D)
    val onStatus = Color(0xFF101114)

    // Solid fills for the large status card
    val heroOk = Color(0xFF17663A)
    val heroWarn = Color(0xFF6E5307)
    val heroBad = Color(0xFF7A2724)
    val heroIdle = Color(0xFF243553)
}

object T {
    val title = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, color = C.text, lineHeight = 38.sp)
    val hero = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = C.text, lineHeight = 28.sp)
    val h2 = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = C.text, lineHeight = 24.sp)
    val body = TextStyle(fontSize = 16.sp, color = C.text, lineHeight = 23.sp)
    val small = TextStyle(fontSize = 14.sp, color = C.muted, lineHeight = 20.sp)
    val section = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.accent, letterSpacing = 0.4.sp)
    val mono = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Monospace, color = C.muted, lineHeight = 19.sp)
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
