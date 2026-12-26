package com.lbr.app.engine.geofence

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.lbr.app.data.local.db.GeofenceRegistrationEntity
import com.lbr.app.data.local.db.PlaceDao
import com.lbr.app.data.local.db.VisitAndDeliveryDao
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.repository.LbrRepository
import com.lbr.app.domain.model.GeoPoint
import com.lbr.app.engine.delivery.DeliveryLogStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Syncs Android OS GeofencingClient registrations from Room places & active tasks
 * (up to 96 geofences, leaving headroom under Android's 100-fence cap).
 * Also evaluates the AND-gate to start/stop production AdaptiveProximityService.
 */
@Singleton
class GeofenceRegistryManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val placeDao: PlaceDao,
    private val visitAndDeliveryDao: VisitAndDeliveryDao,
    private val repository: LbrRepository,
    private val settingsStore: SettingsStore,
    private val anchorStateStore: AnchorStateStore
) {
    private val geofencingClient: GeofencingClient = LocationServices.getGeofencingClient(context)

    private fun pendingIntent(): PendingIntent {
        val intent = Intent(context, ProductionGeofenceReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            PI_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
    }

    @SuppressLint("MissingPermission")
    suspend fun syncGeofences() {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) {
            DeliveryLogStore.updateProximityStatus("Location permission missing — geofences paused")
            return
        }

        val settings = settingsStore.settings.first()
        val allPlaces = placeDao.getAllPlacesOnce()
        val activePlaceIds = repository.resolveActiveTaskPlaceIds()

        // Remove previous registrations before re-adding cleanly
        removeGeofencesAwait()
        visitAndDeliveryDao.deleteAllGeofences()

        val fences = mutableListOf<Pair<Geofence, GeofenceRegistrationEntity>>()
        val now = System.currentTimeMillis()

        // 1. Always register Home & Work anchors for routine learning + AND-gate
        allPlaces.filter { it.isHomeAnchor || it.isWorkAnchor }.forEach { place ->
            val prefix = if (place.isHomeAnchor) PREFIX_ANCHOR_HOME else PREFIX_ANCHOR_WORK
            val fenceId = "$prefix${place.id}"
            val radius = maxOf(150, place.innerRadiusM).toFloat()
            val fence = Geofence.Builder()
                .setRequestId(fenceId)
                .setCircularRegion(place.lat, place.lng, radius)
                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
                .build()
            fences.add(
                fence to GeofenceRegistrationEntity(
                    fenceId = fenceId,
                    placeId = place.id,
                    ringType = if (place.isHomeAnchor) "ANCHOR_HOME" else "ANCHOR_WORK",
                    radiusM = radius.toInt(),
                    regStatus = "PENDING",
                    registeredAt = now
                )
            )
        }

        // 2. Register OUTER (and optional INNER) rings for places with active tasks today
        val taskPlaces = allPlaces.filter { it.id in activePlaceIds && !it.isMuted }
        for (place in taskPlaces) {
            if (fences.size >= MAX_GEOFENCES) break
            val outerId = "$PREFIX_OUTER${place.id}"
            val outerRadius = place.outerRadiusM.coerceIn(100, 2000).toFloat()
            val outerFence = Geofence.Builder()
                .setRequestId(outerId)
                .setCircularRegion(place.lat, place.lng, outerRadius)
                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                .setLoiteringDelay(120_000)
                .setTransitionTypes(
                    Geofence.GEOFENCE_TRANSITION_ENTER or
                        Geofence.GEOFENCE_TRANSITION_EXIT or
                        Geofence.GEOFENCE_TRANSITION_DWELL
                )
                .build()
            fences.add(
                outerFence to GeofenceRegistrationEntity(
                    fenceId = outerId,
                    placeId = place.id,
                    ringType = "OUTER",
                    radiusM = outerRadius.toInt(),
                    regStatus = "PENDING",
                    registeredAt = now
                )
            )

            if (settings.doubleRingEnabled && fences.size < MAX_GEOFENCES) {
                val innerId = "$PREFIX_INNER${place.id}"
                val innerRadius = place.innerRadiusM.coerceIn(80, 500).toFloat()
                    .coerceAtMost((outerRadius - 25f).coerceAtLeast(80f))
                val innerFence = Geofence.Builder()
                    .setRequestId(innerId)
                    .setCircularRegion(place.lat, place.lng, innerRadius)
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(
                        Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT
                    )
                    .build()
                fences.add(
                    innerFence to GeofenceRegistrationEntity(
                        fenceId = innerId,
                        placeId = place.id,
                        ringType = "INNER",
                        radiusM = innerRadius.toInt(),
                        regStatus = "PENDING",
                        registeredAt = now
                    )
                )
            }
        }

        if (fences.isEmpty()) {
            evaluateAndGate()
            return
        }

        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofences(fences.map { it.first })
            .build()

        val error = addGeofencesAwait(request)
        fences.forEach { (_, entity) ->
            visitAndDeliveryDao.upsertGeofenceRegistration(
                if (error == null) {
                    entity.copy(regStatus = "ACTIVE", errorMessage = null)
                } else {
                    entity.copy(regStatus = "FAILED", errorMessage = error)
                }
            )
        }
        evaluateAndGate()
    }

    @SuppressLint("MissingPermission")
    suspend fun evaluateAndGate(knownLocation: Location? = null) {
        val settings = settingsStore.settings.first()
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!settings.adaptiveTrackingEnabled || !hasFine) {
            if (AdaptiveProximityService.isProductionRunning(context)) {
                AdaptiveProximityService.stopProduction(context)
            }
            return
        }

        val activePlaceIds = repository.resolveActiveTaskPlaceIds()
        if (activePlaceIds.isEmpty()) {
            if (AdaptiveProximityService.isProductionRunning(context)) {
                AdaptiveProximityService.stopProduction(context)
            }
            return
        }

        val allPlaces = placeDao.getAllPlacesOnce()
        val activePlaces = allPlaces.filter { it.id in activePlaceIds && !it.isMuted }
        val loc = knownLocation ?: lastKnownLocationAwait()
        val nearestMeters = if (loc != null && activePlaces.isNotEmpty()) {
            val here = GeoPoint(loc.latitude, loc.longitude)
            activePlaces.minOf { AdaptiveProximityEngine.distanceMeters(here, GeoPoint(it.lat, it.lng)) }
        } else {
            // Unknown distance yet; let OS geofences trigger first unless already running
            AdaptiveProximityEngine.FAR_THRESHOLD_METERS + 1.0
        }

        val shouldRun = AdaptiveProximityEngine.shouldRunAdaptiveTracking(
            insideAnchor = anchorStateStore.insideAnyAnchor,
            isMoving = anchorStateStore.isMoving,
            hasActiveTasksToday = activePlaces.isNotEmpty(),
            nearestDistanceMeters = nearestMeters
        )

        val prodRunning = AdaptiveProximityService.isProductionRunning(context)
        if (shouldRun && !prodRunning) {
            AdaptiveProximityService.startProduction(context)
        } else if (!shouldRun && prodRunning) {
            AdaptiveProximityService.stopProduction(context)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun removeGeofencesAwait() = suspendCancellableCoroutine { cont ->
        geofencingClient.removeGeofences(pendingIntent())
            .addOnCompleteListener { if (cont.isActive) cont.resume(Unit) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun addGeofencesAwait(request: GeofencingRequest): String? =
        suspendCancellableCoroutine { cont ->
            geofencingClient.addGeofences(request, pendingIntent())
                .addOnSuccessListener { if (cont.isActive) cont.resume(null) }
                .addOnFailureListener { err -> if (cont.isActive) cont.resume(err.message ?: "Registration failed") }
        }

    @SuppressLint("MissingPermission")
    private suspend fun lastKnownLocationAwait(): Location? = suspendCancellableCoroutine { cont ->
        LocationServices.getFusedLocationProviderClient(context).lastLocation
            .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
            .addOnFailureListener { if (cont.isActive) cont.resume(null) }
    }

    companion object {
        private const val PI_REQUEST_CODE = 4100
        private const val MAX_GEOFENCES = 96

        const val PREFIX_ANCHOR_HOME = "ANCHOR_HOME:"
        const val PREFIX_ANCHOR_WORK = "ANCHOR_WORK:"
        const val PREFIX_OUTER = "OUTER:"
        const val PREFIX_INNER = "INNER:"
    }
}
