package vn.tad.attend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.tad.attend.location.GeofenceEvaluation
import vn.tad.attend.location.LocationSnapshot
import vn.tad.attend.location.evaluateGeofence
import vn.tad.attend.location.haversineMeters

class LocationTrackerTest {
    @Test
    fun haversineMeters_samePointReturnsZero() {
        assertEquals(0.0, haversineMeters(10.776889, 106.700806, 10.776889, 106.700806), 1e-6)
    }

    @Test
    fun haversineMeters_knownCoordinatesAreAccurate() {
        // 0.001 deg latitude along meridian ~= 111.19 m
        val meridianDist = haversineMeters(10.776000, 106.700000, 10.777000, 106.700000)
        assertTrue("Expected ~111.19 m, got $meridianDist", meridianDist in 110.5..112.0)

        // Ben Thanh Market (HCMC) to Tan Son Nhat Airport (~6.5 - 7.5 km)
        val cityDist = haversineMeters(10.7725, 106.6980, 10.8188, 106.6519)
        assertTrue("Expected ~7.2 km, got $cityDist", cityDist in 7_000.0..7_500.0)
    }

    @Test
    fun evaluateGeofence_handlesInsideOutsideLocatingAndNotEnforced() {
        val branchLat = 10.776889
        val branchLon = 106.700806

        // enforceGeofence = false -> NotEnforced even if far away or GPS missing
        assertEquals(
            GeofenceEvaluation.NotEnforced,
            evaluateGeofence(
                snapshot = null,
                branchLat = branchLat,
                branchLon = branchLon,
                allowedRadiusMeters = 100,
                enforceGeofence = false,
            ),
        )

        // radius <= 0 -> NotEnforced
        assertEquals(
            GeofenceEvaluation.NotEnforced,
            evaluateGeofence(
                snapshot = LocationSnapshot(10.776889, 106.700806, 5.0, 1_000L),
                branchLat = branchLat,
                branchLon = branchLon,
                allowedRadiusMeters = 0,
                enforceGeofence = true,
            ),
        )

        // missing branch coordinates -> NotEnforced
        assertEquals(
            GeofenceEvaluation.NotEnforced,
            evaluateGeofence(
                snapshot = LocationSnapshot(10.776889, 106.700806, 5.0, 1_000L),
                branchLat = null,
                branchLon = branchLon,
                allowedRadiusMeters = 150,
                enforceGeofence = true,
            ),
        )

        // null GPS when enforced -> Locating
        assertEquals(
            GeofenceEvaluation.Locating,
            evaluateGeofence(
                snapshot = null,
                branchLat = branchLat,
                branchLon = branchLon,
                allowedRadiusMeters = 150,
                enforceGeofence = true,
            ),
        )

        // Inside geofence (~55 m away, radius 150 m)
        val inside = evaluateGeofence(
            snapshot = LocationSnapshot(10.777389, 106.700806, 8.0, 2_000L),
            branchLat = branchLat,
            branchLon = branchLon,
            allowedRadiusMeters = 150,
            enforceGeofence = true,
        )
        assertTrue(inside is GeofenceEvaluation.Inside)
        val insideVal = inside as GeofenceEvaluation.Inside
        assertEquals(150, insideVal.allowedRadiusMeters)
        assertTrue(insideVal.distanceMeters in 50.0..60.0)

        // Outside geofence (~556 m away, radius 150 m)
        val outside = evaluateGeofence(
            snapshot = LocationSnapshot(10.781889, 106.700806, 10.0, 3_000L),
            branchLat = branchLat,
            branchLon = branchLon,
            allowedRadiusMeters = 150,
            enforceGeofence = true,
        )
        assertTrue(outside is GeofenceEvaluation.Outside)
        val outsideVal = outside as GeofenceEvaluation.Outside
        assertEquals(150, outsideVal.allowedRadiusMeters)
        assertTrue(outsideVal.distanceMeters > 500.0)
    }
}
