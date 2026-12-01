package com.hermessu.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.hermessu.app.ConnectStatus
import kotlin.math.PI
import kotlin.math.sin

/**
 * The Connect step's picture, and its only instructions. A 7 second loop plays the whole routine on the
 * other phone, with no words:
 *
 *   0.08  the power button is pressed and the screen goes dark
 *   0.30  power and volume-down are held together, a ring fills in the dark screen
 *   0.52  the screen comes back with a lightning bolt: fastboot
 *   0.60  the cable draws itself from this phone to the other, a pulse runs along it, signal arcs ripple
 *
 * The three icon chips under it light up in step with the loop. While the phone is connecting the
 * cable stays drawn and pulses; once connected it turns green and a tick lands on the other phone.
 * A failure puts a red cross over the cable and keeps the loop playing, because the routine is what the
 * person needs to try again.
 */
@Composable
fun ConnectHero(status: ConnectStatus, modifier: Modifier = Modifier) {
    val loop = rememberInfiniteTransition(label = "connect-loop")
    val t = loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Restart),
        label = "connect-t"
    )
    val teaching = status == ConnectStatus.WAITING_FOR_CABLE || status == ConnectStatus.ERROR
    val active by remember(teaching) { derivedStateOf { if (teaching) phaseOf(t.value) else -1 } }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ConnectScene(status, t)
        if (teaching) PhaseChips(active)
    }
}

// ───────────────────────────── timeline ─────────────────────────────

private fun seg(t: Float, a: Float, b: Float): Float = ((t - a) / (b - a)).coerceIn(0f, 1f)

private fun ease(x: Float): Float = x * x * (3f - 2f * x)

/** Which of the three chips is lit: 0 power, 1 power + volume, 2 cable, -1 none. */
private fun phaseOf(t: Float): Int = when {
    t in 0.08f..0.26f -> 0
    t in 0.28f..0.56f -> 1
    t in 0.58f..0.90f -> 2
    else -> -1
}

/** Everything that moves, worked out once per frame. */
private class Frame(
    val screen: Float,
    val power: Float,
    val hold: Float,
    val ring: Float,
    val pop: Float,
    val prog: Float,
    val head: Float,
    val arcs: Float,
    val fade: Float
)

private fun frameOf(t: Float, teaching: Boolean, connected: Boolean): Frame =
    if (teaching) {
        Frame(
            screen = when {
                t < 0.12f -> 1f
                t < 0.22f -> 1f - ease(seg(t, 0.12f, 0.22f))
                t < 0.52f -> 0f
                t < 0.60f -> ease(seg(t, 0.52f, 0.60f))
                else -> 1f
            },
            power = sin(PI * seg(t, 0.08f, 0.20f)).toFloat(),
            hold = ease(seg(t, 0.30f, 0.34f)) * (1f - ease(seg(t, 0.50f, 0.54f))),
            ring = seg(t, 0.32f, 0.52f),
            pop = sin(PI * seg(t, 0.52f, 0.66f)).toFloat(),
            prog = ease(seg(t, 0.60f, 0.82f)),
            head = ease(seg(t, 0.60f, 0.82f)),
            arcs = seg(t, 0.80f, 0.95f),
            fade = 1f - ease(seg(t, 0.95f, 1f))
        )
    } else {
        Frame(
            screen = 1f,
            power = 0f,
            hold = 0f,
            ring = 0f,
            pop = 0f,
            prog = 1f,
            head = (t * 3f) % 1f,
            arcs = if (connected) 0f else (t * 2f) % 1f,
            fade = 1f
        )
    }

// ───────────────────────────── scene ─────────────────────────────

/** 300 x 200 logical units, scaled to the width. This phone on the left, the other phone on the right. */
@Composable
private fun ConnectScene(status: ConnectStatus, t: State<Float>) {
    val line = C.text
    val card = C.card
    val chip = C.chip
    val accent = C.ink
    val muted = C.muted
    val ok = C.ok
    val bad = C.bad
    val dark = C.bg
    val connected = status == ConnectStatus.CONNECTED
    val error = status == ConnectStatus.ERROR
    val teaching = status == ConnectStatus.WAITING_FOR_CABLE || error
    val tick by animateFloatAsState(if (connected) 1f else 0f, tween(550, easing = FastOutSlowInEasing), label = "connect-tick")

    val cable = remember {
        Path().apply {
            moveTo(108f, 102f)
            cubicTo(132f, 102f, 136f, 134f, 150f, 134f)
            cubicTo(164f, 134f, 168f, 102f, 192f, 102f)
        }
    }
    val measure = remember(cable) { PathMeasure().also { it.setPath(cable, false) } }
    val part = remember { Path() }
    val bolt = remember {
        Path().apply {
            moveTo(244f, 82f); lineTo(231f, 106f); lineTo(239f, 106f)
            lineTo(236f, 124f); lineTo(250f, 98f); lineTo(242f, 98f); close()
        }
    }

    Canvas(Modifier.fillMaxWidth().aspectRatio(1.5f)) {
        val f = frameOf(t.value, teaching, connected)
        val s = size.width / 300f
        withTransform({ scale(scaleX = s, scaleY = s, pivot = Offset.Zero) }) {
            val body = Stroke(width = 3.2f, join = StrokeJoin.Round)
            val rim = CornerRadius(16f)
            val glass = CornerRadius(10f)

            // This phone.
            drawRoundRect(card, Offset(22f, 40f), Size(76f, 124f), rim)
            drawRoundRect(line, Offset(22f, 40f), Size(76f, 124f), rim, style = body)
            drawRoundRect(chip, Offset(29f, 50f), Size(62f, 104f), glass)
            drawLine(muted, Offset(50f, 145f), Offset(70f, 145f), strokeWidth = 3f, cap = StrokeCap.Round)

            // The other phone: body, screen (dark when off, accent-lit with a bolt when on).
            drawRoundRect(card, Offset(202f, 40f), Size(76f, 124f), rim)
            drawRoundRect(line, Offset(202f, 40f), Size(76f, 124f), rim, style = body)
            drawRoundRect(dark, Offset(209f, 50f), Size(62f, 104f), glass)
            drawRoundRect(accent.copy(alpha = 0.18f * f.screen), Offset(209f, 50f), Size(62f, 104f), glass)
            if (f.screen > 0.01f) {
                val grow = 1f + 0.22f * f.pop
                withTransform({ scale(scaleX = grow, scaleY = grow, pivot = Offset(240f, 102f)) }) {
                    drawPath(bolt, accent.copy(alpha = f.screen))
                }
            }
            if (f.ring > 0f && f.screen < 0.05f) {
                val ringTopLeft = Offset(227f, 89f)
                val ringSize = Size(26f, 26f)
                drawArc(muted.copy(alpha = 0.3f), 0f, 360f, false, ringTopLeft, ringSize, style = Stroke(3.5f))
                drawArc(accent, -90f, 360f * f.ring, false, ringTopLeft, ringSize, style = Stroke(3.5f, cap = StrokeCap.Round))
            }

            // Side buttons of the other phone: power (upper) and volume-down (lower).
            val powerAmount = maxOf(f.power, f.hold)
            val powerColor = if (powerAmount > 0.05f) accent else line
            if (powerAmount > 0.05f) drawCircle(accent.copy(alpha = 0.25f * powerAmount), 14f, Offset(280f, 80f))
            drawRoundRect(powerColor, Offset(278f - 2f * powerAmount, 68f), Size(4.5f, 24f), CornerRadius(2f))
            val volumeColor = if (f.hold > 0.05f) accent else line
            if (f.hold > 0.05f) drawCircle(accent.copy(alpha = 0.25f * f.hold), 14f, Offset(280f, 112f))
            drawRoundRect(volumeColor, Offset(278f - 2f * f.hold, 100f), Size(4.5f, 24f), CornerRadius(2f))

            // Cable: plugs, a faint track, the drawn part, and the pulse at its head.
            drawRoundRect(line, Offset(98f, 95f), Size(11f, 14f), CornerRadius(3f))
            drawRoundRect(line, Offset(191f, 95f), Size(11f, 14f), CornerRadius(3f))
            drawPath(cable, muted.copy(alpha = 0.28f * f.fade), style = Stroke(5f, cap = StrokeCap.Round))
            if (f.prog > 0f) {
                part.reset()
                measure.getSegment(0f, measure.length * f.prog, part, true)
                drawPath(
                    part,
                    (if (connected) ok else accent).copy(alpha = f.fade),
                    style = Stroke(5.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                if (!connected) {
                    val p = measure.getPosition(measure.length * f.head)
                    drawCircle(accent.copy(alpha = 0.25f * f.fade), 11f, p)
                    drawCircle(accent.copy(alpha = f.fade), 5f, p)
                }
            }

            // Signal arcs above the cable, rippling outward one after another.
            if (f.arcs > 0f && !connected) {
                for (i in 0 until 3) {
                    val w = (f.arcs * 3f - i).coerceIn(0f, 1f)
                    val a = sin(PI * w).toFloat() * f.fade
                    val r = 16f + i * 13f
                    drawArc(
                        accent.copy(alpha = a), -135f, 90f, false,
                        Offset(150f - r, 92f - r), Size(2f * r, 2f * r),
                        style = Stroke(3.2f, cap = StrokeCap.Round)
                    )
                }
            }

            // Connected: a green tick lands on the other phone.
            if (tick > 0f) {
                val c = Offset(278f, 44f)
                drawCircle(ok.copy(alpha = 0.25f * tick), 20f * tick, c)
                drawCircle(ok, 14f * tick, c)
                val k = ((tick - 0.4f) / 0.6f).coerceIn(0f, 1f)
                val first = (k * 2f).coerceAtMost(1f)
                val second = (k * 2f - 1f).coerceAtLeast(0f)
                if (first > 0f) drawLine(Color.White, Offset(272f, 44.5f), Offset(272f + 4f * first, 44.5f + 4.5f * first), 3.2f, StrokeCap.Round)
                if (second > 0f) drawLine(Color.White, Offset(276f, 49f), Offset(276f + 8f * second, 49f - 10f * second), 3.2f, StrokeCap.Round)
            }

            // Failed: a red cross above the cable.
            if (error) {
                val c = Offset(150f, 28f)
                drawCircle(bad.copy(alpha = 0.22f), 20f, c)
                drawCircle(bad, 14f, c)
                drawLine(Color.White, Offset(144f, 22f), Offset(156f, 34f), 3.2f, StrokeCap.Round)
                drawLine(Color.White, Offset(156f, 22f), Offset(144f, 34f), 3.2f, StrokeCap.Round)
            }
        }
    }
}

// ───────────────────────────── chips ─────────────────────────────

/** Power, power + volume, cable: three icons, lit one at a time in step with the loop. No words. */
@Composable
private fun PhaseChips(active: Int) {
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(I.Power, I.VolumePower, I.Usb).forEachIndexed { index, icon ->
            val on = index == active
            val bg by animateColorAsState(if (on) C.inkSoft else C.card, tween(250), label = "chip-bg")
            val edge by animateColorAsState(if (on) C.ink.copy(alpha = 0.55f) else C.line, tween(250), label = "chip-edge")
            val tint by animateColorAsState(if (on) C.ink else C.muted, tween(250), label = "chip-tint")
            Box(
                Modifier.weight(1f).height(60.dp).clip(shape).background(bg).border(1.dp, edge, shape),
                contentAlignment = Alignment.Center
            ) { Ico(icon, tint, 26.dp) }
        }
    }
}
