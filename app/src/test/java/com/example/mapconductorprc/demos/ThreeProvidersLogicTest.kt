package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreeProvidersLogicTest {

    private val validKey = "AIzaSyDummyKeyForUnitTest1234567890AB"

    @Test
    fun treatsNullAndBlankKeyAsMissing() {
        assertEquals(ApiKeyState.MISSING, apiKeyState(null))
        assertEquals(ApiKeyState.MISSING, apiKeyState(""))
        assertEquals(ApiKeyState.MISSING, apiKeyState("   "))
        assertFalse(ApiKeyState.MISSING.isUsable)
    }

    @Test
    fun detectsUnresolvedManifestPlaceholder() {
        assertEquals(ApiKeyState.UNRESOLVED_PLACEHOLDER, apiKeyState("\${googleMapsApiKey}"))
        assertFalse(ApiKeyState.UNRESOLVED_PLACEHOLDER.isUsable)
    }

    @Test
    fun detectsDummyAndShortValues() {
        assertEquals(ApiKeyState.PLACEHOLDER_VALUE, apiKeyState("YOUR_API_KEY"))
        assertEquals(ApiKeyState.PLACEHOLDER_VALUE, apiKeyState(" replace_me "))
        assertEquals(ApiKeyState.TOO_SHORT, apiKeyState("AIza123"))
        assertFalse(ApiKeyState.TOO_SHORT.isUsable)
    }

    @Test
    fun acceptsAConfiguredKeyAndTrimsIt() {
        assertEquals(ApiKeyState.PRESENT, apiKeyState(validKey))
        assertEquals(ApiKeyState.PRESENT, apiKeyState("  $validKey  "))
        assertTrue(ApiKeyState.PRESENT.isUsable)
    }

    @Test
    fun googleMapsFallsBackToMapLibreWhenKeyIsMissing() {
        val selection = resolveProviderSelection(
            requested = ThreeProvider.GOOGLE_MAPS,
            googleMapsKey = ApiKeyState.MISSING,
        )
        assertEquals(ThreeProvider.GOOGLE_MAPS, selection.requested)
        assertEquals(ThreeProvider.MAPLIBRE, selection.active)
        assertTrue(selection.requiresSetup)
        assertTrue(selection.isFallback)
        assertTrue(selection.reason.contains("未設定"))
    }

    @Test
    fun googleMapsGetsSelectedWhenKeyIsPresent() {
        val selection = resolveProviderSelection(
            requested = ThreeProvider.GOOGLE_MAPS,
            googleMapsKey = ApiKeyState.PRESENT,
        )
        assertEquals(ThreeProvider.GOOGLE_MAPS, selection.active)
        assertFalse(selection.requiresSetup)
        assertFalse(selection.isFallback)
    }

    @Test
    fun keylessProvidersNeverRequireApiKeySetup() {
        listOf(ThreeProvider.MAPLIBRE, ThreeProvider.OPEN_MOBILE_MAPS).forEach { provider ->
            val selection = resolveProviderSelection(provider, ApiKeyState.MISSING)
            assertEquals(provider, selection.active)
            assertFalse(selection.requiresSetup)
            assertFalse(selection.isFallback)
        }
    }

    @Test
    fun everyProviderHasACompleteFactRow() {
        assertEquals(5, providerFactRows.size)
        providerFactRows.forEach { row ->
            assertTrue(row.aspect.isNotBlank())
            assertTrue(row.maplibre.isNotBlank())
            assertTrue(row.openMobileMaps.isNotBlank())
            assertTrue(row.googleMaps.isNotBlank())
        }
        assertEquals(ThreeProvider.entries.size, providerCostNotes.size)
    }

    @Test
    fun setupGuideCoversDependencyManifestAndBilling() {
        assertEquals(5, setupStepCount())
        assertTrue(googleMapsSetupSteps.any { it.code?.contains("for-googlemaps") == true })
        assertTrue(googleMapsSetupSteps.any { it.code?.contains(GOOGLE_MAPS_API_KEY_META_DATA) == true })
        assertTrue(googleMapsSetupSteps.any { it.detail.contains("予算アラート") })
    }

    @Test
    fun handoffFromMapLibreToOpenMobileMapsDropsTilt() {
        val camera = CameraSnapshot(
            latitude = 35.6812,
            longitude = 139.7671,
            zoom = 13.0,
            tilt = 45.0,
            bearing = 20.0,
        )
        val handoff = cameraHandoff(ThreeProvider.MAPLIBRE, ThreeProvider.OPEN_MOBILE_MAPS, camera)

        assertEquals(35.6812, handoff.after.latitude, 0.000001)
        assertEquals(139.7671, handoff.after.longitude, 0.000001)
        assertEquals(13.0, handoff.after.zoom, 0.000001)
        assertEquals(0.0, handoff.after.tilt, 0.000001)
        assertEquals(20.0, handoff.after.bearing, 0.000001)
        assertFalse(handoff.isLossless)
        assertTrue(handoff.adjustments.any { it.contains("チルト") })
    }

    @Test
    fun handoffToGoogleMapsKeepsTiltWithinSdkLimit() {
        val camera = CameraSnapshot(
            latitude = 35.6812,
            longitude = 139.7671,
            zoom = 13.0,
            tilt = 45.0,
            bearing = 30.0,
        )
        val handoff = cameraHandoff(ThreeProvider.OPEN_MOBILE_MAPS, ThreeProvider.GOOGLE_MAPS, camera)

        assertEquals(45.0, handoff.after.tilt, 0.000001)
        assertTrue(handoff.isLossless)
        assertEquals("カメラをそのまま引き継ぎました。", handoff.summary)
    }

    @Test
    fun clampsZoomAndTiltToGoogleLimits() {
        val camera = CameraSnapshot(
            latitude = 90.0,
            longitude = 139.7671,
            zoom = 25.0,
            tilt = 80.0,
            bearing = -10.0,
        )
        val handoff = cameraHandoff(ThreeProvider.MAPLIBRE, ThreeProvider.GOOGLE_MAPS, camera)

        assertEquals(85.0, handoff.after.latitude, 0.000001)
        assertEquals(21.0, handoff.after.zoom, 0.000001)
        assertEquals(67.5, handoff.after.tilt, 0.000001)
        assertEquals(350.0, handoff.after.bearing, 0.000001)
        assertEquals(3, handoff.adjustments.size)
    }

    @Test
    fun handoffSanitizesNonFiniteCameraAndWrapsLongitude() {
        val handoff = cameraHandoff(
            ThreeProvider.MAPLIBRE,
            ThreeProvider.MAPLIBRE,
            CameraSnapshot(
                latitude = Double.NaN,
                longitude = 190.0,
                zoom = Double.NaN,
                tilt = Double.NaN,
                bearing = Double.NaN,
            ),
        )

        assertEquals(0.0, handoff.after.latitude, 0.000001)
        assertEquals(-170.0, handoff.after.longitude, 0.000001)
        assertEquals(0.0, handoff.after.zoom, 0.000001)
        assertEquals(0.0, handoff.after.tilt, 0.000001)
        assertEquals(0.0, handoff.after.bearing, 0.000001)
        assertTrue(handoff.adjustments.any { it.contains("緯度") })
        assertTrue(handoff.adjustments.any { it.contains("経度") })
        assertTrue(handoff.adjustments.any { it.contains("ズーム") })
        assertTrue(handoff.adjustments.any { it.contains("チルト") })
        assertEquals(0.0, normalizeBearingTo360(Double.NaN), 0.000001)
    }

    @Test
    fun normalizesBearingIntoZeroToThreeSixty() {
        assertEquals(0.0, normalizeBearingTo360(0.0), 0.000001)
        assertEquals(350.0, normalizeBearingTo360(-10.0), 0.000001)
        assertEquals(10.0, normalizeBearingTo360(370.0), 0.000001)
        assertEquals(180.0, normalizeBearingTo360(-180.0), 0.000001)
    }

    @Test
    fun cameraPoliciesReflectProviderCapabilities() {
        assertEquals(0.0, cameraPolicyFor(ThreeProvider.OPEN_MOBILE_MAPS).maxTilt, 0.000001)
        assertEquals(67.5, cameraPolicyFor(ThreeProvider.GOOGLE_MAPS).maxTilt, 0.000001)
        assertEquals(60.0, cameraPolicyFor(ThreeProvider.MAPLIBRE).maxTilt, 0.000001)
        assertTrue(cameraPolicyFor(ThreeProvider.GOOGLE_MAPS).preservesBearing)
        assertNotEquals(
            cameraPolicyFor(ThreeProvider.MAPLIBRE).maxZoom,
            cameraPolicyFor(ThreeProvider.OPEN_MOBILE_MAPS).maxZoom,
            0.0,
        )
    }

    @Test
    fun costNotesAreKeyedByProvider() {
        ThreeProvider.entries.forEach { provider ->
            val note = costNoteFor(provider)
            assertEquals(provider, note.provider)
            assertTrue(note.headline.isNotBlank())
            assertTrue(note.detail.isNotBlank())
        }
    }
}
