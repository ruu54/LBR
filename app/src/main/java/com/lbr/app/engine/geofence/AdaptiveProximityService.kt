package com.lbr.app.engine.geofence

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.domain.model.GeoPoint
import com.lbr.app.domain.model.ProximityBand
import com.lbr.app.engine.audio.BluetoothAudioMonitor
import com.lbr.app.engine.audio.ReminderPlaybackService
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * M0 Adaptive Proximity Probe (foregroundServiceType=location).
 * Uses PendingIntent-based FusedLocationProviderClient delivery with maxUpdateDelay=0
 * so updates survive screen-off Doze without batching behind an in-process callback.
 */
class AdaptiveProximityService : Service() {

    private lateinit var fusedClient: FusedLocationProviderClient

    override fun onCreate() {
        super.onCreate()
        ReminderDeliveryEngine.ensureChannels(this)
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopProbe(this, fusedClient)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val initialTarget = if (intent?.hasExtra(EXTRA_LAT) == true && intent.hasExtra(EXTRA_LNG)) {
            GeoPoint(
                intent.getDoubleExtra(EXTRA_LAT, 0.0),
                intent.getDoubleExtra(EXTRA_LNG, 0.0)
            )
        } else {
            null
        }

        synchronized(stateLock) {
            val prefs = prefs(this)
            prefs.edit().apply {
                putBoolean(KEY_ACTIVE, true)
                putLong(KEY_INTERVAL_MS, DEFAULT_INITIAL_INTERVAL_MS)
                remove(KEY_LAST_BAND)
                putLong(KEY_LAST_LOGGED_AT_MS, 0L)
                if (initialTarget != null) {
                    putLong(KEY_TARGET_LAT_BITS, java.lang.Double.doubleToRawLongBits(initialTarget.latitude))
                    putLong(KEY_TARGET_LNG_BITS, java.lang.Double.doubleToRawLongBits(initialTarget.longitude))
                } else {
                    remove(KEY_TARGET_LAT_BITS)
                    remove(KEY_TARGET_LNG_BITS)
                }
            }.apply()
        }

        startForegroundCompat(buildNotification("Adaptive proximity probe active (PendingIntent)"))
        requestPendingIntentUpdates(
            context = this,
            client = fusedClient,
            intervalMs = DEFAULT_INITIAL_INTERVAL_MS,
            priority = Priority.PRIORITY_HIGH_ACCURACY
        )
        DeliveryLogStore.updateProximityStatus("Adaptive probe running (12s · PendingIntent)")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Keep active flag cleared only on explicit ACTION_STOP so unexpected recreation doesn't lose state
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
        private const val PI_REQUEST_CODE = 3002
        private const val DEFAULT_INITIAL_INTERVAL_MS = 12_000L

        private const val PREFS_NAME = "lbr_m0_probe"
        private const val KEY_ACTIVE = "active"
        private const val KEY_TARGET_LAT_BITS = "target_lat_bits"
        private const val KEY_TARGET_LNG_BITS = "target_lng_bits"
        private const val KEY_INTERVAL_MS = "current_interval_ms"
        private const val KEY_LAST_BAND = "last_band"
        private const val KEY_LAST_LOGGED_AT_MS = "last_logged_at_ms"

        const val ACTION_STOP = "com.lbr.app.PROXIMITY_STOP"
        private const val EXTRA_LAT = "extra_lat"
        private const val EXTRA_LNG = "extra_lng"

        private val stateLock = Any()

        private fun prefs(context: Context) =
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun isRunning(context: Context): Boolean = synchronized(stateLock) {
            prefs(context).getBoolean(KEY_ACTIVE, false)
        }

        private fun locationPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context.applicationContext, ProximityLocationReceiver::class.java)
            return PendingIntent.getBroadcast(
                context.applicationContext,
                PI_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
        }

        private fun stopProbe(context: Context, client: FusedLocationProviderClient) {
            runCatching { client.removeLocationUpdates(locationPendingIntent(context)) }
            synchronized(stateLock) {
                prefs(context).edit()
                    .putBoolean(KEY_ACTIVE, false)
                    .remove(KEY_LAST_BAND)
                    .putLong(KEY_LAST_LOGGED_AT_MS, 0L)
                    .apply()
            }
            DeliveryLogStore.updateProximityStatus("Idle (passive)")
        }

        @SuppressLint("MissingPermission")
        private fun requestPendingIntentUpdates(
            context: Context,
            client: FusedLocationProviderClient,
            intervalMs: Long,
            priority: Int
        ) {
            runCatching {
                val request = LocationRequest.Builder(priority, intervalMs)
                    .setMinUpdateIntervalMillis((intervalMs / 2).coerceAtLeast(3_000L))
                    .setMaxUpdateDelayMillis(0L)
                    .setWaitForAccurateLocation(false)
                    .setGranularity(Granularity.GRANULARITY_FINE)
                    .build()
                client.requestLocationUpdates(request, locationPendingIntent(context))
            }.onFailure { err ->
                DeliveryLogStore.updateProximityStatus("Probe failed: ${err.message}")
            }
        }

        fun onPendingIntentLocation(context: Context, loc: Location, batchSize: Int) {
            val appCtx = context.applicationContext
            val nowMs = System.currentTimeMillis()
            val fixAgeMs = (nowMs - loc.time).coerceAtLeast(0L)
            val current = GeoPoint(loc.latitude, loc.longitude)

            val target: GeoPoint
            val previousBand: ProximityBand?
            val lastLoggedAtMs: Long
            val storedIntervalMs: Long

            synchronized(stateLock) {
                val p = prefs(appCtx)
                if (!p.getBoolean(KEY_ACTIVE, false)) return

                target = if (p.contains(KEY_TARGET_LAT_BITS) && p.contains(KEY_TARGET_LNG_BITS)) {
                    GeoPoint(
                        java.lang.Double.longBitsToDouble(p.getLong(KEY_TARGET_LAT_BITS, 0L)),
                        java.lang.Double.longBitsToDouble(p.getLong(KEY_TARGET_LNG_BITS, 0L))
                    )
                } else {
                    p.edit()
                        .putLong(KEY_TARGET_LAT_BITS, java.lang.Double.doubleToRawLongBits(current.latitude))
                        .putLong(KEY_TARGET_LNG_BITS, java.lang.Double.doubleToRawLongBits(current.longitude))
                        .apply()
                    current
                }

                previousBand = p.getString(KEY_LAST_BAND, null)?.let { saved ->
                    runCatching { ProximityBand.valueOf(saved) }.getOrNull()
                }
                lastLoggedAtMs = p.getLong(KEY_LAST_LOGGED_AT_MS, 0L)
                storedIntervalMs = p.getLong(KEY_INTERVAL_MS, DEFAULT_INITIAL_INTERVAL_MS)
            }

            val speedMps = loc.speed.toDouble().coerceAtLeast(0.0)
            val speedKmh = speedMps * 3.6
            val eval = AdaptiveProximityEngine.evaluate(
                current = current,
                target = target,
                baseOuterMeters = 500.0,
                innerMeters = 150.0,
                speedMps = speedMps
            )
            val decision = AdaptiveProximityEngine.evaluateLogDecision(
                previousBand = previousBand,
                currentBand = eval.band,
                fixAgeMs = fixAgeMs,
                batchSize = batchSize,
                lastLoggedAtMs = lastLoggedAtMs,
                nowMs = nowMs
            )

            val status = "${eval.band} · ${eval.distanceMeters.roundToInt()} m (lead ${eval.effectiveOuterRadiusMeters.roundToInt()} m) · ${"%.1f".format(speedKmh)} km/h · age=${decision.fixAgeSec}s"
            DeliveryLogStore.updateProximityStatus(status)

            synchronized(stateLock) {
                prefs(appCtx).edit().apply {
                    putString(KEY_LAST_BAND, eval.band.name)
                    if (decision.shouldRecordEvent) {
                        putLong(KEY_LAST_LOGGED_AT_MS, nowMs)
                    }
                }.apply()
            }

            if (decision.shouldRecordEvent) {
                val fixTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(loc.time))
                val outcome = if (decision.isBatchSpike) {
                    DeliveryOutcome.TIMEOUT_FALLBACK
                } else {
                    DeliveryOutcome.DELIVERED
                }
                DeliveryLogStore.record(
                    label = "Proximity Probe",
                    channel = DeliveryChannel.NOTIFICATION,
                    outcome = outcome,
                    detail = "${decision.reason} · ${eval.band} · ${eval.distanceMeters.roundToInt()} m (lead ${eval.effectiveOuterRadiusMeters.roundToInt()} m) · speed=${"%.1f".format(speedKmh)} km/h · fixAge=${decision.fixAgeSec}s · batch=$batchSize · fixTime=$fixTime"
                )
            }

            // Edge-triggered ring-crossing test alert
            if (previousBand != null && previousBand != eval.band &&
                (eval.band == ProximityBand.OUTER_RING || eval.band == ProximityBand.INNER_RING)
            ) {
                ReminderDeliveryEngine.postActionableReminder(
                    context = appCtx,
                    notificationId = 1003,
                    companionName = "Nadia",
                    placeName = "Test Pin (${eval.distanceMeters.roundToInt()} m)",
                    message = "Entered ${eval.band} at ${"%.0f".format(speedKmh)} km/h (fixAge=${decision.fixAgeSec}s)"
                )
                if (BluetoothAudioMonitor(appCtx).currentHeadsetStatus().connected) {
                    ReminderPlaybackService.enqueueSpeech(
                        context = appCtx,
                        label = "Ring Crossing Voice",
                        text = "Entered ${eval.band.name.lowercase(Locale.US).replace('_', ' ')}, ${eval.distanceMeters.roundToInt()} meters, delay ${decision.fixAgeSec} seconds.",
                        languageTag = "en-US",
                        allowSpeaker = false
                    )
                }
            }

            val nextInterval = eval.suggestedUpdateIntervalMs ?: 60_000L
            if (nextInterval != storedIntervalMs) {
                synchronized(stateLock) {
                    prefs(appCtx).edit().putLong(KEY_INTERVAL_MS, nextInterval).apply()
                }
                val priority = when (eval.band) {
                    ProximityBand.INNER_RING, ProximityBand.OUTER_RING, ProximityBand.HIGH_ACCURACY_NEAR ->
                        Priority.PRIORITY_HIGH_ACCURACY
                    else -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
                }
                requestPendingIntentUpdates(
                    context = appCtx,
                    client = LocationServices.getFusedLocationProviderClient(appCtx),
                    intervalMs = nextInterval,
                    priority = priority
                )
            }
        }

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
