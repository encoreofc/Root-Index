package com.hermessu.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * All icons are SVG path data on a 24x24 grid, drawn as 1.8 px rounded strokes and tinted by the caller.
 * Direction icons (back, chevron) mirror automatically in right-to-left languages.
 * The three tab icons also have an "On" twin with a heavier stroke, used for the selected tab.
 */
private fun icon(name: String, d: String, width: Float = 1.8f, mirror: Boolean = false): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror)
        .addPath(
            pathData = PathParser().parsePathString(d).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
        .build()

object I {
    val Check by lazy { icon("check", "M5 12.5 L10 17.5 L19 7", 3f) }
    val Close by lazy { icon("close", "M7 7 L17 17 M17 7 L7 17", 3f) }
    val Question by lazy { icon("question", "M8.5 9 C8.5 7 10 5.5 12 5.5 C14 5.5 15.5 7 15.5 9 C15.5 11.5 12 11.5 12 14.5 M12 18.5 L12 18.6", 2.8f) }
    private const val HOME = "M3 11 L12 3.5 L21 11 M5.5 9.5 V20 H9.5 V14 H14.5 V20 H18.5 V9.5"
    private const val SHIELD = "M12 3 L19 6 V11.5 C19 16 16 19.5 12 21 C8 19.5 5 16 5 11.5 V6 Z M9 12 L11.2 14.2 L15 10"
    private const val PUZZLE = "M4 8 H9 V6.5 A1.8 1.8 0 1 1 12.6 6.5 V8 H17 V12 H18.5 A1.8 1.8 0 1 1 18.5 15.6 H17 V20 H4 Z"
    private const val GEAR = "M10.34 4.79 L 10.50 2.52 L 13.50 2.52 L 13.66 4.79 A 7.4 7.4 0 0 1 15.92 5.72 L 17.64 4.23 L 19.77 6.36 L 18.28 8.08 A 7.4 7.4 0 0 1 19.21 10.34 L 21.48 10.50 L 21.48 13.50 L 19.21 13.66 A 7.4 7.4 0 0 1 18.28 15.92 L 19.77 17.64 L 17.64 19.77 L 15.92 18.28 A 7.4 7.4 0 0 1 13.66 19.21 L 13.50 21.48 L 10.50 21.48 L 10.34 19.21 A 7.4 7.4 0 0 1 8.08 18.28 L 6.36 19.77 L 4.23 17.64 L 5.72 15.92 A 7.4 7.4 0 0 1 4.79 13.66 L 2.52 13.50 L 2.52 10.50 L 4.79 10.34 A 7.4 7.4 0 0 1 5.72 8.08 L 4.23 6.36 L 6.36 4.23 L 8.08 5.72 A 7.4 7.4 0 0 1 10.34 4.79 Z M 15 12 A 3 3 0 1 1 14.99 12 Z"

    val Home by lazy { icon("home", HOME) }
    val HomeOn by lazy { icon("home_on", HOME, 2.4f) }
    val Settings by lazy { icon("settings", GEAR) }
    val SettingsOn by lazy { icon("settings_on", GEAR, 2.4f) }
    val Puzzle by lazy { icon("puzzle", PUZZLE) }
    val PuzzleOn by lazy { icon("puzzle_on", PUZZLE, 2.4f) }
    val Search by lazy { icon("search", "M10.5 4 A6.5 6.5 0 1 1 10.49 4 Z M15.5 15.5 L20 20") }
    val People by lazy { icon("people", "M9 4.5 A3.5 3.5 0 1 1 8.99 4.5 Z M2.5 20 C2.5 15.5 5.5 14 9 14 C12.5 14 15.5 15.5 15.5 20 M16 5 C18 5.3 19 6.8 19 8.5 C19 10.2 18 11.5 16 11.8 M17.5 14.5 C20 15.2 21.5 17 21.5 20") }
    val Usb by lazy { icon("usb", "M12 21 V4 M9 6.5 L12 3.5 L15 6.5 M12 16 L7 12.5 V9.5 M12 13.5 L17 10.5 V8.5 M10 21 H14") }
    val Power by lazy { icon("power", "M12 3 V11 M7.5 6 A7 7 0 1 0 16.5 6") }
    val VolumePower by lazy { icon("volume_power", "M7 3 H17 A2 2 0 0 1 19 5 V19 A2 2 0 0 1 17 21 H7 A2 2 0 0 1 5 19 V5 A2 2 0 0 1 7 3 Z M9 7.5 V11 M14.5 14.5 H18.5") }
    val Shield by lazy { icon("shield", SHIELD) }
    val ShieldOn by lazy { icon("shield_on", SHIELD, 2.4f) }
    val Database by lazy { icon("database", "M5 6 C5 4.3 8.1 3 12 3 C15.9 3 19 4.3 19 6 C19 7.7 15.9 9 12 9 C8.1 9 5 7.7 5 6 Z M5 6 V18 C5 19.7 8.1 21 12 21 C15.9 21 19 19.7 19 18 V6 M5 12 C5 13.7 8.1 15 12 15 C15.9 15 19 13.7 19 12") }
    val Info by lazy { icon("info", "M12 3 A9 9 0 1 1 11.99 3 Z M12 11 V16.5 M12 7.5 L12 7.6") }
    val Phone by lazy { icon("phone", "M8 2.5 H16 A2 2 0 0 1 18 4.5 V19.5 A2 2 0 0 1 16 21.5 H8 A2 2 0 0 1 6 19.5 V4.5 A2 2 0 0 1 8 2.5 Z M10.5 18.5 H13.5") }
    val Back by lazy { icon("back", "M19 12 H5 M11 6 L5 12 L11 18", 2f, mirror = true) }
    val Chevron by lazy { icon("chevron", "M9 5 L16 12 L9 19", 2f, mirror = true) }
    val Lock by lazy { icon("lock", "M7 10.5 H17 A2 2 0 0 1 19 12.5 V19 A2 2 0 0 1 17 21 H7 A2 2 0 0 1 5 19 V12.5 A2 2 0 0 1 7 10.5 Z M8 10.5 V7.5 C8 5 9.8 3 12 3 C14.2 3 16 5 16 7.5 V10.5 M12 14.5 V17") }
    val Unlock by lazy { icon("unlock", "M7 10.5 H17 A2 2 0 0 1 19 12.5 V19 A2 2 0 0 1 17 21 H7 A2 2 0 0 1 5 19 V12.5 A2 2 0 0 1 7 10.5 Z M8 10.5 V7 C8 4.8 9.8 3 12 3 C13.9 3 15.5 4.3 15.9 6 M12 14.5 V17") }
    val Upload by lazy { icon("upload", "M12 16 V4 M7 9 L12 4 L17 9 M4 16 V19 A1.5 1.5 0 0 0 5.5 20.5 H18.5 A1.5 1.5 0 0 0 20 19 V16") }
    val Terminal by lazy { icon("terminal", "M5 4 H19 A2 2 0 0 1 21 6 V18 A2 2 0 0 1 19 20 H5 A2 2 0 0 1 3 18 V6 A2 2 0 0 1 5 4 Z M7 9 L10 12 L7 15 M12.5 15 H17") }
    val Chip by lazy { icon("chip", "M7 7 H17 V17 H7 Z M10 10 H14 V14 H10 Z M9 7 V3.5 M15 7 V3.5 M9 20.5 V17 M15 20.5 V17 M7 9 H3.5 M7 15 H3.5 M20.5 9 H17 M20.5 15 H17") }
    val Memory by lazy { icon("memory", "M3 7 H21 V16 H3 Z M6.5 10 V13 M10 10 V13 M14 10 V13 M17.5 10 V13 M6 16 V19 M12 16 V19 M18 16 V19") }
    val Storage by lazy { icon("storage", "M5 4 H19 L21 13 V18 A2 2 0 0 1 19 20 H5 A2 2 0 0 1 3 18 V13 Z M3 13 H21 M7 16.5 L7 16.6 M11 16.5 L11 16.6") }
    val Display by lazy { icon("display", "M4 5 H20 A1 1 0 0 1 21 6 V16 A1 1 0 0 1 20 17 H4 A1 1 0 0 1 3 16 V6 A1 1 0 0 1 4 5 Z M12 17 V20.5 M8 20.5 H16") }
    val Battery by lazy { icon("battery", "M8 5 H16 A1.5 1.5 0 0 1 17.5 6.5 V19.5 A1.5 1.5 0 0 1 16 21 H8 A1.5 1.5 0 0 1 6.5 19.5 V6.5 A1.5 1.5 0 0 1 8 5 Z M10 2.5 H14 M12.8 9 L10 13.5 H14 L11.2 17.5") }
    val Layers by lazy { icon("layers", "M12 3 L21 8 L12 13 L3 8 Z M3 12.5 L12 17.5 L21 12.5 M3 17 L12 22 L21 17") }
    val Calendar by lazy { icon("calendar", "M5 5 H19 A2 2 0 0 1 21 7 V19 A2 2 0 0 1 19 21 H5 A2 2 0 0 1 3 19 V7 A2 2 0 0 1 5 5 Z M3 10 H21 M8 3 V7 M16 3 V7") }
    val Tag by lazy { icon("tag", "M3 12 V5 A2 2 0 0 1 5 3 H12 L21 12 L12 21 Z M8 8 L8 8.1") }
    val Key by lazy { icon("key", "M8 11 A4.5 4.5 0 1 1 7.99 11 Z M11.3 12.2 L20 3.5 M16.5 7 L19.5 10 M14 9.5 L16 11.5") }
    val Bolt by lazy { icon("bolt", "M13 2.5 L5 13.5 H11 L10 21.5 L19 10 H13 Z") }
    val Telegram by lazy { icon("telegram", "M21.5 3 L2.8 10.2 L9.6 12.9 L12.3 20.6 Z M9.6 12.9 L21.5 3 M9.6 12.9 L10.2 17.6 L12.3 20.6") }
    val Vibrate by lazy { icon("vibrate", "M9.5 4 H14.5 A1.5 1.5 0 0 1 16 5.5 V18.5 A1.5 1.5 0 0 1 14.5 20 H9.5 A1.5 1.5 0 0 1 8 18.5 V5.5 A1.5 1.5 0 0 1 9.5 4 Z M4.5 9 V15 M19.5 9 V15 M2 11 V13 M22 11 V13") }
    val Anchor by lazy { icon("anchor", "M12 3 A2.5 2.5 0 1 1 11.99 3 Z M12 8 V21 M4 13 C4 17.5 7.5 21 12 21 C16.5 21 20 17.5 20 13 M8.5 11.5 H15.5") }
    val BackChevron by lazy { icon("back_chevron", "M15 5 L8 12 L15 19", 2.6f, mirror = true) }
    val Refresh by lazy { icon("refresh", "M20 11 A8 8 0 1 0 18.2 16.4 M20 4 V11 H13") }
    val Copy by lazy { icon("copy", "M9 9 H18 A2 2 0 0 1 20 11 V18 A2 2 0 0 1 18 20 H11 A2 2 0 0 1 9 18 Z M15 9 V6 A2 2 0 0 0 13 4 H6 A2 2 0 0 0 4 6 V13 A2 2 0 0 0 6 15 H9") }
    val Trash by lazy { icon("trash", "M4 7 H20 M9 7 V4.5 H15 V7 M6.5 7 L7.5 20 H16.5 L17.5 7 M10 11 V16 M14 11 V16") }
    val Clock by lazy { icon("clock", "M12 3 A9 9 0 1 1 11.99 3 Z M12 7 V12 L15.5 14") }
    val Send by lazy { icon("send", "M12 19 V5 M6 11 L12 5 L18 11", 2.6f) }
    val Moon by lazy { icon("moon", "M20 14.5 A8.5 8.5 0 1 1 9.5 4 A7 7 0 0 0 20 14.5 Z") }
    val Infinity by lazy { icon("infinity", "M7 9 C3.5 9 3.5 15 7 15 C10.5 15 13.5 9 17 9 C20.5 9 20.5 15 17 15 C13.5 15 10.5 9 7 9") }
    val TerminalOn by lazy { icon("terminal_on", "M5 4 H19 A2 2 0 0 1 21 6 V18 A2 2 0 0 1 19 20 H5 A2 2 0 0 1 3 18 V6 A2 2 0 0 1 5 4 Z M7 9 L10 12 L7 15 M12.5 15 H17", 2.4f) }
    val Wrench by lazy { icon("wrench", "M14.5 6 A4 4 0 0 0 19 11.5 L10 20.5 A2 2 0 0 1 7 20.5 L3.5 17 A2 2 0 0 1 3.5 14 L12.5 5 A4 4 0 0 0 14.5 6 Z") }
    val Tux by lazy { icon("tux", "M12 2.8 C9.7 2.8 8.6 4.8 8.6 7 C8.6 8.4 8.1 9.2 7.3 10.6 C6.1 12.7 5.3 14.9 5.9 17.1 C6.3 18.5 7.5 19.1 8.7 18.9 C9.5 20.1 10.7 20.9 12 20.9 C13.3 20.9 14.5 20.1 15.3 18.9 C16.5 19.1 17.7 18.5 18.1 17.1 C18.7 14.9 17.9 12.7 16.7 10.6 C15.9 9.2 15.4 8.4 15.4 7 C15.4 4.8 14.3 2.8 12 2.8 Z M10.1 6.6 L10.1 6.8 M13.9 6.6 L13.9 6.8 M10.5 9 C11.3 8.4 12.7 8.4 13.5 9 C13.1 10.1 10.9 10.1 10.5 9 Z M9.7 13.2 C9.7 16.2 10.5 18.2 12 18.2 C13.5 18.2 14.3 16.2 14.3 13.2") }
    val Android by lazy { icon("android", "M6 11 A6 6 0 0 1 18 11 Z M8.4 4.4 L9.8 6.6 M15.6 4.4 L14.2 6.6 M9.7 8.6 L9.7 8.7 M14.3 8.6 L14.3 8.7 M6 13.2 H18 V18 A1.5 1.5 0 0 1 16.5 19.5 H7.5 A1.5 1.5 0 0 1 6 18 Z M3.5 13.8 V17.4 M20.5 13.8 V17.4") }
    val ShieldKey by lazy { icon("shield_key", "M12 3 L19 6 V11.5 C19 16 16 19.5 12 21 C8 19.5 5 16 5 11.5 V6 Z M12 8.4 A1.9 1.9 0 1 1 11.99 8.4 Z M12 12.3 V15.6 M12 14.2 H13.5") }
    private const val TRAY = "M4 15 V19 A1 1 0 0 0 5 20 H19 A1 1 0 0 0 20 19 V15 M12 4 V15 M7.5 10.5 L12 15 L16.5 10.5"
    val Extract by lazy { icon("extract", TRAY) }
    val ExtractOn by lazy { icon("extract_on", TRAY, 2.4f) }
    val Signal by lazy { icon("signal", "M12 10.6 A1.4 1.4 0 1 1 11.99 10.6 Z M9.2 9.2 A4 4 0 0 0 9.2 14.8 M14.8 9.2 A4 4 0 0 1 14.8 14.8 M6.3 6.3 A8 8 0 0 0 6.3 17.7 M17.7 6.3 A8 8 0 0 1 17.7 17.7") }
    val Warning by lazy { icon("warning", "M12 3.5 L21.5 20 H2.5 Z M12 10 V14.5 M12 17.2 V17.3") }
    val Folder by lazy { icon("folder", "M3 7 A2 2 0 0 1 5 5 H9.5 L12 8 H19 A2 2 0 0 1 21 10 V17 A2 2 0 0 1 19 19 H5 A2 2 0 0 1 3 17 Z") }
    val Stop by lazy { icon("stop", "M7 5 H17 A2 2 0 0 1 19 7 V17 A2 2 0 0 1 17 19 H7 A2 2 0 0 1 5 17 V7 A2 2 0 0 1 7 5 Z") }
    val Expand by lazy { icon("expand", "M6 9 L12 15 L18 9", 2f) }
}
