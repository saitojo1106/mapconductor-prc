package com.example.mapconductorprc.uiauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotRegressionTest {

    @Test
    fun stemUsesSlugsAndUtcTimestamp() {
        assertEquals(
            "catalog-list-maplibre-19700101-000000",
            screenshotFileStem("catalog-list", "MapLibre", 0L),
        )
        assertEquals(
            "hello-map-open-mobile-maps-20231114-221320",
            screenshotFileStem("Hello Map", "Open Mobile Maps", 1_700_000_000_000L),
        )
    }

    @Test
    fun slugNormalizesLabelsIntoSafeFileNames() {
        assertEquals("hello-map-sdk", slug("Hello Map (基本図形 & SDK切替)"))
        assertEquals("a-b-c", slug("--A/B_C--"))
        assertEquals("unnamed", slug("   "))
        assertEquals("unnamed", slug("---"))
    }

    @Test
    fun slugIsCappedSoFileNamesStayShort() {
        val capped = slug("a-".repeat(40) + "b")

        assertTrue(capped.length <= 48)
        assertFalse(capped.endsWith("-"))
        assertEquals("a-b-c", slug("a-b-c"))
    }

    @Test
    fun metadataFileNamesDeriveFromTheStem() {
        val metadata = metadata()

        assertEquals("catalog-list-maplibre-20231114-221320", metadata.stem)
        assertEquals("catalog-list-maplibre-20231114-221320.png", metadata.fileName)
        assertEquals("catalog-list-maplibre-20231114-221320.json", metadata.metadataFileName)
    }

    @Test
    fun metadataJsonCarriesDeviceAndCaseFields() {
        val json = screenshotMetadataJson(metadata())

        assertTrue(json.startsWith("{\"schemaVersion\":1,"))
        assertTrue(json.contains("\"caseId\":\"catalog-list\""))
        assertTrue(json.contains("\"provider\":\"MapLibre\""))
        assertTrue(json.contains("\"capturedAt\":\"2023-11-14T22:13:20Z\""))
        assertTrue(json.contains("\"sdkInt\":35"))
        assertTrue(json.contains("\"locale\":\"ja-JP\""))
        assertTrue(json.contains("\"densityDpi\":420"))
        assertTrue(json.contains("\"widthPx\":1080"))
        assertTrue(json.contains("\"heightPx\":2400"))
        assertTrue(json.contains("\"gitRevision\":\"abc1234\""))
        assertTrue(json.endsWith("}"))
        assertFalse(json.contains("regression"))
    }

    @Test
    fun metadataJsonEscapesQuotesAndNewlines() {
        val json = screenshotMetadataJson(
            metadata().copy(deviceModel = "Pixel \"8\"\n", provider = "a\\b"),
        )

        assertTrue(json.contains("\"deviceModel\":\"Pixel \\\"8\\\"\\n\""))
        assertTrue(json.contains("\"provider\":\"a\\\\b\""))
    }

    @Test
    fun metadataJsonOmitsMissingRevision() {
        val json = screenshotMetadataJson(metadata().copy(gitRevision = null))

        assertFalse(json.contains("gitRevision"))
    }

    @Test
    fun metadataJsonAppendsRegressionSummary() {
        val json = screenshotMetadataJson(
            metadata(caseId = "hello-map", provider = "openmobilemaps"),
            RegressionResult(RegressionVerdict.CHANGED, 0.25),
        )

        assertTrue(json.contains("\"regression\":{\"verdict\":\"changed\",\"changedRatio\":\"0.250000\"}"))
    }

    @Test
    fun formatRatioAlwaysUsesSixDecimals() {
        assertEquals("0.000000", formatRatio(0.0))
        assertEquals("0.000123", formatRatio(0.0001234))
        assertEquals("1.000000", formatRatio(1.0))
    }

    @Test
    fun identicalFramesMatch() {
        val frame = IntArray(8) { 0xFF336699.toInt() }

        val result = compareScreenshotPixels(frame, frame.copyOf())

        assertEquals(RegressionVerdict.MATCH, result.verdict)
        assertEquals(0.0, result.changedRatio, 0.0)
    }

    @Test
    fun smallColorDriftIsIgnored() {
        val baseline = IntArray(4) { 0xFF000000.toInt() }
        val current = baseline.copyOf().also { it[2] = 0xFF030000.toInt() }

        val result = compareScreenshotPixels(baseline, current, channelTolerance = 8)

        assertEquals(RegressionVerdict.MATCH, result.verdict)
        assertEquals(0.0, result.changedRatio, 0.0)
    }

    @Test
    fun alphaIsNotPartOfTheComparison() {
        val baseline = intArrayOf(0x00FF0000)
        val current = intArrayOf(0xFFFF0000.toInt())

        assertEquals(RegressionVerdict.MATCH, compareScreenshotPixels(baseline, current).verdict)
    }

    @Test
    fun visiblePixelChangesAboveTheToleranceAreReported() {
        val baseline = IntArray(100) { 0xFF000000.toInt() }
        val current = baseline.copyOf().also { frame ->
            repeat(5) { frame[it] = 0xFF336699.toInt() }
        }

        val result = compareScreenshotPixels(baseline, current)

        assertEquals(RegressionVerdict.CHANGED, result.verdict)
        assertEquals(0.05, result.changedRatio, 1e-9)
    }

    @Test
    fun changedRatioExactlyAtTheLimitStillMatches() {
        val baseline = IntArray(1_000)
        val current = baseline.copyOf().also { frame ->
            frame[0] = 0xFF00FF00.toInt()
            frame[1] = 0xFF00FF00.toInt()
        }

        val result = compareScreenshotPixels(baseline, current, maxChangedRatio = 0.002)

        assertEquals(RegressionVerdict.MATCH, result.verdict)
        assertEquals(0.002, result.changedRatio, 1e-9)
    }

    @Test
    fun differentFrameSizesAreASizeMismatch() {
        val result = compareScreenshotPixels(IntArray(4), IntArray(9))

        assertEquals(RegressionVerdict.SIZE_MISMATCH, result.verdict)
        assertEquals(1.0, result.changedRatio, 0.0)
    }

    @Test
    fun emptyFramesAreTreatedAsEqual() {
        val result = compareScreenshotPixels(IntArray(0), IntArray(0))

        assertEquals(RegressionVerdict.MATCH, result.verdict)
        assertEquals(0.0, result.changedRatio, 0.0)
    }

    private fun metadata(
        caseId: String = "catalog-list",
        provider: String = "MapLibre",
    ) = ScreenshotMetadata(
        caseId = caseId,
        provider = provider,
        capturedAtMillis = 1_700_000_000_000L,
        deviceModel = "Pixel 8",
        sdkInt = 35,
        localeTag = "ja-JP",
        densityDpi = 420,
        widthPx = 1080,
        heightPx = 2400,
        gitRevision = "abc1234",
    )
}
