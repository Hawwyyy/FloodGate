package com.example.floodgate.fleet.view

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
import java.text.DateFormat
import java.util.Date

/** Content, fill and border for one tone. */
data class ToneColors(val content: Color, val surface: Color, val border: Color)

/**
 * Chip colours. Green and amber exist only here, in small chips. Red marks flood and incident states.
 * Everything else is neutral, so colour never competes with the primary blue.
 */
internal fun Tone.colors() = when (this) {
    Tone.OK -> ToneColors(FloodGateChipGreenText, FloodGateChipGreenFill, FloodGateChipGreenFill)
    Tone.WARN, Tone.MANUAL -> ToneColors(FloodGateChipAmberText, FloodGateChipAmberFill, FloodGateChipAmberFill)
    Tone.DANGER -> ToneColors(FloodGateDangerStrong, FloodGateDangerSoft, FloodGateDangerBorder)
    Tone.INFO, Tone.NEUTRAL -> ToneColors(FloodGateNeutral600, FloodGateNeutral100Ramp, FloodGateNeutral200)
}

/** Banner surfaces: red only for incidents; every other state is a neutral card with a status chip. */
internal fun Tone.bannerColors() = if (this == Tone.DANGER)
    ToneColors(FloodGateDangerStrong, FloodGateDangerSoft, FloodGateDangerBorder)
    else ToneColors(FloodGateNeutral900, FloodGateNeutral0, FloodGateNeutral200)

/** Every status colour is paired with a shape, so state never depends on colour alone. */
internal fun Tone.icon(): ImageVector = when (this) {
    Tone.OK -> Icons.Filled.CheckCircle
    Tone.WARN, Tone.DANGER -> Icons.Filled.Warning
    Tone.MANUAL -> Icons.Filled.Person
    Tone.INFO, Tone.NEUTRAL -> Icons.Filled.Info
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
internal fun ToneChip(text: String, tone: Tone, modifier: Modifier = Modifier, icon: ImageVector? = tone.icon(),
                      onTint: Boolean = false) {
    val c = tone.colors()
    Row(modifier.background(if (onTint) FloodGateNeutral0 else c.surface, RoundedCornerShape(FloodGateRadius.Chip))
        .padding(horizontal = FloodGateSpacing.S8, vertical = FloodGateSpacing.S4),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FloodGateSpacing.S4)) {
        if (icon != null) Icon(icon, null, Modifier.size(FloodGateSize.IconSmall), tint = c.content)
        Text(text, color = c.content, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Small status glyph used beside a text label (device stats, switcher rows). */
@Composable
internal fun StatusIcon(tone: Tone, size: Dp = FloodGateSize.IconSmall) {
    Icon(tone.icon(), null, Modifier.size(size), tint = when (tone) {
        Tone.OK -> FloodGateChipGreenText; Tone.WARN, Tone.MANUAL -> FloodGateChipAmberText
        Tone.DANGER -> FloodGateDanger; else -> FloodGateNeutral500
    })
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
internal fun StateMessage(icon: ImageVector, title: String, body: String, actionLabel: String? = null,
                          onAction: (() -> Unit)? = null, danger: Boolean = false, modifier: Modifier = Modifier) {
    FleetCard(modifier.semantics(mergeDescendants = true) {}) {
        Column(Modifier.fillMaxWidth().padding(vertical = FloodGateSpacing.S16),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FloodGateSpacing.S8)) {
            Icon(icon, null, Modifier.size(FloodGateSize.IconLarge), tint = if (danger) FloodGateDanger else FloodGateNeutral500)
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
