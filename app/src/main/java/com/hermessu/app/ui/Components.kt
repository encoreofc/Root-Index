package com.hermessu.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Surface
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermessu.app.WizardStep

private val CardShape = RoundedCornerShape(16.dp)
private val ButtonShape = RoundedCornerShape(14.dp)

/** One short spring for every press: quick, no wobble. */
private val PressSpring = spring<Float>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium)

/** True while the Temporary flow is on screen; the stepper then calls the write stage "Boot once". */
val LocalTempMode = compositionLocalOf { false }

/** The grouped-list page colour. Nothing behind it, nothing on it that is not content. */
fun Modifier.appBackground(): Modifier = background(C.bg)

// ───────────────────────────── icons, badges, tags ─────────────────────────────

@Composable
fun Ico(image: ImageVector, tint: Color = C.muted, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Icon(image, contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/**
 * The Settings-app icon: a small rounded square in the signal or tint colour with a white glyph.
 * Colour here is the only thing that says what kind of row it is, and the row always has words as well.
 */
@Composable
fun IconBadge(image: ImageVector, tint: Color = C.ink) {
    Box(
        Modifier
            .shadow(14.dp, RoundedCornerShape(12.dp), ambientColor = tint, spotColor = tint)
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.92f), tint)))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) { Ico(image, C.onInk, 21.dp) }
}

/** Neutral pill with a small coloured dot. The word carries the meaning, the dot only backs it up. */
@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(C.chip).padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(7.dp))
        Text(text, style = T.tag.copy(color = C.text))
    }
}

/** iOS large title. [large] false gives a smaller, denser heading for a screen whose title is not the
 *  main event (Home, where the root answer below it carries the weight). */
@Composable
fun ScreenTitle(title: String, subtitle: String? = null, large: Boolean = true) {
    Column(Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp)) {
        Text(title, style = if (large) T.title else T.hero, modifier = Modifier.semantics { heading() })
        if (subtitle != null) Text(subtitle, style = T.small)
    }
}

/** Small upper-case caption above a group, like a grouped table's header. */
@Composable
fun Section(text: String) {
    Text(text.uppercase(), style = T.section, modifier = Modifier.padding(start = 16.dp, top = 10.dp))
}

/** Inset separator between rows of one group. */
@Composable
fun Hairline() {
    Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(C.line))
}

// ───────────────────────────── touch, press and haptics ─────────────────────────────

/** How strong the vibration is for a tap. */
enum class Feel { NONE, TICK, CLICK }

/**
 * A tap target that dims and shrinks very slightly while pressed, the way iOS controls do, and gives the
 * haptic tap. There is no ripple: a press is shown by the control itself. Use this instead of a bare
 * clickable so every touch in the app feels the same.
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
    val down = pressed && enabled
    val scale by animateFloatAsState(if (down) pressedScale else 1f, PressSpring, label = "press")
    val fade by animateFloatAsState(if (down) 0.6f else 1f, PressSpring, label = "fade")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale; alpha = fade }
        .clickable(
            interactionSource = source,
            indication = null,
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

/** iOS back control: a chevron and the word, in the tint colour. */
@Composable
fun BackButton(onClick: () -> Unit) {
    Row(
        Modifier
            .padding(top = 2.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .softClick(onClickLabel = "Back", role = Role.Button, onClick = onClick)
            .padding(end = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Ico(I.BackChevron, C.ink, 28.dp)
        Text("Back", style = T.body.copy(color = C.ink))
    }
}

// ───────────────────────────── grouped card ─────────────────────────────

/**
 * A rounded group on the grey page. Flat, like iOS: no shadow, no gradient. With [tint] a thin outline in
 * the signal colour (green / red / orange) marks it; with [onClick] the whole card is one tap target that
 * dims while pressed.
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
    val fade by animateFloatAsState(if (pressed && onClick != null) 0.6f else 1f, PressSpring, label = "panel-press")

    var m = modifier.fillMaxWidth().graphicsLayer { alpha = fade }.clip(CardShape)
    if (onClick != null) {
        m = m.clickable(interactionSource = source, indication = null, role = Role.Button) {
            haptics.tick()
            onClick()
        }
    }
    // A faint top-lit gradient on every card, so even an untinted panel reads as machined rather
    // than a flat rectangle dropped on the page.
    m = m.background(C.cardBrush())
    m = if (tint != null) m.border(1.5.dp, tint.copy(alpha = 0.55f), CardShape) else m.border(1.dp, C.line, CardShape)
    Column(m, content = content)
}

/**
 * A "title left, value right" row. The value is the secondary colour unless [valueColor] says otherwise,
 * and wraps on its own lines, so a long build fingerprint or kernel string stays readable.
 * [icon] is accepted for source compatibility with existing call sites but is not drawn.
 */
@Composable
fun InfoRow(icon: ImageVector, label: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(label, style = T.body, modifier = Modifier.weight(0.4f))
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = T.body.copy(color = if (valueColor == Color.Unspecified) C.muted else valueColor),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.6f)
        )
    }
}

/** A tappable settings-style row: icon, title, subtitle, chevron. */
@Composable
fun SettingsRow(icon: ImageVector, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Panel(onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.body)
                if (subtitle != null) Text(subtitle, style = T.small)
            }
            Ico(I.Chevron, C.muted, 20.dp)
        }
    }
}

/**
 * A settings row with a switch. It does not vibrate by itself: the caller decides, because the haptics
 * switch must stay silent when it turns the vibration off.
 */
@Composable
fun ToggleRow(icon: ImageVector, title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Panel {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBadge(icon)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.body)
                if (subtitle != null) Text(subtitle, style = T.small)
            }
            Spacer(Modifier.width(12.dp))
            SoftSwitch(checked = checked, onCheckedChange = null)
        }
    }
}

/**
 * A short row of icon-led steps, each just a glyph and two or three words — the compact alternative
 * to a column of numbered sentences, for instructions that are really just "do this, then this".
 */
@Composable
fun IconStepStrip(steps: List<Pair<ImageVector, String>>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        steps.forEach { (icon, caption) ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(C.cardBrush())
                    .border(1.dp, C.line, RoundedCornerShape(14.dp))
                    .padding(vertical = 14.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Ico(icon, C.muted, 21.dp)
                Text(
                    caption,
                    style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = C.muted, lineHeight = 15.sp),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

// ───────────────────────────── progress and status ─────────────────────────────

/**
 * Header of every step: the drawn scene for the step and one pill per stage (the current one is the
 * long one). No words: the scene says what is happening and the pills say how far along. A screen
 * with its own animated scene passes [showScene] false and draws [StepProgress] itself.
 */
@Composable
fun StepIndicator(current: WizardStep, modifier: Modifier = Modifier, showScene: Boolean = true) {
    val temp = LocalTempMode.current
    Column(
        modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (showScene) StepScene(current, temp)
        StepProgress(current)
    }
}

/** One pill per stage, the current one long. Read aloud as "Step n of 7" for screen readers. */
@Composable
fun StepProgress(current: WizardStep, modifier: Modifier = Modifier) {
    val steps = WizardStep.entries
    Row(
        modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Step ${current.ordinal + 1} of ${steps.size}" },
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        steps.forEach { step ->
            val now = step == current
            val done = step.ordinal <= current.ordinal
            val width by animateDpAsState(if (now) 28.dp else 6.dp, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow), label = "step-w")
            val tint by animateColorAsState(if (done) C.ink else C.track, label = "step-c")
            Box(
                Modifier
                    .height(6.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(tint)
            )
        }
    }
}

fun stepLabel(step: WizardStep, temp: Boolean): String =
    if (temp && step == WizardStep.FLASH) "Boot once" else step.label

enum class Mark(val word: String) { YES("Yes"), NO("No"), UNKNOWN("Unknown") }

fun Mark.color(): Color = when (this) {
    Mark.YES -> C.ok
    Mark.NO -> C.bad
    Mark.UNKNOWN -> C.unknown
}

/** Status mark: check, cross or question, as a filled circle in the signal colour. Pops in with a
 *  small spring whenever the mark changes, so a result landing on screen feels like news, not a label. */
@Composable
fun StatusMark(mark: Mark, size: Dp = 40.dp) {
    val image = when (mark) {
        Mark.YES -> I.Check
        Mark.NO -> I.Close
        Mark.UNKNOWN -> I.Question
    }
    val pop = remember(mark) { Animatable(0.55f) }
    LaunchedEffect(mark) { pop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
    val tint = mark.color()
    Box(
        Modifier
            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .shadow(12.dp, CircleShape, ambientColor = tint, spotColor = tint)
            .size(size)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.92f), tint))),
        contentAlignment = Alignment.Center
    ) { Ico(image, C.onInk, size * 0.5f) }
}

/** One card per check. */
@Composable
fun CheckRow(mark: Mark, title: String, detail: String) {
    Panel {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusMark(mark)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = T.body)
                Text(detail, style = T.small)
            }
            Spacer(Modifier.width(10.dp))
            Tag(mark.word, mark.color())
        }
    }
}

// ───────────────────────────── buttons, switch, segmented, search ─────────────────────────────

/**
 * The one filled button on a screen: the main action. Drawn by hand like an iOS button, a rounded
 * rectangle in the tint colour that dims and shrinks a little under the finger, with a firm haptic click.
 * [icon] is accepted for source compatibility; an iOS button is words only.
 */
@Composable
fun PrimaryButton(text: String, icon: ImageVector, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .then(
                if (enabled) Modifier.shadow(18.dp, ButtonShape, ambientColor = C.ink, spotColor = C.ink)
                else Modifier
            )
            .softClick(enabled = enabled && !busy, role = Role.Button, feel = Feel.CLICK, pressedScale = 0.98f, onClick = onClick)
            .heightIn(min = 52.dp)
            .clip(ButtonShape)
            .background(
                if (enabled) Brush.verticalGradient(listOf(C.ink.copy(alpha = 0.96f), C.ink))
                else SolidColor(C.chip) as Brush
            )
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), color = C.onInk, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text,
                style = TextStyle(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) C.onInk else C.muted
                ),
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Secondary action: the tint colour as words on a soft tinted fill. */
@Composable
fun GhostButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .softClick(enabled = enabled, role = Role.Button, pressedScale = 0.98f, onClick = onClick)
            .heightIn(min = 50.dp)
            .clip(ButtonShape)
            .background(if (enabled) C.inkSoft else C.chip)
            .border(1.dp, if (enabled) C.ink.copy(alpha = 0.22f) else Color.Transparent, ButtonShape)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = TextStyle(
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) C.ink else C.muted
            ),
            textAlign = TextAlign.Center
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

/** Material 3 switch in iOS colours: green when on, soft grey when off. Vibrates on every change. */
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
            checkedTrackColor = C.switchOn,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = C.switchOff,
            uncheckedBorderColor = Color.Transparent
        )
    )
}

/** iOS segmented control: one grey track, the chosen segment raised on it. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(C.chip)
            .padding(2.dp)
    ) {
        options.forEachIndexed { index, label ->
            val on = index == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) C.segSelected else Color.Transparent)
                    .softClick(role = Role.Tab, pressedScale = 1f) { if (!on) onSelect(index) }
                    .semantics { this.selected = on },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (on) C.text else C.muted
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

/** iOS search bar: a rounded grey field with a clear button. Plain Compose, no Material text-field chrome. */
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
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(C.chip)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Ico(I.Search, C.muted, 20.dp)
                Spacer(Modifier.width(8.dp))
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
                    ) { Ico(I.Close, C.muted, 14.dp) }
                }
            }
        }
    )
}

// ───────────────────────────── bottom tabs ─────────────────────────────

enum class RootTab { HOME, SUPERUSER, MODULES, EXTRACT, TERMINAL, SETTINGS }

/*
 * The floating pill tab bar below is a port of the Material bottom bar of SukiSU Nova
 * (BottomBarMaterial.kt / FloatingNavItem, https://github.com/SukiSU-Nova/SukiSU-Nova, GPL-3.0):
 * same layout, sizes, selected-tab pill and open/close animation. Only the colours (this app's own
 * palette), the icons and the tab list are different. See NOTICE.md.
 */

/**
 * A floating capsule: the chosen tab is a filled pill that shows its label, the others show only their
 * icon. Choosing a tab makes the pill slide open and the old one fold shut.
 */
@Composable
fun BottomNav(current: RootTab, onSelect: (RootTab) -> Unit) {
    val haptics = LocalHaptics.current
    fun pick(tab: RootTab) {
        if (tab == current) return
        haptics.tick()
        onSelect(tab)
    }
    // Six tabs have to fit a 320 dp phone too: the narrower the bar, the less air around each icon.
    val barWidth = minOf(LocalConfiguration.current.screenWidthDp, 480 + 32) - 32
    val fit = when {
        barWidth >= 360 -> NavFit.ROOMY
        barWidth >= 300 -> NavFit.SNUG
        else -> NavFit.TIGHT
    }
    val tabs = listOf(
        NavTab(RootTab.HOME, I.Home, I.HomeOn, "Home"),
        NavTab(RootTab.SUPERUSER, I.Shield, I.ShieldOn, "Superuser"),
        NavTab(RootTab.MODULES, I.Puzzle, I.PuzzleOn, "Modules"),
        NavTab(RootTab.EXTRACT, I.Extract, I.ExtractOn, "Extract"),
        NavTab(RootTab.TERMINAL, I.Terminal, I.TerminalOn, "Terminal"),
        NavTab(RootTab.SETTINGS, I.Settings, I.SettingsOn, "Settings")
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.systemBars.union(WindowInsets.displayCutout).only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                )
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 480.dp),
            shape = CircleShape,
            color = C.pill,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 6.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (t in tabs) {
                    val selected = current == t.tab
                    FloatingNavItem(
                        icon = t.icon,
                        iconOn = t.iconOn,
                        label = t.label,
                        selected = selected,
                        fit = fit,
                        // The open pill may give up room (its label gets cut) rather than push a tab off the bar.
                        modifier = if (selected) Modifier.weight(1f, fill = false) else Modifier
                    ) { pick(t.tab) }
                }
            }
        }
    }
}

private class NavTab(val tab: RootTab, val icon: ImageVector, val iconOn: ImageVector, val label: String)

/** Sizes in dp and sp. ROOMY is the original look; the others squeeze it so six tabs still fit. */
private enum class NavFit(val idle: Int, val chosen: Int, val gap: Int, val label: Int) {
    ROOMY(10, 14, 8, 13),
    SNUG(8, 12, 6, 12),
    TIGHT(6, 10, 4, 11)
}

@Composable
private fun FloatingNavItem(
    icon: ImageVector,
    iconOn: ImageVector,
    label: String,
    selected: Boolean,
    fit: NavFit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) C.ink else C.pill,
        label = "nav_item_container"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) C.onInk else C.muted,
        label = "nav_item_content"
    )
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(CircleShape)
            .background(containerColor)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .animateContentSize()
            .padding(horizontal = (if (selected) fit.chosen else fit.idle).dp),
        horizontalArrangement = Arrangement.spacedBy(fit.gap.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Ico(if (selected) iconOn else icon, contentColor, 24.dp)
        AnimatedVisibility(
            visible = selected,
            modifier = Modifier.weight(1f, fill = false),
            enter = fadeIn() + expandHorizontally(),
            exit = fadeOut() + shrinkHorizontally()
        ) {
            Text(
                label,
                style = TextStyle(
                    fontSize = fit.label.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.1.sp,
                    color = contentColor
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
