package com.lbr.app.engine.geofence

import com.lbr.app.domain.model.GeoPoint
import com.lbr.app.domain.model.ProximityBand
import com.lbr.app.domain.model.ProximityEvaluation
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin adaptive proximity calculator combining Haversine distance,
 * speed-aware outer lead expansion, tiered polling intervals, and AND-gated activation.
 */
object AdaptiveProximityEngine {

    private const val EARTH_RADIUS_METERS = 6_371_000.0
    const val FAR_THRESHOLD_METERS = 3_000.0
    const val NEAR_THRESHOLD_METERS = 1_000.0
    const val DEFAULT_LEAD_SECONDS = 35.0
    const val DEFAULT_MAX_LEAD_METERS = 1_200.0

    fun distanceMeters(from: GeoPoint, to: GeoPoint): Double {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLat = Math.toRadians(to.latitude - from.latitude)
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val a = sin(dLat / 2.0).pow(2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2.0).pow(2)
        val c = 2.0 * asin(min(1.0, sqrt(a)))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Expands outer trigger radius smoothly at motorbike/car speeds so users receive ~35s heads-up.
     */
    fun effectiveOuterRadiusMeters(
        baseOuterMeters: Double,
        speedMps: Double,
        leadSeconds: Double = DEFAULT_LEAD_SECONDS,
        maxLeadMeters: Double = DEFAULT_MAX_LEAD_METERS
    ): Double {
        val safeBase = max(150.0, baseOuterMeters)
        val safeSpeed = max(0.0, speedMps)
        val speedLead = safeSpeed * leadSeconds
        val cap = max(safeBase, maxLeadMeters)
        return min(cap, max(safeBase, speedLead))
    }

    fun evaluate(
        current: GeoPoint,
        target: GeoPoint,
        baseOuterMeters: Double = 500.0,
        innerMeters: Double = 150.0,
        speedMps: Double = 0.0
    ): ProximityEvaluation {
        val dist = distanceMeters(current, target)
        val effectiveOuter = effectiveOuterRadiusMeters(baseOuterMeters, speedMps)
        val safeInner = min(max(100.0, innerMeters), effectiveOuter - 50.0).coerceAtLeast(100.0)

        val (band, intervalMs) = when {
            dist <= safeInner -> ProximityBand.INNER_RING to 5_000L
            dist <= effectiveOuter -> ProximityBand.OUTER_RING to 8_000L
            dist <= NEAR_THRESHOLD_METERS -> ProximityBand.HIGH_ACCURACY_NEAR to 12_000L
            dist <= FAR_THRESHOLD_METERS -> ProximityBand.BALANCED_APPROACH to 40_000L
            else -> ProximityBand.PASSIVE_FAR to null
        }

        return ProximityEvaluation(
            distanceMeters = dist,
            effectiveOuterRadiusMeters = effectiveOuter,
            innerRadiusMeters = safeInner,
            band = band,
            suggestedUpdateIntervalMs = intervalMs
        )
    }

    /**
     * AND-gate: runs foreground adaptive tracking only when outside Home/Work,
     * moving, with active tasks today, and within approach range.
     */
    fun shouldRunAdaptiveTracking(
        insideAnchor: Boolean,
        isMoving: Boolean,
        hasActiveTasksToday: Boolean,
        nearestDistanceMeters: Double
    ): Boolean {
        return !insideAnchor && isMoving && hasActiveTasksToday && nearestDistanceMeters <= FAR_THRESHOLD_METERS
    }

    data class ProximityLogDecision(
        val shouldRecordEvent: Boolean,
        val reason: String,
        val fixAgeSec: Long,
        val isBatchSpike: Boolean
    )

    fun evaluateLogDecision(
        previousBand: ProximityBand?,
        currentBand: ProximityBand,
        fixAgeMs: Long,
        batchSize: Int,
        lastLoggedAtMs: Long,
        nowMs: Long,
        heartbeatIntervalMs: Long = 60_000L,
        lagThresholdMs: Long = 15_000L
    ): ProximityLogDecision {
        val fixAgeSec = fixAgeMs.coerceAtLeast(0L) / 1000L
        val isBatchSpike = fixAgeMs >= lagThresholdMs || batchSize > 1
        return when {
            previousBand == null -> ProximityLogDecision(
                shouldRecordEvent = true,
                reason = "PROBE_FIRST_FIX",
                fixAgeSec = fixAgeSec,
                isBatchSpike = isBatchSpike
            )
            previousBand != currentBand -> ProximityLogDecision(
                shouldRecordEvent = true,
                reason = "BAND_CHANGE (${previousBand.name} -> ${currentBand.name})",
                fixAgeSec = fixAgeSec,
                isBatchSpike = isBatchSpike
            )
            isBatchSpike && (nowMs - lastLoggedAtMs >= 30_000L) -> ProximityLogDecision(
                shouldRecordEvent = true,
                reason = "LAG_SPIKE (age=${fixAgeSec}s, batch=$batchSize)",
                fixAgeSec = fixAgeSec,
                isBatchSpike = true
            )
            nowMs - lastLoggedAtMs >= heartbeatIntervalMs -> ProximityLogDecision(
                shouldRecordEvent = true,
                reason = "HEARTBEAT",
                fixAgeSec = fixAgeSec,
                isBatchSpike = isBatchSpike
            )
            else -> ProximityLogDecision(
                shouldRecordEvent = false,
                reason = "SUPPRESSED_TICK",
                fixAgeSec = fixAgeSec,
                isBatchSpike = isBatchSpike
            )
        }
    }
}
