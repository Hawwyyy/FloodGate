package com.example.floodgate.ui.dashboard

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
import com.example.floodgate.fleet.model.FirebaseFleetRepository
import com.example.floodgate.fleet.model.FleetRepository
import com.example.floodgate.fleet.view.FleetDashboard
import com.example.floodgate.fleet.view.FleetTab

/** The signed-in app: the live floodgate console over the backend contract. */
@Composable
fun DashboardScreen(email: String, onSignOutClick: () -> Unit,
                    fleetRepository: FleetRepository? = null) {
    // Android's legacy font padding adds space absent from Figma line boxes.
    val typography = MaterialTheme.typography
    val noFontPadding = PlatformTextStyle(includeFontPadding = false)
    MaterialTheme(typography = typography.copy(
        headlineSmall = typography.headlineSmall.copy(platformStyle = noFontPadding),
        bodyLarge = typography.bodyLarge.copy(platformStyle = noFontPadding),
        bodyMedium = typography.bodyMedium.copy(platformStyle = noFontPadding),
        bodySmall = typography.bodySmall.copy(platformStyle = noFontPadding)
    )) { DashboardContent(onSignOutClick, fleetRepository) }
}

@Composable
private fun DashboardContent(onSignOutClick: () -> Unit, fleetRepository: FleetRepository?) {
    val repository = fleetRepository ?: remember { FirebaseFleetRepository() }
    var tabName by rememberSaveable { mutableStateOf(FleetTab.HOME.name) }
    val tab = FleetTab.valueOf(tabName)
    Column(Modifier.fillMaxSize().background(FloodGateDashboardBackground)
        .statusBarsPadding().navigationBarsPadding().testTag("dashboard")) {
        FleetDashboard(tab, { tabName = it.name }, repository, onSignOutClick, Modifier.weight(1f))
        DashboardNavigation(tab) { tabName = it.name }
    }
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
            DashboardIcon(icon)
            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, color = FloodGateNeutralDefault)
        }
        Spacer(Modifier.height(DashboardTokens.SectionGap))
        content()
    }
}

@Composable
internal fun WaterLevelCard(modifier: Modifier) {
    MetricCard(modifier, R.drawable.dashboard_water, R.string.dashboard_water_level) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.dashboard_water_reading), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, color = FloodGateHeading)
            Row(Modifier.clip(RoundedCornerShape(FloodGateRadius.Chip)).background(DashboardTokens.ErrorSurface)
                .padding(horizontal = DashboardTokens.SmallGap, vertical = DashboardTokens.CaptionGap),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DashboardTokens.SmallGap)) {
                DashboardIcon(R.drawable.dashboard_warning, Modifier.size(FloodGateSize.IconSmall))
                Text(stringResource(R.string.dashboard_critical), style = captionStyle(),
                    fontWeight = FontWeight.Medium, color = DashboardTokens.Error)
            }
        }
        Spacer(Modifier.height(DashboardTokens.SmallGap))
        Caption(R.string.dashboard_water_trend)
    }
}

@Composable
internal fun SystemStatusCard(modifier: Modifier) {
    MetricCard(modifier, R.drawable.dashboard_settings, R.string.dashboard_system_status) {
        Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DashboardTokens.SmallGap)) {
            Box(Modifier.size(FloodGateSize.IconSmall).background(DashboardTokens.SuccessSurface, CircleShape),
                contentAlignment = Alignment.Center) {
                DashboardIcon(R.drawable.dashboard_online, Modifier.requiredSize(FloodGateSize.IconLarge))
            }
            Text(stringResource(R.string.dashboard_online), style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, color = FloodGateHeading)
        }
        Spacer(Modifier.height(DashboardTokens.SmallGap))
        Caption(R.string.dashboard_last_updated)
    }
}

@Composable
private fun DashboardNavigation(selected: FleetTab, onSelect: (FleetTab) -> Unit) {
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
            NavigationItem(R.drawable.dashboard_home, R.string.dashboard_home, itemModifier, selected == FleetTab.HOME) { onSelect(FleetTab.HOME) }
            NavigationItem(R.drawable.dashboard_device, R.string.dashboard_devices, itemModifier, selected == FleetTab.DEVICES) { onSelect(FleetTab.DEVICES) }
            NavigationItem(R.drawable.dashboard_notification, R.string.dashboard_activity,
                itemModifier, selected == FleetTab.ALERTS) { onSelect(FleetTab.ALERTS) }
            NavigationItem(R.drawable.dashboard_settings, R.string.dashboard_settings, itemModifier, selected == FleetTab.SETTINGS) { onSelect(FleetTab.SETTINGS) }
        }
    }
}

@Composable
private fun NavigationItem(@DrawableRes icon: Int, @StringRes label: Int, modifier: Modifier,
                           isSelected: Boolean = false, onClick: () -> Unit) {
    // Selection: a tonal pill behind the icon plus primary colour and medium weight, never colour alone.
    val pill by androidx.compose.animation.animateColorAsState(if (isSelected) FloodGatePrimarySoft else FloodGateNeutral0,
        androidx.compose.animation.core.tween(com.example.floodgate.fleet.view.Motion.COLOR_MS), label = "navPill")
    Column(modifier.heightIn(min = DashboardTokens.TouchTarget)
        .semantics { selected = isSelected }.clickable(role = Role.Tab, onClick = onClick)
        .padding(vertical = FloodGateSpacing.S4),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.background(pill, RoundedCornerShape(FloodGateRadius.Sheet))
            .padding(horizontal = FloodGateSpacing.S16, vertical = FloodGateSpacing.S4)) {
            Image(painterResource(icon), null, Modifier.size(DashboardTokens.NavigationIcon),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (isSelected) FloodGatePrimaryStrong else FloodGateNeutral600))
        }
        Spacer(Modifier.height(FloodGateSpacing.S4))
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (isSelected) FloodGatePrimaryStrong else FloodGateNeutral600, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun DashboardIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier.size(DashboardTokens.Icon)) {
    Image(painterResource(icon), contentDescription = null, modifier = modifier)
}

@Composable
private fun captionStyle() = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal)

@Composable
private fun Caption(@StringRes text: Int, modifier: Modifier = Modifier) {
    Text(stringResource(text), modifier, style = captionStyle(), color = FloodGateNeutral600)
}

