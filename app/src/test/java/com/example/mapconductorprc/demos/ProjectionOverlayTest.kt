package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectionOverlayTest {

    private val tokyo = GeoPoint(35.6812, 139.7671)
    private val kanda = GeoPoint(35.6918, 139.7709)

    @Test
    fun formatLatLng_withPoint_formatsFiveDecimals() {
        assertEquals("35.68120, 139.76710", formatLatLng(tokyo))
    }

    @Test
    fun formatLatLng_null_showsPlaceholder() {
        assertEquals("—", formatLatLng(null))
    }

    @Test
    fun distanceMeters_samePoint_isZero() {
        assertEquals(0.0, projectionDistanceMeters(tokyo, tokyo), 1e-9)
    }

    @Test
    fun distanceMeters_tokyoToKanda_isAbout1p2kmAndSymmetric() {
        val forward = projectionDistanceMeters(tokyo, kanda)
        val backward = projectionDistanceMeters(kanda, tokyo)
        assertTrue("expected about 1.0-1.5km but was $forward", forward in 1000.0..1500.0)
        assertEquals(forward, backward, 1e-6)
    }
}
