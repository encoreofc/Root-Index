package com.rootindex.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rootindex.app.WizardStep

private val CardShape = RoundedCornerShape(26.dp)

/** Flat lavender page fill. No gradient blobs, no glow — just the one colour. */
fun Modifier.appBackground(): Modifier = background(C.bg)

@Composable
fun Ico(image: ImageVector, tint: Color = C.muted, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Icon(image, contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/** Icon on a soft tinted circle. No border. */
@Composable
fun IconBadge(image: ImageVector, tint: Color = C.accent) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) { Ico(image, tint, 24.dp) }
}

/** Flat tinted pill, no border. */
@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        text,
        style = T.tag.copy(color = color),
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.14f))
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

/** Flat card: one fill colour, no border, no translucency. */
@Composable
fun Panel(modifier: Modifier = Modifier, tint: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(tint?.copy(alpha = 0.16f) ?: C.card),
        content = content
    )
}

@Composable
fun Hairline() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(C.line))
}

/**
 * Label above value, so long values (build fingerprint, kernel) wrap cleanly.
 * [icon] is accepted for source compatibility with existing call sites but is no longer drawn —
 * one less decoration per row, closer to a plain settings-style list.
 */
@Composable
fun InfoRow(icon: ImageVector, label: String, value: String, valueColor: Color = C.text) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(label, style = T.small)
        Text(value, style = T.body.copy(color = valueColor, fontWeight = FontWeight.Medium))
    }
}

/** A tappable settings-style row: icon, title, subtitle, chevron. */
@Composable
fun SettingsRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Panel(Modifier.clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                Text(subtitle, style = T.small)
            }
            Ico(I.Chevron, C.muted, 22.dp)
        }
    }
}

/**
 * Progress through the seven wizard stages: "Step n of 7" on the left, the current stage name on the right,
 * and one segment per stage underneath (filled up to and including the current one).
 */
@Composable
fun StepIndicator(current: WizardStep, modifier: Modifier = Modifier) {
    val steps = WizardStep.entries
    Column(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Step ${current.ordinal + 1} of ${steps.size}", style = T.section)
            Text(current.label, style = T.section.copy(color = C.text))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            steps.forEach { step ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (step.ordinal <= current.ordinal) C.accent else C.line)
                )
            }
        }
    }
}

enum class Mark(val word: String) { YES("Yes"), NO("No"), UNKNOWN("Unknown") }

fun Mark.color(): Color = when (this) {
    Mark.YES -> C.ok
    Mark.NO -> C.bad
    Mark.UNKNOWN -> C.unknown
}

/** Flat status mark: check, cross or question inside a tinted circle. No border. */
@Composable
fun StatusMark(mark: Mark, size: Dp = 46.dp) {
    val color = mark.color()
    val image = when (mark) {
        Mark.YES -> I.Check
        Mark.NO -> I.Close
        Mark.UNKNOWN -> I.Question
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) { Ico(image, color, size * 0.55f) }
}

/** One flat card per check. */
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
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = C.onInk, strokeWidth = 2.5.dp)
        else Ico(icon, LocalContentColor.current, 24.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** Secondary action as a flat card. */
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

enum class RootTab { HOME, SETTINGS }

/** The two root tabs. The selected one sits on a soft accent-tinted pill, like the rest of the app's flat style. */
@Composable
fun BottomNav(current: RootTab, onSelect: (RootTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(C.navBar).navigationBarsPadding().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        NavItem(I.Home, "Home", current == RootTab.HOME) { onSelect(RootTab.HOME) }
        Spacer(Modifier.width(56.dp))
        NavItem(I.Settings, "Settings", current == RootTab.SETTINGS) { onSelect(RootTab.SETTINGS) }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) C.accent.copy(alpha = 0.16f) else Color.Transparent)
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) { Ico(icon, if (selected) C.accent else C.muted, 24.dp) }
        Text(
            label,
            style = T.tag.copy(
                color = if (selected) C.accent else C.muted,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        )
    }
}
