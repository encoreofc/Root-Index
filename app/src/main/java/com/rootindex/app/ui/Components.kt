package com.rootindex.app.ui

import androidx.annotation.DrawableRes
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rootindex.app.R
import com.rootindex.app.data.device.BootState
import com.rootindex.app.data.model.Bucket
import com.rootindex.app.data.model.MIN_SAMPLE
import com.rootindex.app.data.model.RootType
import com.rootindex.app.data.model.Status

@Composable
fun Ico(@DrawableRes id: Int, tint: Color = C.muted, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Icon(painterResource(id), contentDescription = null, tint = tint, modifier = modifier.size(size))
}

@Composable
fun Section(text: String) {
    Text(text, style = T.section, modifier = Modifier.padding(top = 10.dp))
}

/** One bordered surface; rows inside are separated by hairlines instead of nested cards. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(C.surface)
            .border(1.dp, C.outline, shape),
        content = content
    )
}

@Composable
fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(C.outline))
}

@Composable
fun KeyValue(key: String, value: String, valueColor: Color = C.text) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(key, style = T.small.copy(fontSize = 13.sp))
        Text(
            value.ifBlank { "-" },
            style = T.body.copy(color = valueColor),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false).padding(start = 16.dp)
        )
    }
}

@Composable
fun BootRow(state: BootState?) {
    val (label, icon, color) = when (state) {
        BootState.LOCKED -> Triple("Locked", R.drawable.ic_lock, C.text)
        BootState.UNLOCKED -> Triple("Unlocked", R.drawable.ic_unlock, C.warn)
        BootState.UNKNOWN -> Triple("Unknown", R.drawable.ic_lock, C.muted)
        null -> Triple("Reading", R.drawable.ic_lock, C.muted)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Bootloader", style = T.small.copy(fontSize = 13.sp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(icon, color, 16.dp)
            Spacer(Modifier.width(6.dp))
            Text(label, style = T.body.copy(color = color))
        }
    }
}

/**
 * Below the minimum sample the bar is three slots (one per device needed): green = worked, red = failed,
 * dim = still missing. From three devices on it becomes a proportional worked/failed bar.
 */
@Composable
fun EvidenceBar(success: Int, fail: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val h = size.height
        val radius = CornerRadius(h / 2, h / 2)
        val total = success + fail
        if (total < MIN_SAMPLE) {
            val gap = 4.dp.toPx()
            val w = (size.width - gap * (MIN_SAMPLE - 1)) / MIN_SAMPLE
            for (i in 0 until MIN_SAMPLE) {
                val color = when {
                    i < success -> C.ok
                    i < success + fail -> C.bad
                    else -> C.outline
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
fun BucketRow(title: String, caption: String?, bucket: Bucket?) {
    val st = bucket?.status ?: Status.UNVERIFIED
    val s = bucket?.success ?: 0
    val f = bucket?.fail ?: 0
    val n = s + f
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                if (caption != null) Text(caption, style = T.small)
            }
            Text(st.label, style = T.body.copy(color = st.color(), fontWeight = FontWeight.SemiBold))
        }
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

/** Persistent row + temp rows. [currentPatch] non-null puts this phone's patch first, with the others below. */
@Composable
fun ModelPanel(buckets: List<Bucket>, currentPatch: String?) {
    val persistent = buckets.firstOrNull { it.rootType == RootType.PERSISTENT.key }
    val temps = buckets.filter { it.rootType == RootType.TEMP.key }.sortedByDescending { it.patch }
    Panel {
        BucketRow("Persistent root", "Bootloader unlock and flash. Survives reboot.", persistent)
        Hairline()
        if (currentPatch != null) {
            BucketRow("Temp root", "Patch ${currentPatch.ifBlank { "unknown" }}, this phone", temps.firstOrNull { it.patch == currentPatch })
            temps.filter { it.patch != currentPatch }.forEach {
                Hairline()
                BucketRow("Temp root", "Patch ${it.patch}", it)
            }
        } else if (temps.isEmpty()) {
            BucketRow("Temp root", "Exploit based. Depends on the security patch.", null)
        } else {
            temps.forEachIndexed { i, b ->
                if (i > 0) Hairline()
                BucketRow("Temp root", "Patch ${b.patch}", b)
            }
        }
    }
}

@Composable
fun PrimaryButton(text: String, @DrawableRes icon: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = C.accent,
            contentColor = C.onAccent,
            disabledContainerColor = C.surface2,
            disabledContentColor = C.muted
        )
    ) {
        Ico(icon, LocalContentColor.current, 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun GhostButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(46.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, C.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = C.text, disabledContentColor = C.muted)
    ) { Text(text) }
}
