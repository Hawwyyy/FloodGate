package com.example.floodgate.fleet.view

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.floodgate.activity.ActivityPrefs
import com.example.floodgate.activity.ActivitySeverity
import com.example.floodgate.activity.notificationsAllowed
import com.example.floodgate.fleet.presenter.Tone
import com.example.floodgate.ui.components.AppIcon
import com.example.floodgate.ui.components.AppIcons
import com.example.floodgate.ui.components.WithContentColor
import com.example.floodgate.ui.theme.*

private val Gap = FloodGateSpacing

/** Whether this phone will show FloodGate's notifications, and the one thing to do if not. */
internal class NotificationAccess(val status: Status, val request: () -> Unit) {
    enum class Status {
        ALLOWED,
        /** Android 13+: the permission can still be requested with the system dialog. */
        ASK,
        /** Denied for good, or switched off in system settings: only the settings page can change it. */
        BLOCKED
    }
}

@Composable
internal fun rememberNotificationAccess(prefs: ActivityPrefs): NotificationAccess {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    // Re-checked on resume: the user may have changed it in system settings meanwhile.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val status = remember(refresh) {
        val granted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val activity = context.findActivity()
        when {
            notificationsAllowed(context) -> NotificationAccess.Status.ALLOWED
            !granted && (!prefs.permissionRequested.value ||
                activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true) -> NotificationAccess.Status.ASK
            else -> NotificationAccess.Status.BLOCKED
        }
    }
    return NotificationAccess(status) {
        if (status == NotificationAccess.Status.ASK && Build.VERSION.SDK_INT >= 33) {
            prefs.markPermissionRequested()
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else openNotificationSettings(context)
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * The reason comes before the system dialog: shown at the top of Activity, where alerts live, until the user
 * allows notifications or picks "Not now". Settings keeps the same control for later.
 */
@Composable
internal fun NotificationPrompt(access: NotificationAccess, onNotNow: () -> Unit) {
    val blocked = access.status == NotificationAccess.Status.BLOCKED
    FleetCard(Modifier.testTag("notif_prompt")) {
        Row(horizontalArrangement = Arrangement.spacedBy(Gap.S12)) {
            WithContentColor(if (blocked) FloodGateNeutral500 else FloodGatePrimaryStrong) {
                AppIcon(if (blocked) AppIcons.NotificationsOff else AppIcons.Alerts, null, FloodGateSize.IconLarge)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Gap.S4)) {
                Text(if (blocked) "Notifications are off" else "Get flood alerts on this phone",
                    style = MaterialTheme.typography.titleMedium, color = FloodGateNeutral900)
                Text(if (blocked) "Android is blocking FloodGate's notifications. Turn them on in system settings to hear about floods while the app is closed."
                    else "FloodGate can tell you when water rises, a gate moves or a floodgate goes offline, even while the app is closed.",
                    style = MaterialTheme.typography.bodySmall, color = FloodGateNeutral600)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap.S8, Alignment.End)) {
            TextButton(onClick = onNotNow, modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("notif_not_now")) {
                Text("Not now", style = MaterialTheme.typography.labelLarge, color = FloodGateNeutral600)
            }
            Button(onClick = access.request, shape = RoundedCornerShape(FloodGateRadius.Card),
                colors = ButtonDefaults.buttonColors(containerColor = FloodGatePrimaryStrong),
                modifier = Modifier.heightIn(min = FloodGateSize.TouchTarget).testTag("notif_allow")) {
                Text(if (blocked) "Open settings" else "Turn on", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
