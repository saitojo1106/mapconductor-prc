package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibleMapLogicTest {

    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    private val camera = MapCameraPosition(
        position = GeoPoint(35.6860, 139.7500),
        zoom = 12.5,
    )

    @Test
    fun relativeLuminanceMatchesWcagEndpoints() {
        assertEquals(0.0, relativeLuminance(black), 1e-9)
        assertEquals(1.0, relativeLuminance(white), 1e-9)
    }

    @Test
    fun contrastRatioOfBlackAndWhiteIsTwentyOne() {
        assertEquals(21.0, contrastRatio(black, white), 1e-9)
        assertEquals(contrastRatio(black, white), contrastRatio(white, black), 1e-12)
    }

    @Test
    fun sameColorHasRatioOne() {
        assertEquals(1.0, contrastRatio(0xFF1565C0.toInt(), 0xFF1565C0.toInt()), 1e-9)
    }

    @Test
    fun midGrayIsBelowNormalTextAaThreshold() {
        val ratio = contrastRatio(0xFF777777.toInt(), white)
        assertEquals(4.478, ratio, 0.001)
        assertFalse(meetsWcagAa(ratio))
        assertTrue(meetsWcagAa(ratio, largeText = true))
        assertEquals(WcagContrastLevel.FAIL, wcagContrastLevel(ratio))
        assertEquals(WcagContrastLevel.AA_LARGE, wcagContrastLevel(ratio, largeText = true))
    }

    @Test
    fun wcagLevelsUseAaAndAaaBoundaries() {
        assertEquals(WcagContrastLevel.AAA, wcagContrastLevel(7.0))
        assertEquals(WcagContrastLevel.AA, wcagContrastLevel(4.5))
        assertEquals(WcagContrastLevel.AA, wcagContrastLevel(6.99))
        assertEquals(WcagContrastLevel.AA_LARGE, wcagContrastLevel(3.0, largeText = true))
        assertEquals(WcagContrastLevel.FAIL, wcagContrastLevel(2.99, largeText = true))
        assertEquals(WcagContrastLevel.FAIL, wcagContrastLevel(4.49))
    }

    @Test
    fun highContrastMarkerLabelsMeetAaForEveryCategory() {
        SpotCategory.entries.forEach { category ->
            val colors = accessibleCategoryColors(category, highContrast = true)
            val ratio = contrastRatio(colors.label, colors.fill)
            assertTrue(
                "$category のラベルコントラスト ${ratio} が AA 未満",
                meetsWcagAa(ratio),
            )
        }
    }

    @Test
    fun highContrastMarkersKeepThreeToOneAgainstOutlines() {
        val palette = accessibleMapPalette(highContrast = true)
        SpotCategory.entries.forEach { category ->
            val colors = accessibleCategoryColors(category, highContrast = true)
            val ratio = contrastRatio(colors.fill, palette.markerStroke)
            assertTrue(
                "$category の輪郭コントラスト ${ratio} が 3:1 未満",
                ratio >= 3.0,
            )
        }
    }

    @Test
    fun highContrastPaletteIsStrongerAndThicker() {
        val normal = accessibleMapPalette(highContrast = false)
        val high = accessibleMapPalette(highContrast = true)

        assertFalse(normal.highContrast)
        assertTrue(high.highContrast)
        assertTrue(high.markerStrokeWidthDp > normal.markerStrokeWidthDp)
        assertTrue(high.markerLabelSizeSp > normal.markerLabelSizeSp)
        assertNotEquals(normal.markerStroke, high.markerStroke)
    }

    @Test
    fun panelTextAndSelectedRowMeetAaInBothModes() {
        listOf(false, true).forEach { highContrast ->
            val palette = accessibleMapPalette(highContrast)
            val body = contrastRatio(palette.panelForeground, palette.panelBackground)
            val muted = contrastRatio(palette.mutedForeground, palette.panelBackground)
            val selected = contrastRatio(
                palette.selectedRowForeground,
                palette.selectedRowBackground,
            )
            assertTrue("body=$body", body >= 7.0)
            assertTrue("muted=$muted", muted >= 4.5)
            assertTrue("selected=$selected", selected >= 4.5)
        }
    }

    @Test
    fun highContrastCategoryFillsAreDistinct() {
        val fills = SpotCategory.entries.map {
            accessibleCategoryColors(it, highContrast = true).fill
        }
        assertEquals(SpotCategory.entries.size, fills.toSet().size)
    }

    @Test
    fun zoomInAndOutUseConfiguredStep() {
        val zoomedIn = zoomCamera(camera, ACCESSIBLE_ZOOM_STEP)
        val zoomedOut = zoomCamera(camera, -ACCESSIBLE_ZOOM_STEP)

        assertEquals(13.25, zoomedIn.zoom, 1e-9)
        assertEquals(11.75, zoomedOut.zoom, 1e-9)
        assertEquals(camera.position, zoomedIn.position)
    }

    @Test
    fun zoomIsClampedToSupportedRange() {
        assertEquals(ACCESSIBLE_MAX_ZOOM, zoomCamera(camera, 100.0).zoom, 1e-9)
        assertEquals(ACCESSIBLE_MIN_ZOOM, zoomCamera(camera, -100.0).zoom, 1e-9)
    }

    @Test
    fun panDirectionsMoveTheCameraAsExpected() {
        val up = panCamera(camera, AccessiblePanDirection.UP)
        val down = panCamera(camera, AccessiblePanDirection.DOWN)
        val left = panCamera(camera, AccessiblePanDirection.LEFT)
        val right = panCamera(camera, AccessiblePanDirection.RIGHT)
        val step = panStepDegrees(camera.zoom)

        assertTrue(up.position.latitude > camera.position.latitude)
        assertTrue(down.position.latitude < camera.position.latitude)
        assertTrue(left.position.longitude < camera.position.longitude)
        assertTrue(right.position.longitude > camera.position.longitude)
        assertEquals(camera.position.latitude + step, up.position.latitude, 1e-9)
        assertEquals(camera.position.longitude + step, right.position.longitude, 1e-9)
        assertEquals(camera.zoom, up.zoom, 1e-9)
        assertEquals(camera.bearing, up.bearing, 1e-9)
        assertEquals(camera.tilt, up.tilt, 1e-9)
    }

    @Test
    fun panStepShrinksAsZoomIncreases() {
        assertTrue(panStepDegrees(8.0) > panStepDegrees(12.0))
        assertTrue(panStepDegrees(12.0) > panStepDegrees(16.0))
        assertEquals(panStepDegrees(ACCESSIBLE_MAX_ZOOM), panStepDegrees(40.0), 1e-12)
    }

    @Test
    fun latitudeIsClampedAtThePoles() {
        val northPole = camera.copy(position = GeoPoint(85.0, 139.75))
        val southPole = camera.copy(position = GeoPoint(-85.0, 139.75))

        assertEquals(85.0, panCamera(northPole, AccessiblePanDirection.UP).position.latitude, 1e-9)
        assertEquals(-85.0, panCamera(southPole, AccessiblePanDirection.DOWN).position.latitude, 1e-9)
    }

    @Test
    fun longitudeIsWrappedIntoMinus180To180() {
        assertEquals(-179.0, normalizeLongitude(181.0), 1e-9)
        assertEquals(179.0, normalizeLongitude(-181.0), 1e-9)
        assertEquals(0.0, normalizeLongitude(360.0), 1e-9)
        assertEquals(180.0, normalizeLongitude(180.0), 1e-9)

        val nearDateLine = camera.copy(position = GeoPoint(10.0, 179.99))
        assertTrue(panCamera(nearDateLine, AccessiblePanDirection.RIGHT).position.longitude < 0.0)
    }

    @Test
    fun spotLabelIncludesOrderCountCategoryRatingAndState() {
        val spot = SPOT_SEARCH_SPOTS.first()
        val label = accessibleSpotLabel(spot, index = 0, total = 12, selected = false)

        assertTrue(label.startsWith("1 / 12 件。${spot.name}。カテゴリ ${spot.category.label}。"))
        assertTrue(label.contains("評価 4.4"))
        assertTrue(label.contains("緯度 35.6717"))
        assertTrue(label.contains("経度 139.7650"))
        assertTrue(label.contains(spot.description))
        assertTrue(label.endsWith("未選択"))
    }

    @Test
    fun selectedSpotLabelSwitchesState() {
        val spot = SPOT_SEARCH_SPOTS[1]
        val label = accessibleSpotLabel(spot, index = 1, total = 12, selected = true)

        assertTrue(label.startsWith("2 / 12 件。"))
        assertTrue(label.endsWith("選択中"))
        assertNotEquals(
            accessibleSpotLabel(spot, index = 1, total = 12, selected = false),
            label,
        )
    }

    @Test
    fun cameraDescriptionUsesFourDecimalsAndOneDecimalZoom() {
        val description = accessibleCameraDescription(camera)

        assertTrue(description.contains("緯度 35.6860"))
        assertTrue(description.contains("経度 139.7500"))
        assertTrue(description.contains("ズーム 12.5"))
    }

    @Test
    fun spotAnnouncementCombinesSelectionAndCamera() {
        val spot = SPOT_SEARCH_SPOTS.first()
        val announcement = accessibleSpotAnnouncement(spot, camera)

        assertTrue(announcement.startsWith("${spot.name}（${spot.category.label}）を選択しました。"))
        assertTrue(announcement.contains(accessibleCameraDescription(camera)))
    }

    @Test
    fun coordinateFormatterKeepsSignAndFourDecimals() {
        assertEquals("-0.1234", formatAccessibleCoordinate(-0.12344))
        assertEquals("139.7671", formatAccessibleCoordinate(139.76708))
        assertEquals("12.0", formatAccessibleZoom(12.0))
    }
}
