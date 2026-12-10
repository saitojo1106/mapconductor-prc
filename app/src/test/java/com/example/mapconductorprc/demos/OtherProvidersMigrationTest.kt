package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherProvidersMigrationTest {

    @Test
    fun identicalSnippetsHaveNoDiff() {
        val snippet = canonicalSnippet(OtherMapProvider.MAPLIBRE)
        assertEquals(LineDiff(added = 0, removed = 0), diffLines(snippet, snippet))
    }

    @Test
    fun everyProviderSnippetIsARealDiffFromMapLibre() {
        OtherMapProvider.entries
            .filter { it != OtherMapProvider.MAPLIBRE }
            .forEach { provider ->
                val diff = diffLines(
                    canonicalSnippet(OtherMapProvider.MAPLIBRE),
                    canonicalSnippet(provider),
                )
                assertTrue("${provider.label} should differ", diff.changed >= 3)
                // 状態生成と MapView 呼び出しだけが変わり、content = mapContent は共通のまま
                assertTrue("${provider.label} keeps mapContent", canonicalSnippet(provider).contains("content = mapContent"))
            }
    }

    @Test
    fun mapboxMigrationNeedsTwoDependenciesAndOneCredential() {
        val report = migrationReport(OtherMapProvider.MAPBOX)
        assertEquals(2, report.addedDependencies)
        assertEquals(listOf("MAPBOX_ACCESS_TOKEN"), report.newManifestKeys)
        assertEquals("https://api.mapbox.com/downloads/v2/releases/maven", report.vendorRepository)
        assertFalse(report.sdkNeedsManualSetup)
    }

    @Test
    fun hereNeedsManualSdkAndKeySecretPair() {
        val report = migrationReport(OtherMapProvider.HERE)
        assertTrue(report.sdkNeedsManualSetup)
        assertEquals(1, report.addedDependencies)
        assertEquals(
            listOf("HERE_ACCESS_KEY_ID", "HERE_ACCESS_KEY_SECRET"),
            report.newManifestKeys,
        )
    }

    @Test
    fun longdoRequiresRegisteredPackageNameKey() {
        val report = migrationReport(OtherMapProvider.LONGDO)
        assertEquals(listOf("longdo.map.key"), report.newManifestKeys)
        assertTrue(report.styleReworkHours >= 6.0)
    }

    @Test
    fun estimateGrowsWithScreenCountAndDiffSize() {
        val one = migrationReport(OtherMapProvider.ARCGIS, screens = 1)
        val five = migrationReport(OtherMapProvider.ARCGIS, screens = 5)
        assertTrue(five.estimatedHours > one.estimatedHours)
        assertEquals(
            one.estimatedHours + 4 * (one.perScreen.changed * HOURS_PER_CHANGED_LINE + one.styleReworkHours),
            five.estimatedHours,
            1e-9,
        )
    }

    @Test
    fun mapboxFreeTierBoundaryIs25000Mau() {
        assertEquals(0.0, monthlyCost(OtherMapProvider.MAPBOX, 25_000).usd!!, 1e-9)
        assertEquals(20.0, monthlyCost(OtherMapProvider.MAPBOX, 30_000).usd!!, 1e-9)
        assertEquals(300.0, monthlyCost(OtherMapProvider.MAPBOX, 100_000).usd!!, 1e-9)
    }

    @Test
    fun arcgisFreeTierBoundaryIsTwoMillionTiles() {
        assertEquals(0.0, monthlyCost(OtherMapProvider.ARCGIS, 2_000_000).usd!!, 1e-9)
        assertEquals(75.0, monthlyCost(OtherMapProvider.ARCGIS, 2_500_000).usd!!, 1e-9)
    }

    @Test
    fun googleNativeSdkIsFreeRegardlessOfScale() {
        assertEquals(0.0, monthlyCost(OtherMapProvider.GOOGLE_MAPS, 10_000_000).usd!!, 1e-9)
    }

    @Test
    fun quoteOnlyProvidersDoNotPretendToHaveAPrice() {
        assertNull(monthlyCost(OtherMapProvider.HERE, 1_000_000).usd)
        assertNull(monthlyCost(OtherMapProvider.LONGDO, 1_000_000).usd)
        assertNull(monthlyCost(OtherMapProvider.MAPLIBRE, 1_000_000).usd)
        assertEquals("要見積", monthlyCost(OtherMapProvider.HERE, 1).formatted)
    }

    @Test
    fun adapterAarStaysUnder400Kilobytes() {
        OtherMapProvider.entries.forEach { provider ->
            assertTrue(
                "${provider.label} adapter is ${provider.adapterAarBytes} B",
                provider.adapterAarBytes in 100_000L..400_000L,
            )
        }
    }
}
