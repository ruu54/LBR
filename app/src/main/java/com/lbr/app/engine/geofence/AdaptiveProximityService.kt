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
import com.lbr.app.data.local.db.PlaceDao
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.repository.LbrRepository
import com.lbr.app.domain.model.CompanionIdentity
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.domain.model.GeoPoint
import com.lbr.app.domain.model.ProximityBand
import com.lbr.app.engine.audio.BluetoothAudioMonitor
import com.lbr.app.engine.audio.ReminderPlaybackService
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.engine.orchestrator.ReminderTriggerOrchestrator
import com.lbr.app.engine.orchestrator.RingTriggerEvent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Adaptive Proximity Service (foregroundServiceType=location).
 * Supports both:
 * - MODE_M0_PROBE (used by M0 Feasibility Lab without touching real tasks)
 * - MODE_PRODUCTION (AND-gated PendingIntent tracking across real Room places & speed-aware lead)
 */
@AndroidEntryPoint
class AdaptiveProximityService : Service() {

    @Inject lateinit var placeDao: PlaceDao
    @Inject lateinit var repository: LbrRepository
    @Inject lateinit var settingsStore: SettingsStore
    @Inject lateinit var anchorStateStore: AnchorStateStore
    @Inject lateinit var orchestrator: ReminderTriggerOrchestrator

    private lateinit var fusedClient: FusedLocationProviderClient
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        ReminderDeliveryEngine.ensureChannels(this)
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        activeInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopProbe(this, fusedClient)
                if (!isProductionRunning(this)) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_STOP_PROD -> {
                stopProductionInternal(this, fusedClient)
                if (!isRunning(this)) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_START_PROD -> {
                synchronized(stateLock) {
                    prefs(this).edit()
                        .putBoolean(KEY_PROD_ACTIVE, true)
                        .putLong(KEY_PROD_INTERVAL_MS, DEFAULT_INITIAL_INTERVAL_MS)
                        .apply()
                }
                startForegroundCompat(buildNotification("Yui · Adaptive proximity active", "Watching nearby task places"))
                requestPendingIntentUpdates(
                    context = this,
                    client = fusedClient,
                    intervalMs = DEFAULT_INITIAL_INTERVAL_MS,
                    priority = Priority.PRIORITY_HIGH_ACCURACY
                )
                DeliveryLogStore.updateProximityStatus("Adaptive tracking active (production)")
                return START_STICKY
            }
        }

        // Default: M0 probe mode
        val initialTarget = if (intent?.hasExtra(EXTRA_LAT) == true && intent.hasExtra(EXTRA_LNG)) {
            GeoPoint(
                intent.getDoubleExtra(EXTRA_LAT, 0.0),
                intent.getDoubleExtra(EXTRA_LNG, 0.0)
            )
        } else {
            null
        }

        synchronized(stateLock) {
            val p = prefs(this)
            p.edit().apply {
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

        startForegroundCompat(buildNotification("LBR · M0 Proximity Probe", "Adaptive proximity probe active (PendingIntent)"))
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
        if (activeInstance === this) activeInstance = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun handleProductionLocation(loc: Location) {
        scope.launch {
            if (!isProductionRunning(this@AdaptiveProximityService)) return@launch
            val settings = settingsStore.settings.first()
            if (!settings.adaptiveTrackingEnabled) {
                stopProductionInternal(this@AdaptiveProximityService, fusedClient)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }

            val here = GeoPoint(loc.latitude, loc.longitude)
            val speedMps = if (settings.speedAwareLeadEnabled) loc.speed.toDouble().coerceAtLeast(0.0) else 0.0
            val allPlaces = placeDao.getAllPlacesOnce()

            // Refresh anchor occupancy from live fix
            allPlaces.filter { it.isHomeAnchor || it.isWorkAnchor }.forEach { anchor ->
                val dist = AdaptiveProximityEngine.distanceMeters(here, GeoPoint(anchor.lat, anchor.lng))
                val inside = dist <= maxOf(150, anchor.innerRadiusM)
                if (anchor.isHomeAnchor) anchorStateStore.insideHome = inside
                if (anchor.isWorkAnchor) anchorStateStore.insideWork = inside
            }

            val activePlaceIds = repository.resolveActiveTaskPlaceIds()
            val activePlaces = allPlaces.filter { it.id in activePlaceIds && !it.isMuted }
            if (activePlaces.isEmpty() || anchorStateStore.insideAnyAnchor) {
                stopProductionInternal(this@AdaptiveProximityService, fusedClient)
                if (!isRunning(this@AdaptiveProximityService)) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return@launch
            }

            // Check stationary > 3 min
            val stationaryMs = System.currentTimeMillis() - anchorStateStore.lastMotionChangedMs
            if (!anchorStateStore.isMoving && anchorStateStore.lastMotionChangedMs > 0L && stationaryMs > 180_000L) {
                stopProductionInternal(this@AdaptiveProximityService, fusedClient)
                if (!isRunning(this@AdaptiveProximityService)) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return@launch
            }

            var nearestDist = Double.MAX_VALUE
            var bestInterval = 60_000L
            var bestBand = ProximityBand.PASSIVE_FAR

            for (place in activePlaces) {
                val eval = AdaptiveProximityEngine.evaluate(
                    current = here,
                    target = GeoPoint(place.lat, place.lng),
                    baseOuterMeters = place.outerRadiusM.toDouble(),
                    innerMeters = place.innerRadiusM.toDouble(),
                    speedMps = speedMps
                )
                if (eval.distanceMeters < nearestDist) {
                    nearestDist = eval.distanceMeters
                    bestBand = eval.band
                    bestInterval = eval.suggestedUpdateIntervalMs ?: 60_000L
                }

                val prevBand = synchronized(stateLock) {
                    prefs(this@AdaptiveProximityService).getString("prod_band_${place.id}", null)
                        ?.let { runCatching { ProximityBand.valueOf(it) }.getOrNull() }
                }
                synchronized(stateLock) {
                    prefs(this@AdaptiveProximityService).edit()
                        .putString("prod_band_${place.id}", eval.band.name)
                        .apply()
                }

                if (prevBand != eval.band) {
                    when {
                        eval.band == ProximityBand.INNER_RING ->
                            orchestrator.onGeofenceEvent(place.id, RingTriggerEvent.INNER_ENTER)
                        eval.band == ProximityBand.OUTER_RING ->
                            orchestrator.onGeofenceEvent(place.id, RingTriggerEvent.OUTER_ENTER)
                        (prevBand == ProximityBand.OUTER_RING || prevBand == ProximityBand.INNER_RING) &&
                            eval.band != ProximityBand.OUTER_RING && eval.band != ProximityBand.INNER_RING ->
                            orchestrator.onGeofenceEvent(place.id, RingTriggerEvent.OUTER_EXIT)
                    }
                }
            }

            DeliveryLogStore.updateProximityStatus(
                "${settings.identity.companionName} watching ${activePlaces.size} place(s) · nearest ${nearestDist.roundToInt()} m (${bestBand.name})"
            )

            if (nearestDist > AdaptiveProximityEngine.FAR_THRESHOLD_METERS) {
                stopProductionInternal(this@AdaptiveProximityService, fusedClient)
                if (!isRunning(this@AdaptiveProximityService)) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return@launch
            }

            val stored = synchronized(stateLock) {
                prefs(this@AdaptiveProximityService).getLong(KEY_PROD_INTERVAL_MS, DEFAULT_INITIAL_INTERVAL_MS)
            }
            if (bestInterval != stored) {
                synchronized(stateLock) {
                    prefs(this@AdaptiveProximityService).edit().putLong(KEY_PROD_INTERVAL_MS, bestInterval).apply()
                }
                val priority = when (bestBand) {
                    ProximityBand.INNER_RING, ProximityBand.OUTER_RING, ProximityBand.HIGH_ACCURACY_NEAR ->
                        Priority.PRIORITY_HIGH_ACCURACY
                    else -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
                }
                requestPendingIntentUpdates(this@AdaptiveProximityService, fusedClient, bestInterval, priority)
            }
        }
    }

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

    private fun buildNotification(title: String, text: String): Notification {
        return NotificationCompat.Builder(this, ReminderDeliveryEngine.CHANNEL_SERVICES)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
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
        private const val KEY_PROD_ACTIVE = "prod_active"
        private const val KEY_PROD_INTERVAL_MS = "prod_interval_ms"
        private const val KEY_TARGET_LAT_BITS = "target_lat_bits"
        private const val KEY_TARGET_LNG_BITS = "target_lng_bits"
        private const val KEY_INTERVAL_MS = "current_interval_ms"
        private const val KEY_LAST_BAND = "last_band"
        private const val KEY_LAST_LOGGED_AT_MS = "last_logged_at_ms"

        const val ACTION_STOP = "com.lbr.app.PROXIMITY_STOP"
        const val ACTION_START_PROD = "com.lbr.app.PROXIMITY_START_PROD"
        const val ACTION_STOP_PROD = "com.lbr.app.PROXIMITY_STOP_PROD"
        private const val EXTRA_LAT = "extra_lat"
        private const val EXTRA_LNG = "extra_lng"

        private val stateLock = Any()
        @Volatile private var activeInstance: AdaptiveProximityService? = null

        private fun prefs(context: Context) =
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun isRunning(context: Context): Boolean = synchronized(stateLock) {
            prefs(context).getBoolean(KEY_ACTIVE, false)
        }

        fun isProductionRunning(context: Context): Boolean = synchronized(stateLock) {
            prefs(context).getBoolean(KEY_PROD_ACTIVE, false)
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
            synchronized(stateLock) {
                prefs(context).edit()
                    .putBoolean(KEY_ACTIVE, false)
                    .remove(KEY_LAST_BAND)
                    .putLong(KEY_LAST_LOGGED_AT_MS, 0L)
                    .apply()
            }
            if (!isProductionRunning(context)) {
                runCatching { client.removeLocationUpdates(locationPendingIntent(context)) }
                DeliveryLogStore.updateProximityStatus("Idle (passive)")
            }
        }

        private fun stopProductionInternal(context: Context, client: FusedLocationProviderClient) {
            synchronized(stateLock) {
                prefs(context).edit().putBoolean(KEY_PROD_ACTIVE, false).apply()
            }
            if (!isRunning(context)) {
                runCatching { client.removeLocationUpdates(locationPendingIntent(context)) }
                DeliveryLogStore.updateProximityStatus("Idle (passive geofences)")
            }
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
                DeliveryLogStore.updateProximityStatus("Tracking failed: ${err.message}")
            }
        }

        fun onPendingIntentLocation(context: Context, loc: Location, batchSize: Int) {
            val appCtx = context.applicationContext
            if (isProductionRunning(appCtx)) {
                activeInstance?.handleProductionLocation(loc)
            }
            if (!isRunning(appCtx)) return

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

            if (previousBand != null && previousBand != eval.band &&
                (eval.band == ProximityBand.OUTER_RING || eval.band == ProximityBand.INNER_RING)
            ) {
                ReminderDeliveryEngine.postActionableReminder(
                    context = appCtx,
                    notificationId = 1003,
                    companionName = CompanionIdentity.DEFAULT_COMPANION_NAME,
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
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AdaptiveProximityService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun startProduction(context: Context) {
            val intent = Intent(context, AdaptiveProximityService::class.java).apply {
                action = ACTION_START_PROD
            }
            runCatching { context.startForegroundService(intent) }
        }

        fun stopProduction(context: Context) {
            val intent = Intent(context, AdaptiveProximityService::class.java).apply {
                action = ACTION_STOP_PROD
            }
            runCatching { context.startService(intent) }
        }
    }
}
