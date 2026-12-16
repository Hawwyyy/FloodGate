package com.example.floodgate.activity

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Debug builds only. Feeds a sample event of one severity through the same path as a push message, so the feed
 * row and notification can be checked with the app closed, without touching Firebase or a real floodgate:
 *
 *   adb shell am broadcast -n com.example.floodgate/.activity.SampleEventReceiver --es severity CRITICAL
 *
 * severity: CRITICAL, WARNING or INFO (default INFO); optional --es deviceId floodgate_01.
 * Protected by the DUMP permission, which adb's shell has and apps don't.
 */
class SampleEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val device = intent.getStringExtra("deviceId") ?: "floodgate_01"
        val payload = samplePayload(intent.getStringExtra("severity") ?: "INFO", device, now)
        val pending = goAsync()
        Thread {
            val added = PushHandler.handle(context.applicationContext, payload, requireSession = false)
            Log.i("FloodGateSample", "sample ${payload["kind"]} ${payload["key"] ?: payload["incidentId"]} added=$added")
            pending.finish()
        }.start()
    }

    companion object {
        fun samplePayload(severity: String, device: String, now: Long): Map<String, String> = when (severity.uppercase()) {
            "CRITICAL" -> mapOf("kind" to "alert", "incidentId" to "sample_$now", "deviceId" to device, "severity" to "HIGH",
                "state" to "ACTIVE", "message" to "Sample: water confirmed at $device.", "timestamp" to "$now")
            "WARNING" -> mapOf("kind" to "event", "key" to "sample_$now", "type" to "SENSOR_VISION_DISAGREE", "deviceId" to device,
                "message" to "Sample: the water sensor and the camera disagree.", "timestamp" to "$now")
            else -> mapOf("kind" to "event", "key" to "sample_$now", "type" to "MANUAL_CLOSE", "deviceId" to device,
                "message" to "Sample: the gate was closed manually.", "timestamp" to "$now")
        }
    }
}
