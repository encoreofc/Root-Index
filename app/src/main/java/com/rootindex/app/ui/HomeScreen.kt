package com.rootindex.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rootindex.app.MainViewModel
import com.rootindex.app.UiState
import com.rootindex.app.data.device.BootState
import com.rootindex.app.data.device.Verdict
import com.rootindex.app.data.model.Estimate
import com.rootindex.app.data.model.Factor
import com.rootindex.app.data.model.FactorKind
import com.rootindex.app.data.model.Lock
import com.rootindex.app.data.model.RootType
import com.rootindex.app.data.model.estimate

private fun estimateOf(s: UiState): Estimate = estimate(
    signals = s.signals,
    lock = when (s.boot?.state) {
        BootState.LOCKED -> Lock.LOCKED
        BootState.UNLOCKED -> Lock.UNLOCKED
        else -> Lock.UNKNOWN
    },
    community = s.buckets.firstOrNull { it.rootType == RootType.PERSISTENT.key },
    communityKnown = !s.loading && s.communityError == null,
    provenHere = s.decision?.verdict == Verdict.PERSISTENT
)

private fun FactorKind.icon(): ImageVector = when (this) {
    FactorKind.OEM -> I.Unlock
    FactorKind.COMMUNITY -> I.People
    FactorKind.KERNEL -> I.Chip
    FactorKind.BOOTLOADER -> I.Shield
}

/** The answer, large and alone on a dark card. */
@Composable
private fun HeroCard(e: Estimate) {
    val soft = Color.White.copy(alpha = 0.74f)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF12171B), Color(0xFF0F4A38))))
            .padding(28.dp)
    ) {
        Text("Persistent root", style = T.section.copy(color = soft))
        Spacer(Modifier.height(8.dp))
        Text(
            e.percent?.let { "$it%" } ?: "\u2014",
            style = T.title.copy(color = Color.White, fontSize = 80.sp, lineHeight = 88.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp)
        )
        Text(e.label, style = T.hero.copy(color = Color.White))
        Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f))) {
            val percent = e.percent ?: 0
            if (percent > 0) {
                Box(
                    Modifier
                        .fillMaxWidth(percent / 100f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(Color(0xFF3FBF92), Color(0xFFB5F2D8))))
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(e.note, style = T.small.copy(color = soft))
    }
}

@Composable
private fun SignalTile(f: Factor, modifier: Modifier) {
    val color = when {
        f.earned == null -> C.unknown
        f.earned == f.max -> C.ok
        // A locked bootloader is the normal state, not a failure.
        f.earned == 0 && f.kind != FactorKind.BOOTLOADER -> C.bad
        else -> C.mixed
    }
    Panel(modifier) {
        Column(Modifier.padding(20.dp)) {
            IconBadge(f.kind.icon(), color)
            Spacer(Modifier.height(18.dp))
            Text(f.title, style = T.small)
            Text(f.detail, style = T.h2.copy(color = color))
        }
    }
}

@Composable
fun HomeScreen(vm: MainViewModel, onOpenDevice: () -> Unit) {
    val s = vm.ui
    val fp = s.fp
    val e = estimateOf(s)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenTitle("Root Index")

        Panel {
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Device details", onClick = onOpenDevice).padding(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBadge(I.Phone)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("${fp.brandName} ${fp.model}", style = T.h2)
                    Text("Android ${fp.release} · Patch ${fp.securityPatch.ifBlank { "unknown" }}", style = T.small)
                }
                Ico(I.Chevron, C.muted, 24.dp)
            }
        }

        HeroCard(e)

        e.factors.chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                pair.forEach { SignalTile(it, Modifier.weight(1f).fillMaxHeight()) }
            }
        }

        PrimaryButton("Cable check: coming soon", I.Usb, enabled = false) {}

        s.communityError?.let {
            Text("Database error: $it", style = T.small.copy(color = C.bad))
            GhostButton("Retry", onClick = vm::refreshCommunity)
        }

        val temp = s.buckets.firstOrNull { it.rootType == RootType.TEMP.key && it.patch == fp.securityPatch }
        if (temp != null) {
            Panel { BucketRow(I.Bolt, "Temp root", "Reports for your security patch", temp) }
        }
        Spacer(Modifier.height(8.dp))
    }
}
