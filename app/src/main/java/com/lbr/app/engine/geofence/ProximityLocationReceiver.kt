package com.lbr.app.engine.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.LocationResult

/**
 * Receives PendingIntent-based fused location updates so delivery survives
 * screen-off Doze and OEM background process throttling more reliably than
 * an in-process LocationCallback.
 */
class ProximityLocationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = LocationResult.extractResult(intent) ?: return
        val locations = result.locations
        val loc = result.lastLocation ?: locations.lastOrNull() ?: return
        val batchSize = locations.size.coerceAtLeast(1)
        AdaptiveProximityService.onPendingIntentLocation(context, loc, batchSize)
    }
}
