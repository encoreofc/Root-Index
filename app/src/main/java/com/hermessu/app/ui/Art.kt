package com.hermessu.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.hermessu.app.WizardStep

/**
 * The scene drawn at the top of every step. Each one is a small vector drawing (SVG path data on a
 * 240 x 140 canvas) made of the same few pieces: a rounded outline in the text colour, a soft tinted fill,
 * and one accent stroke. They are built from the current colours, so they follow light and dark.
 */
@Composable
fun StepScene(step: WizardStep, temp: Boolean) {
    val dark = C.dark
    val vector = remember(step, temp, dark) { Scenes.build(step, temp) }
    // A slow float, 3 dp up and down, so the picture is alive without asking for attention.
    val bob by rememberInfiniteTransition(label = "scene-bob").animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "scene-bob-y"
    )
    Image(
        imageVector = vector,
        contentDescription = null,
        modifier = Modifier.fillMaxWidth().height(176.dp).graphicsLayer { translationY = bob * density },
        contentScale = ContentScale.Fit
    )
}

/** A scene by name, for screens that are not one of the seven steps (the Home cards, results). */
@Composable
fun SceneArt(kind: Scene, heightDp: Int = 136) {
    val dark = C.dark
    val vector = remember(kind, dark) { Scenes.build(kind) }
    Image(
        imageVector = vector,
        contentDescription = null,
        modifier = Modifier.fillMaxWidth().height(heightDp.dp),
        contentScale = ContentScale.Fit
    )
}

enum class Scene { CONNECT, DEVICE, UNLOCK, IMAGE, PATCH, FLASH, BOOT_ONCE, VERIFY }

private class Layer(val d: String, val fill: Color? = null, val stroke: Color? = null, val width: Float = 2.5f)

private object Scenes {

    fun build(step: WizardStep, temp: Boolean): ImageVector = build(
        when (step) {
            WizardStep.CONNECT -> Scene.CONNECT
            WizardStep.DEVICE -> Scene.DEVICE
            WizardStep.UNLOCK -> Scene.UNLOCK
            WizardStep.BOOT_IMAGE -> Scene.IMAGE
            WizardStep.PATCH -> Scene.PATCH
            WizardStep.FLASH -> if (temp) Scene.BOOT_ONCE else Scene.FLASH
            WizardStep.VERIFY -> Scene.VERIFY
        }
    )

    fun build(scene: Scene): ImageVector {
        val line = C.text
        val soft = C.chip
        val card = C.card
        val accent = C.ink
        val accentSoft = C.inkSoft
        val ok = C.ok
        val okSoft = C.ok.copy(alpha = 0.16f)
        val muted = C.muted
        val layers: List<Layer> = when (scene) {

            // Two phones and a cable between them, with signal arcs above.
            Scene.CONNECT -> listOf(
                Layer(rr(22f, 28f, 58f, 96f, 11f), card, line, 2.5f),
                Layer(rr(29f, 38f, 44f, 70f, 6f), soft),
                Layer("M42 116 H60", stroke = muted, width = 2.5f),
                Layer(rr(160f, 28f, 58f, 96f, 11f), card, line, 2.5f),
                Layer(rr(167f, 38f, 44f, 70f, 6f), accentSoft),
                Layer("M192 52 L180 76 H189 L185 96 L200 69 H191 Z", accent),
                Layer(rr(76f, 70f, 9f, 14f, 2.5f), line),
                Layer(rr(155f, 70f, 9f, 14f, 2.5f), line),
                Layer("M85 77 C102 77 104 100 120 100 C136 100 138 77 155 77", stroke = accent, width = 3.5f),
                Layer("M108 54 C114 47 126 47 132 54", stroke = accent, width = 2.5f),
                Layer("M99 44 C110 33 130 33 141 44", stroke = accent, width = 2.5f)
            )

            // One phone with spec lines and a tick badge.
            Scene.DEVICE -> listOf(
                Layer(rr(90f, 14f, 60f, 112f, 12f), card, line, 2.5f),
                Layer("M104 42 H136", stroke = muted, width = 3f),
                Layer("M104 58 H128", stroke = muted, width = 3f),
                Layer("M104 74 H136", stroke = muted, width = 3f),
                Layer("M104 90 H120", stroke = muted, width = 3f),
                Layer(circle(152f, 102f, 16f), ok),
                Layer("M144.5 102 L150 107.5 L160 96", stroke = Color.White, width = 3.4f)
            )

            // An open padlock with sparks.
            Scene.UNLOCK -> listOf(
                Layer(rr(86f, 62f, 68f, 54f, 11f), accentSoft, line, 2.5f),
                Layer("M102 62 V46 A18 18 0 0 1 138 46 V52", stroke = line, width = 4f),
                Layer(circle(120f, 85f, 6.5f), line),
                Layer("M120 90 V101", stroke = line, width = 4f),
                Layer("M150 30 L157 23", stroke = accent, width = 3f),
                Layer("M158 42 L168 40", stroke = accent, width = 3f),
                Layer("M90 30 L83 23", stroke = accent, width = 3f)
            )

            // A file with a chip on it.
            Scene.IMAGE -> listOf(
                Layer("M84 14 H132 L158 40 V118 A10 10 0 0 1 148 128 H84 A10 10 0 0 1 74 118 V24 A10 10 0 0 1 84 14 Z", card, line, 2.5f),
                Layer("M132 14 V34 A6 6 0 0 0 138 40 H158", stroke = line, width = 2.5f),
                Layer(rr(92f, 56f, 32f, 32f, 6f), accentSoft, accent, 2.5f),
                Layer("M100 56 V49 M116 56 V49 M100 88 V95 M116 88 V95 M92 64 H85 M92 80 H85 M124 64 H131 M124 80 H131", stroke = accent, width = 2.5f),
                Layer("M88 108 H132", stroke = muted, width = 3f)
            )

            // A chip being modified: plus badge.
            Scene.PATCH -> listOf(
                Layer(rr(82f, 34f, 76f, 76f, 12f), card, line, 2.5f),
                Layer(rr(102f, 54f, 36f, 36f, 7f), accentSoft, accent, 2.5f),
                Layer("M96 34 V24 M120 34 V24 M144 34 V24 M96 110 V120 M120 110 V120 M144 110 V120 M82 52 H72 M82 72 H72 M82 92 H72 M158 52 H168 M158 72 H168 M158 92 H168", stroke = line, width = 2.5f),
                Layer(circle(162f, 36f, 15f), accent),
                Layer("M162 28 V44 M154 36 H170", stroke = C.onInk, width = 3.2f)
            )

            // Image going into a phone.
            Scene.FLASH -> listOf(
                Layer(rr(86f, 36f, 68f, 96f, 12f), card, line, 2.5f),
                Layer(rr(93f, 50f, 54f, 70f, 6f), accentSoft),
                Layer("M120 4 V58", stroke = accent, width = 4f),
                Layer("M106 44 L120 58 L134 44", stroke = accent, width = 4f),
                Layer("M123 74 L112 98 H121 L118 114 L131 90 H122 Z", accent)
            )

            // A phone and a clock: boots now, gone later.
            Scene.BOOT_ONCE -> listOf(
                Layer(rr(66f, 22f, 64f, 100f, 12f), card, line, 2.5f),
                Layer(rr(73f, 36f, 50f, 72f, 6f), accentSoft),
                Layer("M100 54 L89 76 H98 L95 94 L108 70 H99 Z", accent),
                Layer(circle(154f, 92f, 28f), card, line, 2.5f),
                Layer("M154 76 V92 L165 99", stroke = accent, width = 3.5f),
                Layer("M142 60 L137 54 M154 56 V48 M166 60 L171 54", stroke = accent, width = 3f)
            )

            // A shield with a tick.
            Scene.VERIFY -> listOf(
                Layer("M120 12 L170 30 V70 C170 100 148 120 120 130 C92 120 70 100 70 70 V30 Z", okSoft, ok, 3f),
                Layer("M97 70 L113 86 L145 52", stroke = ok, width = 6f)
            )
        }

        val builder = ImageVector.Builder("scene", 240.dp, 140.dp, 240f, 140f)
        layers.forEach { layer ->
            builder.addPath(
                pathData = PathParser().parsePathString(layer.d).toNodes(),
                fill = layer.fill?.let { SolidColor(it) },
                stroke = layer.stroke?.let { SolidColor(it) },
                strokeLineWidth = if (layer.stroke != null) layer.width else 0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
        return builder.build()
    }

    /** Rounded rectangle as path data. */
    private fun rr(x: Float, y: Float, w: Float, h: Float, r: Float): String =
        "M ${x + r} $y H ${x + w - r} A $r $r 0 0 1 ${x + w} ${y + r} V ${y + h - r} " +
            "A $r $r 0 0 1 ${x + w - r} ${y + h} H ${x + r} A $r $r 0 0 1 $x ${y + h - r} " +
            "V ${y + r} A $r $r 0 0 1 ${x + r} $y Z"

    private fun circle(cx: Float, cy: Float, r: Float): String =
        "M ${cx - r} $cy A $r $r 0 1 1 ${cx + r} $cy A $r $r 0 1 1 ${cx - r} $cy Z"
}
