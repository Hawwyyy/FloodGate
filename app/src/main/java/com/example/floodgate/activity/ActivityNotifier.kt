package com.example.floodgate.activity

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import com.example.floodgate.ui.theme.FloodGateLightPalette
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.floodgate.MainActivity
import com.example.floodgate.R

interface ActivityNotifier {
    fun post(events: List<ActivityEvent>)
    fun cancel(event: ActivityEvent)
    fun cancelAll()

    object None : ActivityNotifier {
        override fun post(events: List<ActivityEvent>) {}
        override fun cancel(event: ActivityEvent) {}
        override fun cancelAll() {}
    }
}

/** One channel per severity, so people can tune each in system settings too. */
object ActivityChannels {
    const val CRITICAL = "critical"
    const val WARNINGS = "warnings"
    const val UPDATES = "updates"

    fun of(s: ActivitySeverity) = when (s) {
        ActivitySeverity.CRITICAL -> CRITICAL
        ActivitySeverity.WARNING -> WARNINGS
        ActivitySeverity.INFO -> UPDATES
    }

    fun create(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(listOf(
            NotificationChannel(CRITICAL, "Critical alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Flood alerts and incidents. Sound and vibration."
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 600)
                setSound(Settings.System.DEFAULT_NOTIFICATION_URI, AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                enableLights(true)
                lightColor = FloodGateLightPalette.danger.toArgb()
            },
            NotificationChannel(WARNINGS, "Warnings", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Rising water, offline floodgates, sensor faults and rejected commands."
            },
            NotificationChannel(UPDATES, "Updates", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Gate movements, mode changes and other routine activity. Silent."
            }
        ))
    }
}

/** Whether a notification posted now would be shown at all (Android 13+ permission, or the app-wide switch). */
fun notificationsAllowed(context: Context): Boolean =
    (Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        NotificationManagerCompat.from(context).areNotificationsEnabled()

/**
 * Posts feed rows as system notifications. Rows with the same [ActivityEvents.notificationKey] share one
 * notification that updates in place with a count, and all of them sit in one group with a summary.
 * Only a critical row may sound again when it updates; anything else updates silently.
 */
class SystemNotifier(private val context: Context) : ActivityNotifier {
    private val nm = NotificationManagerCompat.from(context)

    override fun post(events: List<ActivityEvent>) {
        if (!notificationsAllowed(context)) return
        val shown = events.sortedBy { it.timestamp }
        if (shown.isEmpty()) return
        shown.forEach(::show)
        summary(shown.maxOf { it.severity })
    }

    @Suppress("MissingPermission") // checked by notificationsAllowed() in post()
    private fun show(e: ActivityEvent) {
        val key = ActivityEvents.notificationKey(e)
        val id = key.hashCode()
        val count = previousCount(id) + 1
        val gate = e.deviceId ?: "All floodgates"
        val n = NotificationCompat.Builder(context, ActivityChannels.of(e.severity))
            .setSmallIcon(icon(e))
            .setColor((if (e.severity == ActivitySeverity.CRITICAL) FloodGateLightPalette.danger else FloodGateLightPalette.primaryStrong).toArgb())
            .setContentTitle(e.title)
            .setContentText(e.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(e.message))
            .setSubText(if (count > 1) "$gate · $count updates" else gate)
            .setNumber(count)
            .addExtras(android.os.Bundle().apply { putInt(EXTRA_COUNT, count) })
            .setWhen(e.timestamp).setShowWhen(true)
            .setPriority(when (e.severity) {
                ActivitySeverity.CRITICAL -> NotificationCompat.PRIORITY_HIGH
                ActivitySeverity.WARNING -> NotificationCompat.PRIORITY_DEFAULT
                ActivitySeverity.INFO -> NotificationCompat.PRIORITY_LOW
            })
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setOnlyAlertOnce(e.severity != ActivitySeverity.CRITICAL)
            .setAutoCancel(true)
            .setGroup(GROUP)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setContentIntent(open(e, id))
            .build()
        nm.notify(TAG, id, n)
    }

    @Suppress("MissingPermission")
    private fun summary(top: ActivitySeverity) {
        val active = activeCount()
        val n = NotificationCompat.Builder(context, ActivityChannels.of(top))
            .setSmallIcon(R.drawable.lucide_bell)
            .setColor(FloodGateLightPalette.primaryStrong.toArgb())
            .setContentTitle("FloodGate activity")
            .setContentText(if (active == 1) "1 update" else "$active updates")
            .setGroup(GROUP).setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentIntent(open(null, SUMMARY_ID))
            .build()
        nm.notify(TAG, SUMMARY_ID, n)
    }

    override fun cancel(event: ActivityEvent) {
        nm.cancel(TAG, ActivityEvents.notificationKey(event).hashCode())
        if (activeCount() == 0) nm.cancel(TAG, SUMMARY_ID)
    }

    override fun cancelAll() {
        active().forEach { nm.cancel(TAG, it.id) }
    }

    private fun active() = runCatching {
        context.getSystemService(NotificationManager::class.java).activeNotifications.filter { it.tag == TAG }
    }.getOrDefault(emptyList())

    private fun activeCount() = active().count { it.id != SUMMARY_ID }

    private fun previousCount(id: Int) =
        active().firstOrNull { it.id == id }?.notification?.extras?.getInt(EXTRA_COUNT, 1) ?: 0

    @DrawableRes
    private fun icon(e: ActivityEvent) = when {
        e.severity == ActivitySeverity.CRITICAL -> R.drawable.lucide_waves
        e.severity == ActivitySeverity.WARNING -> R.drawable.lucide_triangle_alert
        else -> R.drawable.lucide_bell
    }

    private fun open(e: ActivityEvent?, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(context, requestCode, openIntent(context, e), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        /** What a tap opens: MainActivity, which hands it to [ActivityDeepLink]. No event → just the Activity tab. */
        fun openIntent(context: Context, e: ActivityEvent?): Intent {
            val intent = Intent(context, MainActivity::class.java)
                .setAction(ActivityDeepLink.ACTION_OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (e != null) intent.putExtra(ActivityDeepLink.EXTRA_EVENT, e.id).putExtra(ActivityDeepLink.EXTRA_DEVICE, e.deviceId)
            return intent
        }

        const val TAG = "floodgate.activity"
        const val GROUP = "floodgate.activity"
        const val SUMMARY_ID = 0
        private const val EXTRA_COUNT = "floodgate.count"
    }
}
