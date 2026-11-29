package com.rootindex.app.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rootindex.app.WizardStep

private val CardShape = RoundedCornerShape(24.dp)

/** One short spring for every press: quick, no wobble. */
private val PressSpring = spring<Float>(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)

/** Pure white page. Nothing behind it, nothing on it that is not content. */
fun Modifier.appBackground(): Modifier = background(C.bg)

// ───────────────────────────── icons, badges, tags ─────────────────────────────

@Composable
fun Ico(image: ImageVector, tint: Color = C.muted, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Icon(image, contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/**
 * Icon on a soft grey circle. The circle is always neutral; only the icon may carry a signal colour
 * (green / red / amber), so colour stays small and meaningful.
 */
@Composable
fun IconBadge(image: ImageVector, tint: Color = C.ink) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(C.chip),
        contentAlignment = Alignment.Center
    ) { Ico(image, tint, 24.dp) }
}

/** Neutral pill with a small coloured dot. The word carries the meaning, the dot only backs it up. */
@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(C.chip).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(7.dp))
        Text(text, style = T.tag.copy(color = C.text))
    }
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(start = 4.dp, top = 22.dp, bottom = 6.dp)) {
        Text(title, style = T.title, modifier = Modifier.semantics { heading() })
        if (subtitle != null) Text(subtitle, style = T.small)
    }
}

@Composable
fun Section(text: String) {
    Text(text, style = T.section, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
}

@Composable
fun Hairline() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(C.line))
}

// ───────────────────────────── touch, press and haptics ─────────────────────────────

/** How strong the vibration is for a tap. */
enum class Feel { NONE, TICK, CLICK }

/**
 * A tap target that shrinks very slightly while pressed, shows the ripple and gives the haptic tap.
 * Use this instead of a bare clickable so every touch in the app feels the same.
 */
fun Modifier.softClick(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    feel: Feel = Feel.TICK,
    pressedScale: Float = 0.985f,
    onClick: () -> Unit
): Modifier = composed {
    val haptics = LocalHaptics.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) pressedScale else 1f, PressSpring, label = "press")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(
            interactionSource = source,
            indication = LocalIndication.current,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role
        ) {
            when (feel) {
                Feel.TICK -> haptics.tick()
                Feel.CLICK -> haptics.click()
                Feel.NONE -> Unit
            }
            onClick()
        }
}

/** A row that toggles when tapped anywhere, with the on/off haptic. */
fun Modifier.softToggleable(
    value: Boolean,
    role: Role? = null,
    onValueChange: (Boolean) -> Unit
): Modifier = composed {
    val haptics = LocalHaptics.current
    this.toggleable(
        value = value,
        role = role,
        onValueChange = { on ->
            haptics.toggle(on)
            onValueChange(on)
        }
    )
}

@Composable
fun BackButton(onClick: () -> Unit) {
    Box(
        Modifier
            .padding(top = 6.dp)
            .size(48.dp)
            .clip(CircleShape)
            .softClick(onClickLabel = "Back", role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Ico(I.Back, C.text, 26.dp) }
}

// ───────────────────────────── glass card ─────────────────────────────

/**
 * Soft glass card: a faint top-to-bottom milk gradient, a 1 dp hairline edge and a very light drop shadow.
 * On a white page that reads as frosted glass without any blur cost. With [tint] the edge turns into the
 * signal colour (green / red / amber); the fill stays neutral. With [onClick] the whole card is one tap target.
 */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    tint: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val haptics = LocalHaptics.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.985f else 1f, PressSpring, label = "panel-press")

    // Android 8 and 8.1 cannot soften a shadow's colour, so they get a thinner one.
    val lift = if (Build.VERSION.SDK_INT >= 28) 6.dp else 1.dp
    val edge: Brush = if (tint != null) SolidColor(tint.copy(alpha = 0.45f))
    else Brush.verticalGradient(listOf(C.edgeTop, C.edgeBottom))

    var m = modifier.fillMaxWidth()
    if (onClick != null) m = m.graphicsLayer { scaleX = scale; scaleY = scale }
    m = m.shadow(lift, CardShape, clip = false, ambientColor = C.shadowAmbient, spotColor = C.shadowSpot)
        .clip(CardShape)
    if (onClick != null) {
        m = m.clickable(
            interactionSource = source,
            indication = LocalIndication.current,
            role = Role.Button
        ) {
            haptics.tick()
            onClick()
        }
    }
    Column(
        m
            .background(Brush.verticalGradient(listOf(C.glassTop, C.glassBottom)))
            .border(1.dp, edge, CardShape),
        content = content
    )
}

/**
 * Label above value, so long values (build fingerprint, kernel) wrap cleanly.
 * [icon] is accepted for source compatibility with existing call sites but is not drawn.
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
    Panel(onClick = onClick) {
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
 * A settings row with a switch. It does not vibrate by itself: the caller decides, because the haptics
 * switch must stay silent when it turns the vibration off.
 */
@Composable
fun ToggleRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Panel {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBadge(icon)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.h2)
                Text(subtitle, style = T.small)
            }
            Spacer(Modifier.width(12.dp))
            SoftSwitch(checked = checked, onCheckedChange = null)
        }
    }
}

// ───────────────────────────── progress and status ─────────────────────────────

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
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(if (step.ordinal <= current.ordinal) C.ink else C.track)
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

/** Status mark: check, cross or question, drawn in the signal colour on a neutral circle. */
@Composable
fun StatusMark(mark: Mark, size: Dp = 46.dp) {
    val color = mark.color()
    val image = when (mark) {
        Mark.YES -> I.Check
        Mark.NO -> I.Close
        Mark.UNKNOWN -> I.Question
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(C.chip),
        contentAlignment = Alignment.Center
    ) { Ico(image, color, size * 0.5f) }
}

/** One glass card per check. */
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

// ───────────────────────────── buttons, switch, search ─────────────────────────────

/** The one darkest thing on a screen: the main action. A real Material 3 Button, with a firm haptic click. */
@Composable
fun PrimaryButton(text: String, icon: ImageVector, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    val haptics = LocalHaptics.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, PressSpring, label = "primary-press")

    Button(
        onClick = {
            haptics.click()
            onClick()
        },
        enabled = enabled && !busy,
        interactionSource = source,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = C.ink,
            contentColor = C.onInk,
            disabledContainerColor = C.chip,
            disabledContentColor = C.muted
        )
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = LocalContentColor.current, strokeWidth = 2.5.dp)
        else Ico(icon, LocalContentColor.current, 24.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** Secondary action as a glass card. */
@Composable
fun GhostButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Panel(onClick = if (enabled) onClick else null) {
        Text(
            text,
            style = T.body.copy(color = if (enabled) C.text else C.muted, fontWeight = FontWeight.Medium),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 16.dp)
        )
    }
}

/** Text button for dialogs, with the same haptic click as the rest of the app. */
@Composable
fun SoftTextButton(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val haptics = LocalHaptics.current
    androidx.compose.material3.TextButton(
        onClick = {
            haptics.click()
            onClick()
        },
        colors = ButtonDefaults.textButtonColors(contentColor = C.ink),
        content = content
    )
}

/** Material 3 switch in the app's colours: ink when on, soft grey when off. Vibrates on every change. */
@Composable
fun SoftSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val haptics = LocalHaptics.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { change ->
            { on: Boolean ->
                haptics.toggle(on)
                change(on)
            }
        },
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = C.ink,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = C.switchOff,
            uncheckedBorderColor = Color.Transparent
        )
    )
}

/** Pill-shaped search field with a clear button. Plain Compose, no Material text-field chrome. */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = T.body,
        cursorBrush = SolidColor(C.ink),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(CircleShape)
                    .background(C.chip)
                    .padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Ico(I.Search, C.muted, 22.dp)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = T.body.copy(color = C.muted))
                    inner()
                }
                if (value.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .softClick(onClickLabel = "Clear", role = Role.Button) { onValueChange("") },
                        contentAlignment = Alignment.Center
                    ) { Ico(I.Close, C.muted, 16.dp) }
                }
            }
        }
    )
}

// ───────────────────────────── bottom tabs ─────────────────────────────

enum class RootTab { HOME, SUPERUSER, SETTINGS }

/**
 * Three tabs on a plain white bar with a hairline above it. Selected = ink icon with a heavier stroke and a
 * bold label; the rest are grey. No pill, no colour, nothing that moves except the small press.
 */
@Composable
fun BottomNav(current: RootTab, onSelect: (RootTab) -> Unit) {
    val haptics = LocalHaptics.current
    fun pick(tab: RootTab) {
        if (tab == current) return
        haptics.tick()
        onSelect(tab)
    }
    Column(Modifier.fillMaxWidth().background(C.navBar)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp)) {
            NavItem(I.Home, I.HomeOn, "Home", current == RootTab.HOME) { pick(RootTab.HOME) }
            NavItem(I.Shield, I.ShieldOn, "Superuser", current == RootTab.SUPERUSER) { pick(RootTab.SUPERUSER) }
            NavItem(I.Settings, I.SettingsOn, "Settings", current == RootTab.SETTINGS) { pick(RootTab.SETTINGS) }
        }
    }
}

@Composable
private fun RowScope.NavItem(icon: ImageVector, iconOn: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, PressSpring, label = "nav-press")
    Column(
        Modifier
            .weight(1f)
            .heightIn(min = 64.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = source, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Ico(if (selected) iconOn else icon, if (selected) C.ink else C.muted, 26.dp)
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = TextStyle(
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) C.ink else C.muted
            )
        )
    }
}
