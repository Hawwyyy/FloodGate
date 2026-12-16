package com.example.floodgate.ui.dashboard

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.floodgate.R
import com.example.floodgate.ui.auth.AuthButton
import com.example.floodgate.ui.theme.*
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor
import com.example.floodgate.fleet.model.FirebaseFleetRepository
import com.example.floodgate.fleet.model.FleetRepository
import com.example.floodgate.fleet.view.FleetDashboard
import com.example.floodgate.fleet.view.FleetTab
import com.example.floodgate.fleet.view.rememberActivityViewModel
import com.example.floodgate.activity.ActivityRepository
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.floodgate.ui.theme.FloodGateTheme

/** The signed-in app: the live floodgate console over the backend contract. */
@Composable
fun DashboardScreen(email: String, onSignOutClick: () -> Unit,
                    fleetRepository: FleetRepository? = null, activityRepository: ActivityRepository? = null,
                    askForNotifications: Boolean = true, darkTheme: Boolean = isSystemInDarkTheme()) {
    // The signed-in console follows the system's dark setting; the status and navigation bar icons follow it too.
    val view = LocalView.current
    DisposableEffect(darkTheme) {
        val window = (view.context as? android.app.Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = !darkTheme
        bars?.isAppearanceLightNavigationBars = !darkTheme
        onDispose { bars?.isAppearanceLightStatusBars = true; bars?.isAppearanceLightNavigationBars = true }
    }
    FloodGateTheme(darkTheme = darkTheme) {
        // Android's legacy font padding adds space absent from Figma line boxes.
        val typography = MaterialTheme.typography
        val noFontPadding = PlatformTextStyle(includeFontPadding = false)
        MaterialTheme(typography = typography.copy(
            headlineSmall = typography.headlineSmall.copy(platformStyle = noFontPadding),
            bodyLarge = typography.bodyLarge.copy(platformStyle = noFontPadding),
            bodyMedium = typography.bodyMedium.copy(platformStyle = noFontPadding),
            bodySmall = typography.bodySmall.copy(platformStyle = noFontPadding)
        )) { DashboardContent(onSignOutClick, fleetRepository, activityRepository, askForNotifications) }
    }
}

@Composable
private fun DashboardContent(onSignOutClick: () -> Unit, fleetRepository: FleetRepository?,
                             activityRepository: ActivityRepository?, askForNotifications: Boolean) {
    val repository = fleetRepository ?: remember { FirebaseFleetRepository() }
    val activity = rememberActivityViewModel(activityRepository)
    val unread by activity.unread.collectAsState()
    var tabName by rememberSaveable { mutableStateOf(FleetTab.HOME.name) }
    val tab = FleetTab.valueOf(tabName)
    ResizeForKeyboard()
    // While the keyboard is up, the console ends at the keyboard's top edge, so the field being typed in, its
    // validation message and its Save button can all be scrolled to. The tab bar steps aside to leave room.
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    Column(Modifier.fillMaxSize().background(FloodGateDashboardBackground)
        .statusBarsPadding().navigationBarsPadding().imePadding().testTag("dashboard")) {
        FleetDashboard(tab, { tabName = it.name }, repository, onSignOutClick, Modifier.weight(1f), activity, askForNotifications)
        if (!typing) DashboardNavigation(tab, unread) { tabName = it.name }
    }
}

/**
 * The app draws edge to edge, and with the default soft-input mode Android pans the whole window to show a
 * focused field: everything below the field (validation text, Save) is then hidden and can't be scrolled to.
 * Resize mode stops the pan and hands the keyboard inset to Compose, which [imePadding] applies.
 * Scoped to the dashboard and restored on exit, so the sign-in screens keep their current behaviour.
 */
@Composable
private fun ResizeForKeyboard() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val window = context.findActivity()?.window
        val previous = window?.attributes?.softInputMode
        @Suppress("DEPRECATION")
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { if (window != null && previous != null) window.setSoftInputMode(previous) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
internal fun BarrierCard(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(DashboardTokens.CardRadius))
        .background(DashboardTokens.Card)) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(380f / 206f).clipToBounds()) {
            // Figma crops the top of a larger image, not the center of the floodwater.
            val imageWidth = maxWidth * (441f / 380f)
            Image(painterResource(R.drawable.dashboard_barrier), stringResource(R.string.dashboard_photo_description),
                Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true)
                    .requiredSize(imageWidth, imageWidth * (1150f / 1367f)),
                contentScale = ContentScale.FillBounds)
        }
        Row(Modifier.fillMaxWidth().padding(DashboardTokens.PagePadding).heightIn(min = FloodGateSpacing.S48 + FloodGateSpacing.S24).height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically) {
            BarrierStatus(R.string.dashboard_barrier_status, R.string.dashboard_deployed,
                R.string.dashboard_shield_active, DashboardTokens.Information, Modifier.weight(1f))
            Spacer(Modifier.width(FloodGateSize.Hairline).fillMaxHeight().background(FloodGateDivider))
            BarrierStatus(R.string.dashboard_flood_status, R.string.dashboard_critical,
                R.string.dashboard_flood_risk, DashboardTokens.Error,
                Modifier.weight(1f).padding(start = if (LocalDensity.current.fontScale <= 1.15f) FloodGateSpacing.S48 else FloodGateSpacing.S16))
        }
    }
}

@Composable
private fun BarrierStatus(@StringRes title: Int, @StringRes status: Int, @StringRes caption: Int,
                          color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(stringResource(title), style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium, color = DashboardTokens.Body)
        Spacer(Modifier.height(DashboardTokens.SmallGap))
        Text(stringResource(status), style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold, color = color)
        Spacer(Modifier.height(DashboardTokens.CaptionGap))
        Caption(caption)
    }
}

@Composable
private fun MetricCard(modifier: Modifier, @DrawableRes icon: Int, @StringRes title: Int,
                       content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.heightIn(min = FloodGateSpacing.S48 * 2 + FloodGateSpacing.S20).background(DashboardTokens.Card, RoundedCornerShape(DashboardTokens.CardRadius)).border(FloodGateSize.Hairline, DashboardTokens.SecondaryBorder,
        RoundedCornerShape(DashboardTokens.CardRadius)).padding(
        horizontal = DashboardTokens.PagePadding, vertical = DashboardTokens.CardVerticalPadding),
        verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DashboardTokens.SmallGap)) {
            WithContentColor(FloodGateNeutralDefault) {
                AppIcon(icon, null, FloodGateSize.IconSmall)
                Text(stringResource(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(DashboardTokens.SectionGap))
        content()
    }
}

@Composable
internal fun WaterLevelCard(modifier: Modifier) {
    MetricCard(modifier, AppIcons.WaterLevel, R.string.dashboard_water_level) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.dashboard_water_reading), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, color = FloodGateHeading)
            Row(Modifier.clip(RoundedCornerShape(FloodGateRadius.Chip)).background(DashboardTokens.ErrorSurface)
                .padding(horizontal = DashboardTokens.SmallGap, vertical = DashboardTokens.CaptionGap),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DashboardTokens.SmallGap)) {
                WithContentColor(DashboardTokens.Error) {
                    AppIcon(AppIcons.Danger, null, FloodGateSize.IconSmall)
                    Text(stringResource(R.string.dashboard_critical), style = captionStyle(), fontWeight = FontWeight.Medium)
                }
            }
        }
        Spacer(Modifier.height(DashboardTokens.SmallGap))
        Caption(R.string.dashboard_water_trend)
    }
}

@Composable
internal fun SystemStatusCard(modifier: Modifier) {
    MetricCard(modifier, AppIcons.SystemStatus, R.string.dashboard_system_status) {
        Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DashboardTokens.SmallGap)) {
            WithContentColor(FloodGateChipGreenText) { AppIcon(AppIcons.Online, null, FloodGateSize.IconSmall) }
            Text(stringResource(R.string.dashboard_online), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, color = FloodGateHeading)
        }
        Spacer(Modifier.height(DashboardTokens.SmallGap))
        Caption(R.string.dashboard_last_updated)
    }
}

@Composable
private fun DashboardNavigation(selected: FleetTab, unread: Int, onSelect: (FleetTab) -> Unit) {
    val scrollTabs = LocalDensity.current.fontScale > 1.15f
    Column {
        Spacer(Modifier.fillMaxWidth().height(FloodGateSize.Hairline).background(DashboardTokens.SecondaryBorder))
        // Keep full labels at larger font sizes; tabs can be swiped instead of clipping text.
        Row(Modifier.fillMaxWidth()
            .then(if (scrollTabs) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .background(FloodGateNeutral0)
            .padding(horizontal = FloodGateSpacing.S12, vertical = FloodGateSpacing.S8),
            horizontalArrangement = if (scrollTabs) Arrangement.spacedBy(FloodGateSpacing.S24) else Arrangement.Start) {
            val itemModifier = if (scrollTabs) Modifier.widthIn(min = FloodGateSize.TouchTarget) else Modifier.weight(1f)
            NavigationItem(AppIcons.Home, R.string.dashboard_home, itemModifier, selected == FleetTab.HOME) { onSelect(FleetTab.HOME) }
            NavigationItem(AppIcons.Floodgates, R.string.dashboard_devices, itemModifier, selected == FleetTab.DEVICES) { onSelect(FleetTab.DEVICES) }
            NavigationItem(AppIcons.Alerts, R.string.dashboard_activity,
                itemModifier, selected == FleetTab.ALERTS, badge = unread) { onSelect(FleetTab.ALERTS) }
            NavigationItem(AppIcons.Settings, R.string.dashboard_settings, itemModifier, selected == FleetTab.SETTINGS) { onSelect(FleetTab.SETTINGS) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NavigationItem(@DrawableRes icon: Int, @StringRes label: Int, modifier: Modifier,
                           isSelected: Boolean = false, badge: Int = 0, onClick: () -> Unit) {
    val name = stringResource(label)
    // Selection: a tonal pill behind the icon plus primary colour and medium weight, never colour alone.
    val pill by androidx.compose.animation.animateColorAsState(if (isSelected) FloodGatePrimarySoft else FloodGateNeutral0,
        androidx.compose.animation.core.tween(com.example.floodgate.fleet.view.Motion.COLOR_MS), label = "navPill")
    Column(modifier.heightIn(min = DashboardTokens.TouchTarget)
        .semantics { selected = isSelected; if (badge > 0) contentDescription = "$name, $badge unread" }
        .clickable(role = Role.Tab, onClick = onClick)
        .padding(vertical = FloodGateSpacing.S4),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.background(pill, RoundedCornerShape(FloodGateRadius.Sheet))
            .padding(horizontal = FloodGateSpacing.S16, vertical = FloodGateSpacing.S4)) {
            // Unread count on the icon: primary blue, since red is reserved for floods.
            BadgedBox(badge = {
                if (badge > 0) Badge(containerColor = FloodGatePrimaryStrong, contentColor = FloodGateNeutral0,
                    modifier = Modifier.testTag("nav_badge")) { Text(if (badge > 99) "99+" else "$badge") }
            }) {
                WithContentColor(if (isSelected) FloodGatePrimaryStrong else FloodGateNeutral600) {
                    AppIcon(icon, null, DashboardTokens.NavigationIcon)
                }
            }
        }
        Spacer(Modifier.height(FloodGateSpacing.S4))
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (isSelected) FloodGatePrimaryStrong else FloodGateNeutral600, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun captionStyle() = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal)

@Composable
private fun Caption(@StringRes text: Int, modifier: Modifier = Modifier) {
    Text(stringResource(text), modifier, style = captionStyle(), color = FloodGateNeutral600)
}

