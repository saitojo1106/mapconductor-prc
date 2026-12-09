package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderComparisonLogicTest {

    @Test
    fun formatsBinaryByteSizes() {
        assertEquals("0 B", formatComparisonBytes(0L))
        assertEquals("512 B", formatComparisonBytes(512L))
        assertEquals("1.0 KiB", formatComparisonBytes(1024L))
        assertEquals("187.4 MiB", formatComparisonBytes(196_483_295L))
        assertEquals("46.3 MiB", formatComparisonBytes(48_562_844L))
    }

    @Test
    fun footprintsMatchMeasuredAarSizes() {
        val maplibre = footprintFor(MapProvider.MAPLIBRE)
        assertEquals(250_360L, maplibre.adapterAarBytes)
        assertEquals(196_007_799L, maplibre.sdkAarBytes)
        assertEquals(225_136L, maplibre.transitiveArtifactBytes)
        assertEquals(196_483_295L, maplibre.artifactBytes)
        assertEquals(765_031L, maplibre.sdkClassesJarBytes)

        val openMobileMaps = footprintFor(MapProvider.OPEN_MOBILE_MAPS)
        assertEquals(168_518L, openMobileMaps.adapterAarBytes)
        assertEquals(126_759_436L, openMobileMaps.sdkAarBytes)
        assertEquals(18_262L, openMobileMaps.transitiveArtifactBytes)
        assertEquals(126_946_216L, openMobileMaps.artifactBytes)
        assertEquals(929_268L, openMobileMaps.sdkClassesJarBytes)
    }

    @Test
    fun nativeTotalsMatchTheExtractedSoFiles() {
        assertEquals(48_562_844L, footprintFor(MapProvider.MAPLIBRE).nativeBytes)
        assertEquals(32_337_812L, footprintFor(MapProvider.OPEN_MOBILE_MAPS).nativeBytes)
        assertEquals(16_225_032L, nativeSizeDeltaBytes())
        assertEquals(33.41, nativeSavingsPercent(), 0.01)
    }

    @Test
    fun nativeBreakdownMatchesEachAbi() {
        assertEquals(4, abiFootprints.size)
        val arm64 = abiFootprintFor("arm64-v8a")
        assertEquals(12_742_752L, arm64.bytesFor(MapProvider.MAPLIBRE))
        assertEquals(8_493_224L, arm64.bytesFor(MapProvider.OPEN_MOBILE_MAPS))
        assertEquals(33.35, arm64.savingsPercent(), 0.01)

        val armeabi = abiFootprintFor("armeabi-v7a")
        assertEquals(9_406_240L, armeabi.bytesFor(MapProvider.MAPLIBRE))
        assertEquals(6_253_380L, armeabi.bytesFor(MapProvider.OPEN_MOBILE_MAPS))
    }

    @Test
    fun maplibreArchiveIsAboutOnePointFiveTimesLarger() {
        assertEquals(MapProvider.OPEN_MOBILE_MAPS, smallerFootprintProvider())
        assertEquals(1.5478, artifactSizeRatio(), 0.001)
        assertEquals(35.39, artifactSizeDifferencePercent(), 0.01)
    }

    @Test
    fun capabilityDeclarationsMatchTheProviderAars() {
        assertEquals(17, capabilityRows().size)
        assertEquals(0, declaredCapabilityCount(MapProvider.MAPLIBRE))
        assertEquals(8, declaredCapabilityCount(MapProvider.OPEN_MOBILE_MAPS))

        assertEquals(
            CapabilityStatus.APPROXIMATED,
            capabilityRowFor("CameraTilt").openMobileMaps,
        )
        assertEquals(
            CapabilityStatus.UNSUPPORTED,
            capabilityRowFor("GestureTilt").openMobileMaps,
        )
        assertEquals(
            CapabilityStatus.SUPPORTED,
            capabilityRowFor("PolygonHoles").openMobileMaps,
        )
        assertEquals(
            CapabilityStatus.UNDECLARED,
            capabilityRowFor("PolygonHoles").maplibre,
        )
    }

    @Test
    fun differencesOnlyHidesRowsUndeclaredOnBothSides() {
        val differences = capabilityRows(differencesOnly = true)
        assertEquals(8, differences.size)
        assertTrue(differences.any { it.capability == "CameraTilt" })
        assertTrue(differences.none { it.capability == "Marker" })
    }

    @Test
    fun recommendationsFollowTheSelectedUseCase() {
        assertEquals(
            MapProvider.OPEN_MOBILE_MAPS,
            recommendationFor(ComparisonUseCase.LIGHTWEIGHT_APK).provider,
        )
        assertEquals(
            MapProvider.MAPLIBRE,
            recommendationFor(ComparisonUseCase.NATIVE_3D_TILT).provider,
        )
        assertEquals(
            MapProvider.MAPLIBRE,
            recommendationFor(ComparisonUseCase.CUSTOM_MAP_STYLE).provider,
        )
        assertEquals(
            MapProvider.OPEN_MOBILE_MAPS,
            recommendationFor(ComparisonUseCase.CAPABILITY_API).provider,
        )
        assertEquals(
            MapProvider.MAPLIBRE,
            recommendationFor(ComparisonUseCase.OFFLINE_CACHE).provider,
        )
    }

    @Test
    fun providerProfilesCarryMeasuredVersionsAndLicenses() {
        val maplibre = profileFor(MapProvider.MAPLIBRE)
        assertEquals("13.4.1", maplibre.sdkVersion)
        assertEquals("BSD-2-Clause", maplibre.license)
        assertEquals("libmaplibre.so", maplibre.nativeLibraryNames.single())

        val openMobileMaps = profileFor(MapProvider.OPEN_MOBILE_MAPS)
        assertEquals("4.0.0", openMobileMaps.sdkVersion)
        assertEquals("MPL-2.0", openMobileMaps.license)
        assertEquals(listOf("libmapscore.so", "libc++_shared.so"), openMobileMaps.nativeLibraryNames)
    }
}
