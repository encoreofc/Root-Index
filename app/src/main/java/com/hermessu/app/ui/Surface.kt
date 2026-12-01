package com.hermessu.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A flat card: the app's card colour, a 1 dp hairline, nothing else. No gradient, no glow, no shine.
 *
 * With [tint] the card carries one flat wash of the state colour and a rim in the same colour, which is
 * the only place colour is allowed to fill a surface. With [dashed] the rim is a dashed outline, an
 * empty slot waiting to be filled ("not rooted").
 */
fun Modifier.surface(
    corner: Dp = 24.dp,
    tint: Color? = null,
    wash: Float = 0.10f,
    dashed: Boolean = false
): Modifier = composed {
    val shape = RoundedCornerShape(corner)
    val rim = tint?.copy(alpha = 0.5f) ?: C.line
    val dashColor = (tint ?: C.muted).copy(alpha = 0.65f)

    val flat = this.clip(shape).background(C.card)
    val washed = if (tint != null) flat.background(tint.copy(alpha = wash)) else flat
    if (dashed) {
        washed.drawBehind {
            val w = 1.5.dp.toPx()
            drawRoundRect(
                color = dashColor,
                topLeft = Offset(w / 2f, w / 2f),
                size = Size(size.width - w, size.height - w),
                cornerRadius = CornerRadius(corner.toPx() - w / 2f),
                style = Stroke(width = w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f)))
            )
        }
    } else {
        washed.border(1.dp, rim, shape)
    }
}
