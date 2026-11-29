package com.rootindex.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import com.rootindex.app.data.model.RootType
import com.rootindex.app.data.model.Status

private val CardShape = RoundedCornerShape(26.dp)

/** Pale background with two faint tints, so the translucent white cards read as glass. */
fun Modifier.appBackground(): Modifier = drawBehind {
    drawRect(C.bg)
    if (size.minDimension <= 0f) return@drawBehind
    fun glow(color: Color, center: Offset, radius: Float) =
        drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, radius), radius, center)
    glow(Color(0x4D7FD1B0), Offset(size.width, size.height * 0.04f), size.width * 1.05f)
    glow(Color(0x38B9A7C9), Offset(0f, size.height * 0.68f), size.width * 0.95f)
}

@Composable
fun Ico(image: ImageVector, tint: Color = C.muted, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Icon(image, contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/** Icon inside a glass rounded square. */
@Composable
fun IconBadge(image: ImageVector, tint: Color = C.ink) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.size(48.dp).clip(shape).background(tint.copy(alpha = 0.07f)).border(1.dp, tint.copy(alpha = 0.10f), shape),
        contentAlignment = Alignment.Center
    ) { Ico(image, tint, 26.dp) }
}

/** Glass tag: tinted fill, fine edge, coloured text. */
@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        text,
        style = T.tag.copy(color = color),
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.09f))
            .border(1.dp, color.copy(alpha = 0.24f), shape)
            .padding(horizontal = 11.dp, vertical = 6.dp)
    )
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(start = 4.dp, top = 22.dp, bottom = 6.dp)) {
        Text(title, style = T.title)
        if (subtitle != null) Text(subtitle, style = T.small)
    }
}

@Composable
fun BackButton(onClick: () -> Unit) {
    Box(
        Modifier.padding(top = 6.dp).size(48.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Ico(I.Back, C.text, 28.dp) }
}

@Composable
fun Section(text: String) {
    Text(text, style = T.section, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
}

@Composable
fun Panel(modifier: Modifier = Modifier, tint: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(C.glass)
            .background(tint?.copy(alpha = 0.10f) ?: Color.Transparent)
            .border(1.dp, tint?.copy(alpha = 0.28f) ?: C.glassEdge, CardShape),
        content = content
    )
}

@Composable
fun Hairline() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(C.line))
}

/** Label above value, so long values (build fingerprint, kernel) wrap cleanly. */
@Composable
fun InfoRow(icon: ImageVector, label: String, value: String, valueColor: Color = C.text) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = T.small)
            Text(value, style = T.body.copy(color = valueColor, fontWeight = FontWeight.Medium))
        }
    }
}

enum class Mark(val word: String) { YES("Yes"), NO("No"), UNKNOWN("Unknown") }

fun Mark.color(): Color = when (this) {
    Mark.YES -> C.ok
    Mark.NO -> C.bad
    Mark.UNKNOWN -> C.unknown
}

/** Glass status mark: check, cross or question inside a tinted circle. */
@Composable
fun StatusMark(mark: Mark, size: Dp = 46.dp) {
    val color = mark.color()
    val image = when (mark) {
        Mark.YES -> I.Check
        Mark.NO -> I.Close
        Mark.UNKNOWN -> I.Question
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.10f)).border(1.dp, color.copy(alpha = 0.28f), CircleShape),
        contentAlignment = Alignment.Center
    ) { Ico(image, color, size * 0.55f) }
}

/** One glass box per check. */
@Composable
fun CheckRow(mark: Mark, title: String, detail: String) {
    Panel {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusMark(mark)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                Text(detail, style = T.small)
            }
            Spacer(Modifier.width(10.dp))
            Tag(mark.word, mark.color())
        }
    }
}

/** Share of devices that rooted (emerald) against failed (crimson). */
@Composable
fun EvidenceBar(success: Int, fail: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val h = size.height
        val radius = CornerRadius(h / 2, h / 2)
        val total = success + fail
        drawRoundRect(if (total == 0) C.line else C.bad, Offset.Zero, Size(size.width, h), radius)
        if (success > 0) drawRoundRect(C.ok, Offset.Zero, Size(size.width * success / total, h), radius)
    }
}

@Composable
fun BucketRow(icon: ImageVector, title: String, caption: String, bucket: Bucket?) {
    val st = bucket?.status ?: Status.UNVERIFIED
    val s = bucket?.success ?: 0
    val f = bucket?.fail ?: 0
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                Text(caption, style = T.small)
            }
        }
        Tag(st.label, st.color())
        EvidenceBar(s, f)
        Text(if (s + f == 0) "No reports yet" else "$s worked, $f failed", style = T.small)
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 62.dp),
        shape = RoundedCornerShape(31.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = C.ink,
            contentColor = C.onInk,
            disabledContainerColor = C.line,
            disabledContentColor = C.muted
        )
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = C.ink, strokeWidth = 2.5.dp)
        else Ico(icon, LocalContentColor.current, 24.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** Secondary action as a glass card. */
@Composable
fun GhostButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Panel {
        Text(
            text,
            style = T.body.copy(color = if (enabled) C.text else C.muted, fontWeight = FontWeight.Medium),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(18.dp)
        )
    }
}
