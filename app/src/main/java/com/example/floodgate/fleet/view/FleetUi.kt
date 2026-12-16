package com.example.floodgate.fleet.view

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.example.floodgate.fleet.model.Severity
import com.example.floodgate.fleet.presenter.Tone
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor
import androidx.annotation.DrawableRes
import java.text.DateFormat
import java.util.Date

/** Content, fill and border for one tone. */
data class ToneColors(val content: Color, val surface: Color, val border: Color)

/**
 * Chip colours. Green and amber exist only here, in small chips. Red marks flood and incident states.
 * Everything else is neutral, so colour never competes with the primary blue.
 */
@Composable @ReadOnlyComposable
internal fun Tone.colors() = when (this) {
    Tone.OK -> ToneColors(FloodGateChipGreenText, FloodGateChipGreenFill, FloodGateChipGreenFill)
    Tone.WARN, Tone.MANUAL -> ToneColors(FloodGateChipAmberText, FloodGateChipAmberFill, FloodGateChipAmberFill)
    Tone.DANGER -> ToneColors(FloodGateDangerStrong, FloodGateDangerSoft, FloodGateDangerBorder)
    Tone.INFO, Tone.NEUTRAL -> ToneColors(FloodGateNeutral600, FloodGateNeutral100Ramp, FloodGateNeutral200)
}

/** Banner surfaces: red only for incidents; every other state is a neutral card with a status chip. */
@Composable @ReadOnlyComposable
internal fun Tone.bannerColors() = if (this == Tone.DANGER)
    ToneColors(FloodGateDangerStrong, FloodGateDangerSoft, FloodGateDangerBorder)
    else ToneColors(FloodGateNeutral900, FloodGateNeutral0, FloodGateNeutral200)

/** Every status colour is paired with its own shape, so state never depends on colour alone. */
@DrawableRes
internal fun Tone.icon(): Int = when (this) {
    Tone.OK -> AppIcons.Ok
    Tone.WARN -> AppIcons.Warning
    Tone.DANGER -> AppIcons.Danger
    Tone.MANUAL -> AppIcons.Manual
    Tone.INFO -> AppIcons.Info
    Tone.NEUTRAL -> AppIcons.Inactive
}

/** Glyph colour for a status icon shown beside text. */
@Composable @ReadOnlyComposable
internal fun Tone.glyphColor(): Color = when (this) {
    Tone.OK -> FloodGateChipGreenText; Tone.WARN, Tone.MANUAL -> FloodGateChipAmberText
    Tone.DANGER -> FloodGateDanger; else -> FloodGateNeutral500
}

internal fun Severity?.tone() = when (this) {
    null, Severity.NONE -> Tone.NEUTRAL
    Severity.LOW -> Tone.INFO
    Severity.MODERATE -> Tone.WARN
    Severity.HIGH, Severity.CRITICAL, Severity.UNGRADED -> Tone.DANGER
}

/** Strong ease-out for responses to the user; on-screen morphs use the in-out curve. */
internal val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
internal val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

internal object Motion {
    const val PRESS_MS = 100
    const val RELEASE_MS = 160
    const val COLOR_MS = 240
    const val ENTER_MS = 240
    const val EXIT_MS = 160
    /** One confirmation pulse: up and back, 240 ms in total. */
    const val PULSE_MS = 240
    const val PULSE_SCALE = 1.04f
    /** Icon swaps: the new glyph lands in 180 ms, the old one leaves in 120 ms. */
    const val SWAP_IN_MS = 180
    const val SWAP_OUT_MS = 120
    const val SWAP_BLUR_PX = 4f
    /** Card-to-screen expansion: larger surface, so the upper end of the range. Collapse is faster. */
    const val EXPAND_MS = 360
    const val COLLAPSE_MS = 280
    /** Mask reveals: charts draw along the time axis, alerts wipe down from their top edge. */
    const val REVEAL_MS = 400
    /** Focus staging behind a modal: blur radius and how long it takes to settle. */
    const val FOCUS_BLUR_PX = 12f
    const val FOCUS_MS = 200
}

/**
 * One pulse (1.0 → 1.04 → 1.0) each time [trigger] changes to a new non-null value. It never loops,
 * and the first value seen on composition does not pulse, so reopening a screen stays quiet.
 * Each leg animates from the live scale, so a second success mid-pulse retargets instead of jumping.
 * Reduced motion: no scale; the change of content is the confirmation.
 */
internal fun Modifier.confirmPulse(trigger: Any?, reduced: Boolean): Modifier = composed {
    val scale = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(trigger) }
    LaunchedEffect(trigger) {
        if (trigger == null || trigger == seen) return@LaunchedEffect
        seen = trigger
        if (reduced) return@LaunchedEffect
        scale.animateTo(Motion.PULSE_SCALE, tween(Motion.PULSE_MS / 2, easing = EaseOut))
        scale.animateTo(1f, tween(Motion.PULSE_MS / 2, easing = EaseOut))
    }
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/**
 * Swaps an icon by crossfading old and new with a slight scale and a 4 px blur that clears as the
 * new glyph lands. The blur hides the moment both glyphs overlap (blur needs Android 12; older
 * phones get the fade and scale only). Size snaps so nothing around the icon animates its layout.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun <T> IconSwap(target: T, reduced: Boolean, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(target, modifier, label = "iconSwap", contentAlignment = Alignment.Center,
        transitionSpec = {
            if (reduced) fadeIn(tween(Motion.SWAP_IN_MS)) togetherWith fadeOut(tween(Motion.SWAP_OUT_MS)) using SizeTransform(clip = false) { _, _ -> snap() }
            else (fadeIn(tween(Motion.SWAP_IN_MS, easing = EaseOut)) + scaleIn(tween(Motion.SWAP_IN_MS, easing = EaseOut), initialScale = 0.8f)) togetherWith
                (fadeOut(tween(Motion.SWAP_OUT_MS, easing = EaseOut)) + scaleOut(tween(Motion.SWAP_OUT_MS, easing = EaseOut), targetScale = 0.8f)) using
                SizeTransform(clip = false) { _, _ -> snap() }
        }) { value ->
        val blur by transition.animateFloat({ tween(if (targetState == EnterExitState.Visible) Motion.SWAP_IN_MS else Motion.SWAP_OUT_MS, easing = EaseOut) },
            label = "swapBlur") { if (it == EnterExitState.Visible || reduced) 0f else Motion.SWAP_BLUR_PX }
        Box(Modifier.graphicsLayer {
            renderEffect = if (blur > 0.1f && Build.VERSION.SDK_INT >= 31) BlurEffect(blur, blur, TileMode.Decal) else null
        }) { content(value) }
    }
}

/**
 * Reveals content with a clip that grows from one edge, in the direction the content reads.
 * [progress] runs 0 → 1; only the draw phase reads it, so nothing recomposes or re-lays out per frame.
 */
internal enum class RevealFrom { START, TOP }

internal fun Modifier.revealClip(progress: () -> Float, from: RevealFrom): Modifier = drawWithContent {
    val p = progress().coerceIn(0f, 1f)
    if (p >= 1f) drawContent()
    else when (from) {
        RevealFrom.START -> clipRect(right = size.width * p) { this@drawWithContent.drawContent() }
        RevealFrom.TOP -> clipRect(bottom = size.height * p) { this@drawWithContent.drawContent() }
    }
}

/** A one-shot reveal that plays when [key] first appears. Reduced motion shows the content at once. */
@Composable
internal fun rememberReveal(key: Any?, reduced: Boolean, durationMs: Int = Motion.REVEAL_MS): Animatable<Float, AnimationVector1D> {
    val progress = remember(key) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(durationMs, easing = EaseOut)) }
    return progress
}

/**
 * Pushes the screen back while a modal decision is open: a blur behind the platform's dim scrim, so the
 * dialog is the one thing in focus. The radius animates in and out from its live value, so opening and
 * cancelling quickly never jumps. Android 12+ only; older phones keep the scrim. Reduced motion: no blur.
 */
internal fun Modifier.stagedBehind(active: Boolean, reduced: Boolean): Modifier = composed {
    val radius by animateFloatAsState(if (active && !reduced) Motion.FOCUS_BLUR_PX else 0f,
        tween(Motion.FOCUS_MS, easing = EaseOut), label = "focusBlur")
    graphicsLayer {
        renderEffect = if (radius > 0.1f && Build.VERSION.SDK_INT >= 31) BlurEffect(radius, radius, TileMode.Clamp) else null
    }
}

/** Android's "Remove animations" sets the animator scale to 0. Movement is dropped; colour and fades stay. */
@Composable
internal fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** Scale to 0.97 on press so cards and buttons confirm the touch. Off when motion is reduced. */
internal fun Modifier.pressScale(source: MutableInteractionSource, reduced: Boolean): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !reduced) 0.97f else 1f,
        tween(if (pressed) Motion.PRESS_MS else Motion.RELEASE_MS, easing = EaseOut), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
}

internal object Haptics {
    fun command(view: View) {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
            else HapticFeedbackConstants.VIRTUAL_KEY)
    }
    fun incident(view: View) { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
}

/** Status chip: icon + label, 8dp radius. */
@Composable
internal fun ToneChip(text: String, tone: Tone, modifier: Modifier = Modifier, @DrawableRes icon: Int? = tone.icon(),
                      onTint: Boolean = false) {
    val c = tone.colors()
    WithContentColor(c.content) {
        Row(modifier.background(if (onTint) FloodGateNeutral0 else c.surface, RoundedCornerShape(FloodGateRadius.Chip))
            .padding(horizontal = FloodGateSpacing.S8, vertical = FloodGateSpacing.S4),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FloodGateSpacing.S4)) {
            if (icon != null) AppIcon(icon, null, FloodGateSize.IconSmall)
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** Small status glyph used beside a text label (device stats, switcher rows). */
@Composable
internal fun StatusIcon(tone: Tone, size: Dp = FloodGateSize.IconSmall, @DrawableRes icon: Int = tone.icon()) {
    WithContentColor(tone.glyphColor()) { AppIcon(icon, null, size) }
}

@Composable
internal fun FleetCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = FloodGateNeutral0, shape = RoundedCornerShape(FloodGateRadius.Card),
        border = androidx.compose.foundation.BorderStroke(FloodGateSize.Hairline, FloodGateNeutral200), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(FloodGateSpacing.S16), verticalArrangement = Arrangement.spacedBy(FloodGateSpacing.S12), content = content)
    }
}

/** Narrow phones or enlarged text: rows stack instead of squeezing words apart. */
@Composable
internal fun isCompact(): Boolean =
    LocalDensity.current.fontScale > 1.15f || LocalConfiguration.current.screenWidthDp < 360

@Composable
internal fun CardTitleRow(title: String, trailing: @Composable () -> Unit = {}) {
    if (isCompact()) Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900)
        trailing()
    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900)
        trailing()
    }
}

/** A value with its qualifier beside it, or below it when space is tight. */
@Composable
internal fun ValueWithNote(value: String, note: String, valueTag: String? = null,
                           style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleLarge) {
    val v: @Composable () -> Unit = {
        Text(value, style = style, color = FloodGateNeutral900,
            modifier = if (valueTag != null) Modifier.testTag(valueTag) else Modifier)
    }
    val n: @Composable () -> Unit = {
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
    }
    if (isCompact()) Column(verticalArrangement = Arrangement.spacedBy(FloodGateSpacing.S4)) { v(); n() }
    else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FloodGateSpacing.S8)) { v(); n() }
}

/** Pulsing placeholder for loading. Static when motion is reduced. */
@Composable
internal fun Skeleton(modifier: Modifier) {
    val reduced = rememberReducedMotion()
    val alpha = if (reduced) 1f else {
        val t = rememberInfiniteTransition(label = "skeleton")
        t.animateFloat(0.55f, 1f, infiniteRepeatable(tween(900, easing = EaseInOut), RepeatMode.Reverse), label = "pulse").value
    }
    Box(modifier.alpha(alpha).background(FloodGateNeutral100Ramp, RoundedCornerShape(FloodGateRadius.Chip)))
}

/** A card-shaped skeleton matching FleetCard's layout. */
@Composable
internal fun SkeletonCard(lines: Int = 3, modifier: Modifier = Modifier) {
    FleetCard(modifier.clearAndSetSemantics { contentDescription = "Loading" }) {
        Skeleton(Modifier.fillMaxWidth(0.4f).height(FloodGateSpacing.S20))
        repeat(lines) { i -> Skeleton(Modifier.fillMaxWidth(if (i == lines - 1) 0.6f else 1f).height(FloodGateSpacing.S16)) }
    }
}

/** Empty and error states: what happened, and the one thing to do next. */
@Composable
internal fun StateMessage(@DrawableRes icon: Int, title: String, body: String, actionLabel: String? = null,
                          onAction: (() -> Unit)? = null, danger: Boolean = false, modifier: Modifier = Modifier) {
    FleetCard(modifier.semantics(mergeDescendants = true) {}) {
        Column(Modifier.fillMaxWidth().padding(vertical = FloodGateSpacing.S16),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FloodGateSpacing.S8)) {
            WithContentColor(if (danger) FloodGateDanger else FloodGateNeutral500) { AppIcon(icon, null, FloodGateSize.IconLarge) }
            Text(title, style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900, textAlign = TextAlign.Center)
            Text(body, style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                val source = remember { MutableInteractionSource() }
                OutlinedButton(onClick = onAction, interactionSource = source, shape = RoundedCornerShape(FloodGateRadius.Card),
                    border = androidx.compose.foundation.BorderStroke(FloodGateSize.Hairline, FloodGateNeutral450),
                    modifier = Modifier.padding(top = FloodGateSpacing.S8).heightIn(min = FloodGateSize.TouchTarget)
                        .pressScale(source, rememberReducedMotion()).testTag("state_action")) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = FloodGatePrimaryStrong)
                }
            }
        }
    }
}

internal fun ago(at: Long?, now: Long): String {
    if (at == null) return "Unknown"
    val s = ((now - at) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "${s}s ago"
        s < 3600 -> "${s / 60} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at))
    }
}

internal fun clock(at: Long?): String = at?.let { DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it)) } ?: "Unknown"
