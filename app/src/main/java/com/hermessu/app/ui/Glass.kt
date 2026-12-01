package com.hermessu.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Liquid glass, drawn by hand.
 *
 * A glass surface is four thin layers, none of them heavy:
 *  1. a see-through white fill, brighter at the top than at the bottom, so the page glow behind it
 *     shows through and the surface seems to hold light;
 *  2. an optional wash of the state colour ([tint]), strongest at the top and fading out;
 *  3. a specular line along the top edge, brightest in the middle and gone at the corners, the way a
 *     bevel catches light;
 *  4. a 1 dp rim that is bright at the top-left and nearly gone at the bottom-right.
 *
 * There is no backdrop blur: it would cost frames on every scroll and the page behind is already soft
 * ([GlassBackdrop]), so a blur would add nothing a person could see.
 *
 * With [dashed] the rim becomes a dashed outline and the fill is left out of the rim: an empty slot
 * waiting to be filled ("not rooted").
 */
fun Modifier.glass(
    corner: Dp = 24.dp,
    tint: Color? = null,
    wash: Float = 0.16f,
    dashed: Boolean = false
): Modifier = composed {
    val shape = RoundedCornerShape(corner)
    val dark = C.dark
    val fillTop = if (dark) Color.White.copy(alpha = 0.095f) else Color.White.copy(alpha = 0.82f)
    val fillBottom = if (dark) Color.White.copy(alpha = 0.035f) else Color.White.copy(alpha = 0.56f)
    val rimHigh = when {
        tint != null -> tint.copy(alpha = 0.62f)
        dark -> Color.White.copy(alpha = 0.30f)
        else -> Color.White
    }
    val rimLow = when {
        tint != null -> tint.copy(alpha = 0.12f)
        dark -> Color.White.copy(alpha = 0.05f)
        else -> Color(0x1F3C3C43)
    }
    val specular = if (dark) Color.White.copy(alpha = 0.55f) else Color.White
    val dashColor = (tint ?: C.muted).copy(alpha = 0.65f)

    this
        .clip(shape)
        .background(Brush.verticalGradient(listOf(fillTop, fillBottom)))
        .then(
            if (tint != null) {
                Modifier.background(Brush.verticalGradient(listOf(tint.copy(alpha = wash), tint.copy(alpha = wash * 0.25f))))
            } else Modifier
        )
        .drawBehind {
            val inset = corner.toPx() * 0.9f
            if (size.width > inset * 2f) {
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, specular, Color.Transparent),
                        startX = inset,
                        endX = size.width - inset
                    ),
                    start = Offset(inset, 0.5f),
                    end = Offset(size.width - inset, 0.5f),
                    strokeWidth = 1f
                )
            }
        }
        .then(
            if (dashed) {
                Modifier.drawBehind {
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
                Modifier.border(1.dp, Brush.linearGradient(listOf(rimHigh, rimLow)), shape)
            }
        )
}

/**
 * The page behind the glass: two soft pools of light. The big one is the state colour (green when
 * rooted, amber when refused) in the top-right; the small one is the accent blue low on the left.
 * Cards scroll over them, which is what makes the glass look like glass. Fixed, not scrolling.
 */
@Composable
fun GlassBackdrop(tone: Color, modifier: Modifier = Modifier) {
    val dark = C.dark
    val ink = C.ink
    Box(
        modifier.fillMaxSize().drawBehind {
            val strong = if (dark) 0.24f else 0.17f
            val soft = if (dark) 0.12f else 0.08f
            drawRect(
                Brush.radialGradient(
                    colors = listOf(tone.copy(alpha = strong), Color.Transparent),
                    center = Offset(size.width * 0.82f, size.height * 0.10f),
                    radius = size.width * 0.95f
                )
            )
            drawRect(
                Brush.radialGradient(
                    colors = listOf(ink.copy(alpha = soft), Color.Transparent),
                    center = Offset(size.width * 0.08f, size.height * 0.62f),
                    radius = size.width * 0.85f
                )
            )
        }
    )
}
