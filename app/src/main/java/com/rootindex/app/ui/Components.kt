package com.rootindex.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rootindex.app.data.model.Bucket
import com.rootindex.app.data.model.MIN_SAMPLE
import com.rootindex.app.data.model.RootType
import com.rootindex.app.data.model.Status

private val CardShape = RoundedCornerShape(22.dp)

/** App background: two very soft light "bubbles" that the translucent cards sit on. */
fun Modifier.appBackground(): Modifier = drawBehind {
    drawRect(C.bg)
    if (size.minDimension <= 0f) return@drawBehind
    fun glow(color: Color, center: Offset, radius: Float) =
        drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, radius), radius, center)
    glow(Color(0x333F74FF), Offset(size.width, 0f), size.width * 0.95f)
    glow(Color(0x1F7C4DFF), Offset(0f, size.height * 0.62f), size.width * 0.85f)
}

@Composable
fun Ico(image: ImageVector, tint: Color = C.muted, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Icon(image, contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/** Icon inside a soft rounded square. */
@Composable
fun IconBadge(image: ImageVector, tint: Color = C.accent) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) { Ico(image, tint, 24.dp) }
}

@Composable
fun ScreenTitle(title: String, subtitle: String) {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text(title, style = T.title)
        Text(subtitle, style = T.small)
    }
}

@Composable
fun Section(text: String) {
    Text(text, style = T.section, modifier = Modifier.padding(start = 6.dp, top = 10.dp))
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(C.surface)
            .border(1.dp, C.outline, CardShape),
        content = content
    )
}

@Composable
fun Hairline() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(C.outline))
}

/** Label above value, so long values (build fingerprint, kernel) wrap cleanly. */
@Composable
fun InfoRow(icon: ImageVector, label: String, value: String, valueColor: Color = C.text) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = T.small)
            Text(value, style = T.body.copy(color = valueColor, fontWeight = FontWeight.Medium))
        }
    }
}

enum class Mark { YES, NO, UNKNOWN }

/** Solid round status mark: green check, red cross, yellow question. */
@Composable
fun StatusMark(mark: Mark, size: Dp = 40.dp) {
    val (color, image) = when (mark) {
        Mark.YES -> C.ok to I.Check
        Mark.NO -> C.bad to I.Close
        Mark.UNKNOWN -> C.warn to I.Question
    }
    Box(Modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Ico(image, C.onStatus, size * 0.62f)
    }
}

/** One filled box per check. */
@Composable
fun CheckRow(mark: Mark, title: String, detail: String) {
    Panel {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusMark(mark)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                Text(detail, style = T.small)
            }
        }
    }
}

/** Below the minimum sample: three slots (one per device needed). From three devices on: worked/failed ratio. */
@Composable
fun EvidenceBar(success: Int, fail: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val h = size.height
        val radius = CornerRadius(h / 2, h / 2)
        val total = success + fail
        if (total < MIN_SAMPLE) {
            val gap = 5.dp.toPx()
            val w = (size.width - gap * (MIN_SAMPLE - 1)) / MIN_SAMPLE
            for (i in 0 until MIN_SAMPLE) {
                val color = when {
                    i < success -> C.ok
                    i < total -> C.bad
                    else -> C.surface2
                }
                drawRoundRect(color, Offset(i * (w + gap), 0f), Size(w, h), radius)
            }
        } else {
            drawRoundRect(C.bad, Offset.Zero, Size(size.width, h), radius)
            val okWidth = size.width * success / total
            if (okWidth > 0f) drawRoundRect(C.ok, Offset.Zero, Size(okWidth, h), radius)
        }
    }
}

@Composable
fun BucketRow(icon: ImageVector, title: String, caption: String, bucket: Bucket?) {
    val st = bucket?.status ?: Status.UNVERIFIED
    val s = bucket?.success ?: 0
    val f = bucket?.fail ?: 0
    val n = s + f
    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                Text(caption, style = T.small)
            }
        }
        Text(st.label, style = T.h2.copy(color = st.color()))
        EvidenceBar(s, f)
        Text(
            when {
                n == 0 -> "No reports yet"
                n < MIN_SAMPLE -> "$s worked, $f failed. $n of $MIN_SAMPLE devices needed for a community result."
                else -> "$s worked, $f failed across $n devices"
            },
            style = T.small
        )
    }
}

/** Persistent card + temp card(s). [currentPatch] non-null puts this phone's patch first. */
@Composable
fun ModelPanels(buckets: List<Bucket>, currentPatch: String?) {
    val persistent = buckets.firstOrNull { it.rootType == RootType.PERSISTENT.key }
    val temps = buckets.filter { it.rootType == RootType.TEMP.key }.sortedByDescending { it.patch }
    Panel {
        BucketRow(I.Anchor, "Persistent root", "Unlock and flash. Survives reboot.", persistent)
    }
    Panel {
        if (currentPatch != null) {
            val patch = currentPatch.ifBlank { "unknown" }
            BucketRow(I.Bolt, "Temp root", "Patch $patch (this phone)", temps.firstOrNull { it.patch == patch })
            temps.filter { it.patch != patch }.forEach {
                Hairline()
                BucketRow(I.Bolt, "Temp root", "Patch ${it.patch}", it)
            }
        } else if (temps.isEmpty()) {
            BucketRow(I.Bolt, "Temp root", "Exploit based. Depends on the security patch.", null)
        } else {
            temps.forEachIndexed { i, b ->
                if (i > 0) Hairline()
                BucketRow(I.Bolt, "Temp root", "Patch ${b.patch}", b)
            }
        }
    }
}

@Composable
fun PrimaryButton(text: String, icon: ImageVector, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = C.accent,
            contentColor = C.onAccent,
            disabledContainerColor = C.surface2,
            disabledContentColor = C.muted
        )
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = C.accent, strokeWidth = 2.5.dp)
        else Ico(icon, LocalContentColor.current, 22.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
fun GhostButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, C.surface2),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = C.text, disabledContentColor = C.muted)
    ) { Text(text, fontSize = 15.sp, textAlign = TextAlign.Center) }
}
