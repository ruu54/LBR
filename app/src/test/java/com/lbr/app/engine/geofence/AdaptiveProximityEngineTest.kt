package com.lbr.app.engine.geofence

import com.lbr.app.domain.model.GeoPoint
import com.lbr.app.domain.model.ProximityBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveProximityEngineTest {

    private val superindo = GeoPoint(latitude = -6.2000, longitude = 106.8167)

    @Test
    fun distanceMeters_zeroForIdenticalPoint() {
        val dist = AdaptiveProximityEngine.distanceMeters(superindo, superindo)
        assertEquals(0.0, dist, 0.01)
    }

    @Test
    fun speedAwareLead_scalesForWalkingMotorbikeAndCars() {
        // Walking ~5 km/h = 1.39 m/s -> stays at base 500 m
        assertEquals(500.0, AdaptiveProximityEngine.effectiveOuterRadiusMeters(500.0, 5.0 / 3.6), 0.1)
        // Motorbike 30 km/h = 8.33 m/s -> 35s lead is 292 m -> stays at base 500 m
        assertEquals(500.0, AdaptiveProximityEngine.effectiveOuterRadiusMeters(500.0, 30.0 / 3.6), 0.1)
        // Car 60 km/h = 16.67 m/s -> 35s lead = 583.3 m
        assertEquals(583.33, AdaptiveProximityEngine.effectiveOuterRadiusMeters(500.0, 60.0 / 3.6), 1.0)
        // Car 90 km/h = 25 m/s -> 35s lead = 875 m
        assertEquals(875.0, AdaptiveProximityEngine.effectiveOuterRadiusMeters(500.0, 90.0 / 3.6), 0.1)
        // Very fast speed clamps at max lead cap 1200 m
        assertEquals(1200.0, AdaptiveProximityEngine.effectiveOuterRadiusMeters(500.0, 50.0), 0.1)
    }

    @Test
    fun evaluate_assignsCorrectProximityBands() {
        // ~0.001 deg lat ~ 111 m -> INNER_RING
        val insideInner = GeoPoint(superindo.latitude + 0.001, superindo.longitude)
        assertEquals(ProximityBand.INNER_RING, AdaptiveProximityEngine.evaluate(insideInner, superindo).band)

        // ~0.003 deg lat ~ 333 m -> OUTER_RING
        val insideOuter = GeoPoint(superindo.latitude + 0.003, superindo.longitude)
        assertEquals(ProximityBand.OUTER_RING, AdaptiveProximityEngine.evaluate(insideOuter, superindo).band)

        // ~0.007 deg lat ~ 778 m -> HIGH_ACCURACY_NEAR
        val near = GeoPoint(superindo.latitude + 0.007, superindo.longitude)
        assertEquals(ProximityBand.HIGH_ACCURACY_NEAR, AdaptiveProximityEngine.evaluate(near, superindo).band)

        // ~0.018 deg lat ~ 2001 m -> BALANCED_APPROACH
        val mid = GeoPoint(superindo.latitude + 0.018, superindo.longitude)
        assertEquals(ProximityBand.BALANCED_APPROACH, AdaptiveProximityEngine.evaluate(mid, superindo).band)

        // ~0.04 deg lat ~ 4447 m -> PASSIVE_FAR
        val farEval = AdaptiveProximityEngine.evaluate(
            GeoPoint(superindo.latitude + 0.04, superindo.longitude),
            superindo
        )
        assertEquals(ProximityBand.PASSIVE_FAR, farEval.band)
        assertNull(farEval.suggestedUpdateIntervalMs)
    }

    @Test
    fun shouldRunAdaptiveTracking_enforcesAndGate() {
        assertTrue(AdaptiveProximityEngine.shouldRunAdaptiveTracking(insideAnchor = false, isMoving = true, hasActiveTasksToday = true, nearestDistanceMeters = 1200.0))
        assertFalse(AdaptiveProximityEngine.shouldRunAdaptiveTracking(insideAnchor = true, isMoving = true, hasActiveTasksToday = true, nearestDistanceMeters = 1200.0))
        assertFalse(AdaptiveProximityEngine.shouldRunAdaptiveTracking(insideAnchor = false, isMoving = false, hasActiveTasksToday = true, nearestDistanceMeters = 1200.0))
        assertFalse(AdaptiveProximityEngine.shouldRunAdaptiveTracking(insideAnchor = false, isMoving = true, hasActiveTasksToday = false, nearestDistanceMeters = 1200.0))
        assertFalse(AdaptiveProximityEngine.shouldRunAdaptiveTracking(insideAnchor = false, isMoving = true, hasActiveTasksToday = true, nearestDistanceMeters = 4500.0))
    }
}
