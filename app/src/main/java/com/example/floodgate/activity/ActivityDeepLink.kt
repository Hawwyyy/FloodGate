package com.example.floodgate.activity

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A notification tap waiting for the console. MainActivity hands the intent over; the dashboard switches to
 * Activity, scrolls to the row, marks it read and consumes the target. Survives the sign-in screens, since the
 * console reads it only once it is shown.
 */
object ActivityDeepLink {
    const val ACTION_OPEN = "com.example.floodgate.action.OPEN_ACTIVITY"
    const val EXTRA_EVENT = "eventId"
    const val EXTRA_DEVICE = "deviceId"

    data class Target(val eventId: String?, val deviceId: String?)

    private val _pending = MutableStateFlow<Target?>(null)
    val pending: StateFlow<Target?> = _pending.asStateFlow()

    /** Returns true when the intent came from a FloodGate notification. */
    fun handle(intent: Intent?): Boolean {
        if (intent?.action != ACTION_OPEN) return false
        _pending.value = Target(intent.getStringExtra(EXTRA_EVENT), intent.getStringExtra(EXTRA_DEVICE))
        return true
    }

    fun open(target: Target) { _pending.value = target }

    fun consume() { _pending.value = null }
}
