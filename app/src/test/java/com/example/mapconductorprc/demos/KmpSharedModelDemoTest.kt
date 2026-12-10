package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KmpSharedModelDemoTest {

    @Test
    fun longitudeWrapsAcrossTheAntimeridian() {
        assertEquals(-170.0, normalizeKmpLongitude(190.0), 1e-9)
        assertEquals(170.0, normalizeKmpLongitude(-190.0), 1e-9)
        assertEquals(-180.0, normalizeKmpLongitude(180.0), 1e-9)
        assertEquals(0.0, normalizeKmpLongitude(0.0), 1e-9)
        assertEquals(0.0, normalizeKmpLongitude(Double.NaN), 1e-9)
    }

    @Test
    fun bearingStaysInOneTurn() {
        assertEquals(0.0, normalizeKmpBearing(360.0), 1e-9)
        assertEquals(90.0, normalizeKmpBearing(450.0), 1e-9)
        assertEquals(315.0, normalizeKmpBearing(-45.0), 1e-9)
        assertEquals(0.0, normalizeKmpBearing(Double.POSITIVE_INFINITY), 1e-9)
    }

    @Test
    fun geoPointRejectsInvalidLatitude() {
        assertThrows(IllegalArgumentException::class.java) {
            KmpGeoPoint(latitude = 91.0, longitude = 0.0)
        }
    }

    @Test
    fun cameraNormalizationClampsZoomAndTilt() {
        val camera = KmpCamera(
            center = KmpGeoPoint(35.6812, 190.0),
            zoom = 30.0,
            bearing = 450.0,
            tilt = 90.0,
        ).normalized()

        assertEquals(-170.0, camera.center.longitude, 1e-9)
        assertEquals(KMP_MAX_ZOOM, camera.zoom, 1e-9)
        assertEquals(90.0, camera.bearing, 1e-9)
        assertEquals(KMP_MAX_TILT, camera.tilt, 1e-9)
    }

    @Test
    fun cameraOperationsDoNotMutateTheOriginalState() {
        val camera = KmpCamera(
            center = KmpGeoPoint(35.6812, 139.7671),
            zoom = 15.0,
            bearing = 350.0,
            tilt = 45.0,
        )

        val zoomed = camera.zoomedBy(2.0)
        val rotated = camera.rotatedBy(20.0)
        val tilted = camera.tiltedBy(30.0)

        assertEquals(15.0, camera.zoom, 1e-9)
        assertEquals(17.0, zoomed.zoom, 1e-9)
        assertEquals(10.0, rotated.bearing, 1e-9)
        assertEquals(KMP_MAX_TILT, tilted.tilt, 1e-9)
    }

    @Test
    fun selectingUnknownMarkerClearsSelection() {
        val state = sampleState().selectMarker("missing")

        assertNull(state.selectedMarkerId)
        assertNull(state.selectedMarker)
    }

    @Test
    fun selectingKnownMarkerExposesIt() {
        val state = sampleState().selectMarker("tokyo")

        assertEquals("tokyo", state.selectedMarkerId)
        assertEquals("東京駅", state.selectedMarker?.title)
    }

    @Test
    fun moveMarkerOnlyUpdatesTheTarget() {
        val moved = sampleState().moveMarker("kitte", KmpGeoPoint(35.6800, 139.7650))

        assertEquals(35.6812, moved.markers.first { it.id == "tokyo" }.position.latitude, 1e-9)
        assertEquals(35.6800, moved.markers.first { it.id == "kitte" }.position.latitude, 1e-9)
    }

    @Test
    fun movingUnknownMarkerIsANoOp() {
        val state = sampleState()

        assertEquals(state, state.moveMarker("missing", KmpGeoPoint(0.0, 0.0)))
    }

    @Test
    fun removingSelectedMarkerClearsSelection() {
        val state = sampleState().selectMarker("tokyo").removeMarker("tokyo")

        assertEquals(1, state.markers.size)
        assertNull(state.selectedMarkerId)
    }

    @Test
    fun upsertReplacesByIdAndAppends() {
        val replacement = KmpMarker(
            id = "tokyo",
            position = KmpGeoPoint(35.7000, 139.7000),
            title = "東京駅（更新）",
        )
        val state = sampleState().upsertMarker(replacement)

        assertEquals(2, state.markers.size)
        assertEquals("tokyo", state.markers.last().id)
        assertEquals(35.7000, state.markers.last().position.latitude, 1e-9)
    }

    @Test
    fun duplicateMarkerIdsAreRejected() {
        val marker = KmpMarker("same", KmpGeoPoint(0.0, 0.0))

        assertThrows(IllegalArgumentException::class.java) {
            KmpMapState(markers = listOf(marker, marker))
        }
    }

    @Test
    fun withCameraStoresNormalizedValues() {
        val state = KmpMapState().withCamera(
            KmpCamera(
                center = KmpGeoPoint(0.0, 200.0),
                zoom = -3.0,
                bearing = -10.0,
                tilt = 100.0,
            ),
        )

        assertEquals(-160.0, state.camera.center.longitude, 1e-9)
        assertEquals(KMP_MIN_ZOOM, state.camera.zoom, 1e-9)
        assertEquals(350.0, state.camera.bearing, 1e-9)
        assertEquals(KMP_MAX_TILT, state.camera.tilt, 1e-9)
    }

    @Test
    fun geoPointAdapterRoundTripsThroughMapConductor() {
        val original = KmpGeoPoint(35.6812, 139.7671, altitude = 12.5)

        val roundTrip = original.toMapConductorGeoPoint().toKmpGeoPoint()

        assertEquals(original, roundTrip)
    }

    @Test
    fun cameraAdapterNormalizesProviderValues() {
        val providerCamera = MapCameraPosition(
            position = GeoPoint(35.6812, 139.7671),
            zoom = 30.0,
            bearing = 450.0,
            tilt = 75.0,
        )

        val camera = providerCamera.toKmpCamera()

        assertEquals(35.6812, camera.center.latitude, 1e-9)
        assertEquals(139.7671, camera.center.longitude, 1e-9)
        assertEquals(KMP_MAX_ZOOM, camera.zoom, 1e-9)
        assertEquals(90.0, camera.bearing, 1e-9)
        assertEquals(KMP_MAX_TILT, camera.tilt, 1e-9)
    }

    @Test
    fun cameraAdapterFallsBackForNonFiniteValues() {
        val providerCamera = MapCameraPosition(
            position = GeoPoint(0.0, 0.0),
            zoom = Double.NaN,
            bearing = Double.NEGATIVE_INFINITY,
            tilt = Double.POSITIVE_INFINITY,
        )

        val camera = providerCamera.toKmpCamera()

        assertEquals(0.0, camera.zoom, 1e-9)
        assertEquals(0.0, camera.bearing, 1e-9)
        assertEquals(0.0, camera.tilt, 1e-9)
    }

    @Test
    fun cameraAdapterRoundTripsThroughMapConductor() {
        val original = KmpCamera(
            center = KmpGeoPoint(35.6812, 139.7671, altitude = 0.0),
            zoom = 15.5,
            bearing = 30.0,
            tilt = 45.0,
        )

        val converted = original.toMapConductorCamera()

        assertEquals(original.center.latitude, converted.position.latitude, 1e-9)
        assertEquals(original.center.longitude, converted.position.longitude, 1e-9)
        assertEquals(original.zoom, converted.zoom, 1e-9)
        assertEquals(original.bearing, converted.bearing, 1e-9)
        assertEquals(original.tilt, converted.tilt, 1e-9)

        assertEquals(original, converted.toKmpCamera())
    }

    @Test
    fun markerAdapterMapsSharedFields() {
        val marker = KmpMarker(
            id = "tokyo",
            position = KmpGeoPoint(35.6812, 139.7671),
            title = "東京駅",
            draggable = true,
            zIndex = 7,
        )

        val state = marker.toMapConductorMarkerState()

        assertEquals("tokyo", state.id)
        assertEquals("tokyo", state.extra)
        assertTrue(state.draggable)
        assertEquals(7, state.zIndex)
        assertEquals(35.6812, state.position.latitude, 1e-9)

        val roundTrip = state.toKmpMarker()
        assertEquals("tokyo", roundTrip.id)
        assertEquals(marker.position.latitude, roundTrip.position.latitude, 1e-9)
        assertEquals(marker.position.longitude, roundTrip.position.longitude, 1e-9)
        assertEquals(0.0, requireNotNull(roundTrip.position.altitude), 1e-9)
        assertTrue(roundTrip.draggable)
        assertEquals(7, roundTrip.zIndex)
        assertNull(roundTrip.title)
    }

    @Test
    fun markerAdapterUsesZeroForNullZIndex() {
        val state = com.mapconductor.core.marker.MarkerState(
            position = GeoPoint(35.0, 139.0),
            id = "plain",
        )

        assertEquals(0, state.toKmpMarker().zIndex)
    }

    @Test
    fun mapStateAdaptersKeepCameraAndMarkerOrder() {
        val state = sampleState()

        val camera = state.toMapConductorCamera()
        val markers = state.toMapConductorMarkers()
        val markerMap = state.toMapConductorMarkerMap()

        assertEquals(35.6812, camera.position.latitude, 1e-9)
        assertEquals(
            listOf("tokyo", "kitte"),
            markers.map { it.id },
        )
        assertEquals(setOf("tokyo", "kitte"), markerMap.keys)
        assertEquals(markers[0].id, markerMap.getValue("tokyo").id)
        assertEquals(
            markers[0].position.latitude,
            markerMap.getValue("tokyo").position.latitude,
            1e-9,
        )
    }

    @Test
    fun markerTitleStaysInTheSharedModel() {
        val state = sampleState()

        assertFalse(state.markers.isEmpty())
        assertEquals("東京駅", state.markers.first().title)
    }

    private fun sampleState(): KmpMapState =
        KmpMapState(
            camera = KmpCamera(
                center = KmpGeoPoint(35.6812, 139.7671),
                zoom = 16.0,
            ),
            markers = listOf(
                KmpMarker(
                    id = "tokyo",
                    position = KmpGeoPoint(35.6812, 139.7671),
                    title = "東京駅",
                ),
                KmpMarker(
                    id = "kitte",
                    position = KmpGeoPoint(35.6797, 139.7649),
                    title = "KITTE",
                ),
            ),
        )
}
