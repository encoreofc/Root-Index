package com.hermessu.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.hermessu.app.HomeViewModel

/**
 * The picture at the top of Home: a phone inside a ring, drawn from SVG path data on a 200 x 200 canvas.
 * While the phone is being asked, a short arc circles it. When the answer is in, the ring closes to the
 * answer's colour and the mark inside is drawn stroke by stroke: a tick for root, a bar and dot for a root
 * program that refused the app, a cross for no root. The state is also said in words under it, so colour
 * is never the only signal.
 */
@Composable
fun RootHero(state: HomeViewModel.RootState, modifier: Modifier = Modifier) {
    val phase = when (state) {
        HomeViewModel.RootState.Checking -> 0
        is HomeViewModel.RootState.Rooted -> 1
        is HomeViewModel.RootState.Denied -> 2
        HomeViewModel.RootState.Missing -> 3
    }
    val tone = when (phase) {
        0 -> C.ink
        1 -> C.ok
        2 -> C.mixed
        else -> C.muted
    }
    val outline = C.text
    val track = C.track

    val paths = remember {
        fun p(d: String): Path = PathParser().parsePathString(d).toPath()
        HeroPaths(
            phone = p(roundedRect(72f, 34f, 56f, 132f, 13f)),
            speaker = p("M91 47 H109"),
            tick = p("M82 104 L95 117 L120 87"),
            crossA = p("M86 90 L114 118"),
            crossB = p("M114 90 L86 118"),
            bar = p("M100 84 L100 106"),
            dot = p("M100 120 L100 120.5")
        )
    }

    val ring = remember { Animatable(0f) }
    val mark = remember { Animatable(0f) }
    LaunchedEffect(phase) {
        if (phase == 0) {
            ring.snapTo(0f)
            mark.snapTo(0f)
        } else {
            mark.snapTo(0f)
            ring.animateTo(
                when (phase) { 1 -> 1f; 2 -> 0.72f; else -> 0.34f },
                tween(750, easing = FastOutSlowInEasing)
            )
            mark.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
        }
    }
    val spin by rememberInfiniteTransition(label = "hero-spin").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "hero-spin-angle"
    )

    Canvas(modifier.fillMaxWidth().height(216.dp)) {
        val s = size.height / 200f
        val left = (size.width - 200f * s) / 2f
        withTransform({
            translate(left = left, top = 0f)
            scale(scaleX = s, scaleY = s, pivot = Offset.Zero)
        }) {
            val ringStroke = Stroke(width = 5f, cap = StrokeCap.Round)
            val topLeft = Offset(8f, 8f)
            val box = Size(184f, 184f)
            drawArc(track, 0f, 360f, false, topLeft, box, style = Stroke(width = 5f))
            if (phase == 0) {
                drawArc(tone, spin - 90f, 84f, false, topLeft, box, style = ringStroke)
            } else {
                drawArc(tone, -90f, 360f * ring.value, false, topLeft, box, style = ringStroke)
            }

            val line = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(paths.phone, outline, style = line)
            drawPath(paths.speaker, outline.copy(alpha = 0.5f), style = line)

            when (phase) {
                1 -> drawTrimmed(paths.tick, tone, mark.value, 7f)
                2 -> {
                    drawTrimmed(paths.bar, tone, mark.value, 7f)
                    if (mark.value > 0.95f) drawTrimmed(paths.dot, tone, 1f, 8f)
                }
                3 -> {
                    drawTrimmed(paths.crossA, tone, mark.value, 7f)
                    drawTrimmed(paths.crossB, tone, mark.value, 7f)
                }
            }
        }
    }
}

private class HeroPaths(
    val phone: Path,
    val speaker: Path,
    val tick: Path,
    val crossA: Path,
    val crossB: Path,
    val bar: Path,
    val dot: Path
)

/** Draws the first [fraction] of a single-stroke path, so a mark can write itself in. */
private fun DrawScope.drawTrimmed(path: Path, color: Color, fraction: Float, width: Float) {
    if (fraction <= 0f) return
    val measure = PathMeasure()
    measure.setPath(path, false)
    val part = Path()
    measure.getSegment(0f, measure.length * fraction.coerceIn(0f, 1f), part, true)
    drawPath(part, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun roundedRect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M ${x + r} $y H ${x + w - r} A $r $r 0 0 1 ${x + w} ${y + r} V ${y + h - r} " +
        "A $r $r 0 0 1 ${x + w - r} ${y + h} H ${x + r} A $r $r 0 0 1 $x ${y + h - r} " +
        "V ${y + r} A $r $r 0 0 1 ${x + r} $y Z"
