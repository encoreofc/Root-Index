package com.rootindex.app.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** All icons are SVG path data on a 24x24 grid, drawn as 1.8 px rounded strokes and tinted by the caller. */
private fun icon(name: String, d: String, width: Float = 1.8f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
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
    val Home by lazy { icon("home", "M3 11 L12 3.5 L21 11 M5.5 9.5 V20 H9.5 V14 H14.5 V20 H18.5 V9.5") }
    val Settings by lazy { icon("settings", "M12 8.8 A3.2 3.2 0 1 1 11.99 8.8 Z M16.2 12 L18.5 12 M7.8 12 L5.5 12 M12 16.2 L12 18.5 M12 7.8 L12 5.5 M14.97 14.97 L16.6 16.6 M9.03 9.03 L7.4 7.4 M9.03 14.97 L7.4 16.6 M14.97 9.03 L16.6 7.4") }
    val Search by lazy { icon("search", "M10.5 4 A6.5 6.5 0 1 1 10.49 4 Z M15.5 15.5 L20 20") }
    val People by lazy { icon("people", "M9 4.5 A3.5 3.5 0 1 1 8.99 4.5 Z M2.5 20 C2.5 15.5 5.5 14 9 14 C12.5 14 15.5 15.5 15.5 20 M16 5 C18 5.3 19 6.8 19 8.5 C19 10.2 18 11.5 16 11.8 M17.5 14.5 C20 15.2 21.5 17 21.5 20") }
    val Usb by lazy { icon("usb", "M12 21 V4 M9 6.5 L12 3.5 L15 6.5 M12 16 L7 12.5 V9.5 M12 13.5 L17 10.5 V8.5 M10 21 H14") }
    val Shield by lazy { icon("shield", "M12 3 L19 6 V11.5 C19 16 16 19.5 12 21 C8 19.5 5 16 5 11.5 V6 Z M9 12 L11.2 14.2 L15 10") }
    val Database by lazy { icon("database", "M5 6 C5 4.3 8.1 3 12 3 C15.9 3 19 4.3 19 6 C19 7.7 15.9 9 12 9 C8.1 9 5 7.7 5 6 Z M5 6 V18 C5 19.7 8.1 21 12 21 C15.9 21 19 19.7 19 18 V6 M5 12 C5 13.7 8.1 15 12 15 C15.9 15 19 13.7 19 12") }
    val Info by lazy { icon("info", "M12 3 A9 9 0 1 1 11.99 3 Z M12 11 V16.5 M12 7.5 L12 7.6") }
    val Phone by lazy { icon("phone", "M8 2.5 H16 A2 2 0 0 1 18 4.5 V19.5 A2 2 0 0 1 16 21.5 H8 A2 2 0 0 1 6 19.5 V4.5 A2 2 0 0 1 8 2.5 Z M10.5 18.5 H13.5") }
    val Back by lazy { icon("back", "M19 12 H5 M11 6 L5 12 L11 18", 2f) }
    val Chevron by lazy { icon("chevron", "M9 5 L16 12 L9 19", 2f) }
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
    val Anchor by lazy { icon("anchor", "M12 3 A2.5 2.5 0 1 1 11.99 3 Z M12 8 V21 M4 13 C4 17.5 7.5 21 12 21 C16.5 21 20 17.5 20 13 M8.5 11.5 H15.5") }

    /** Large device illustration for the phone card. Original artwork, not tied to any brand. */
    val DeviceArt by lazy {
        fun nodes(d: String) = PathParser().parsePathString(d).toNodes()
        ImageVector.Builder("device_art", 72.dp, 112.dp, 72f, 112f)
            .addPath(nodes("M16 2 H56 A12 12 0 0 1 68 14 V98 A12 12 0 0 1 56 110 H16 A12 12 0 0 1 4 98 V14 A12 12 0 0 1 16 2 Z"), fill = SolidColor(Color(0xFF3A404D)))
            .addPath(
                nodes("M16 6 H56 A8 8 0 0 1 64 14 V98 A8 8 0 0 1 56 106 H16 A8 8 0 0 1 8 98 V14 A8 8 0 0 1 16 6 Z"),
                fill = Brush.linearGradient(
                    listOf(Color(0xFF2E8C6C), Color(0xFF1D3B35), Color(0xFF0E1315)),
                    start = androidx.compose.ui.geometry.Offset(8f, 6f),
                    end = androidx.compose.ui.geometry.Offset(64f, 106f)
                )
            )
            .addPath(nodes("M8 70 C24 54 40 82 64 56 V98 A8 8 0 0 1 56 106 H16 A8 8 0 0 1 8 98 Z"), fill = SolidColor(Color(0x22FFFFFF)))
            .addPath(nodes("M30 11 H42 A2.5 2.5 0 0 1 42 16 H30 A2.5 2.5 0 0 1 30 11 Z"), fill = SolidColor(Color(0xFF0B0D12)))
            .addPath(
                nodes("M36 36 L49 41.5 V52 C49 61 43.5 67.5 36 71 C28.5 67.5 23 61 23 52 V41.5 Z M30.5 52.5 L34.5 56.5 L42 48.5"),
                stroke = SolidColor(Color.White), strokeLineWidth = 2.6f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
            )
            .build()
    }
}
