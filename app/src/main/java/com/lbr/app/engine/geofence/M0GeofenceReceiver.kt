package com.lbr.app.engine.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine

/**
 * Passive GeofencingClient fallback receiver used in M0 to measure real-world
 * Android geofence delivery latency alongside AdaptiveProximityService.
 */
class M0GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            DeliveryLogStore.record(
                label = "Passive Geofence",
                channel = DeliveryChannel.NOTIFICATION,
                outcome = DeliveryOutcome.FAILED,
                detail = "Geofence error code ${event.errorCode}"
            )
            return
        }
        val transition = when (event.geofenceTransition) {
            Geofence.GEOFENCE_TRANSITION_ENTER -> "ENTER"
            Geofence.GEOFENCE_TRANSITION_EXIT -> "EXIT"
            Geofence.GEOFENCE_TRANSITION_DWELL -> "DWELL"
            else -> "UNKNOWN"
        }
        val ids = event.triggeringGeofences?.joinToString { it.requestId }.orEmpty()
        DeliveryLogStore.record(
            label = "Geofence $transition",
            channel = DeliveryChannel.NOTIFICATION,
            outcome = DeliveryOutcome.DELIVERED,
            detail = "Passive transition received for [$ids]"
        )
        ReminderDeliveryEngine.postActionableReminder(
            context = context,
            notificationId = 1002,
            companionName = "Nadia",
            placeName = ids.ifBlank { "Test Pin" },
            message = "Passive geofence $transition triggered!"
        )
    }
}
