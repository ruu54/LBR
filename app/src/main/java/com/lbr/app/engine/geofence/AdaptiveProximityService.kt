package com.lbr.app.engine.geofence

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.domain.model.GeoPoint
import com.lbr.app.domain.model.ProximityBand
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import kotlin.math.roundToInt

/**
 * M0 Adaptive Proximity Probe (foregroundServiceType=location).
 * Dynamically adjusts location accuracy and polling interval based on distance & speed
 * to overcome Android's 2-3 minute passive geofence latency.
 */
class AdaptiveProximityService : Service() {

    private lateinit var fusedClient: FusedLocationProviderClient
    private var targetPoint: GeoPoint? = null
    private var currentIntervalMs: Long = 15_000L

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val current = GeoPoint(loc.latitude, loc.longitude)
            val target = targetPoint ?: current.also { targetPoint = it }
            val eval = AdaptiveProximityEngine.evaluate(
                current = current,
                target = target,
                baseOuterMeters = 500.0,
                innerMeters = 150.0,
                speedMps = loc.speed.toDouble().coerceAtLeast(0.0)
            )
            val status = "${eval.band} · ${eval.distanceMeters.roundToInt()} m (lead ${eval.effectiveOuterRadiusMeters.roundToInt()} m)"
            DeliveryLogStore.updateProximityStatus(status)
            DeliveryLogStore.record(
                label = "Proximity Probe",
                channel = DeliveryChannel.NOTIFICATION,
                outcome = DeliveryOutcome.DELIVERED,
                detail = "$status · speed=${"%.1f".format(loc.speed * 3.6)} km/h"
            )
            val nextInterval = eval.suggestedUpdateIntervalMs ?: 60_000L
            if (nextInterval != currentIntervalMs) {
                currentIntervalMs = nextInterval
                val priority = when (eval.band) {
                    ProximityBand.INNER_RING, ProximityBand.OUTER_RING, ProximityBand.HIGH_ACCURACY_NEAR ->
                        Priority.PRIORITY_HIGH_ACCURACY
                    else -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
                }
                requestUpdates(nextInterval, priority)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ReminderDeliveryEngine.ensureChannels(this)
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            fusedClient.removeLocationUpdates(locationCallback)
            DeliveryLogStore.updateProximityStatus("Idle (passive)")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.hasExtra(EXTRA_LAT) == true && intent.hasExtra(EXTRA_LNG)) {
            targetPoint = GeoPoint(
                intent.getDoubleExtra(EXTRA_LAT, 0.0),
                intent.getDoubleExtra(EXTRA_LNG, 0.0)
            )
        }
        startForegroundCompat(buildNotification("Adaptive proximity probe active"))
        requestUpdates(12_000L, Priority.PRIORITY_HIGH_ACCURACY)
        DeliveryLogStore.updateProximityStatus("Adaptive probe running (12s)")
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates(intervalMs: Long, priority: Int) {
        runCatching {
            fusedClient.removeLocationUpdates(locationCallback)
            val request = LocationRequest.Builder(priority, intervalMs)
                .setMinUpdateIntervalMillis((intervalMs / 2).coerceAtLeast(3_000L))
                .build()
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        }.onFailure { err ->
            DeliveryLogStore.updateProximityStatus("Probe failed: ${err.message}")
        }
    }

    override fun onDestroy() {
        runCatching { fusedClient.removeLocationUpdates(locationCallback) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FOREGROUND_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(FOREGROUND_ID, notification)
        }
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, ReminderDeliveryEngine.CHANNEL_SERVICES)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("LBR · M0 Proximity Probe")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val FOREGROUND_ID = 2002
        const val ACTION_STOP = "com.lbr.app.PROXIMITY_STOP"
        private const val EXTRA_LAT = "extra_lat"
        private const val EXTRA_LNG = "extra_lng"

        fun start(context: Context, target: GeoPoint? = null) {
            val intent = Intent(context, AdaptiveProximityService::class.java).apply {
                target?.let {
                    putExtra(EXTRA_LAT, it.latitude)
                    putExtra(EXTRA_LNG, it.longitude)
                }
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AdaptiveProximityService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
