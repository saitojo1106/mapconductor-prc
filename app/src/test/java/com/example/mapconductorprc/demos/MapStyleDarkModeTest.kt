package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStyleDarkModeTest {

    @Test
    fun systemModeFollowsOsDarkTheme() {
        assertTrue(resolveEffectiveDark(MapStyleThemeMode.SYSTEM, systemInDarkTheme = true))
        assertFalse(resolveEffectiveDark(MapStyleThemeMode.SYSTEM, systemInDarkTheme = false))
    }

    @Test
    fun lightAndDarkModesIgnoreOsSetting() {
        assertFalse(resolveEffectiveDark(MapStyleThemeMode.LIGHT, systemInDarkTheme = true))
        assertTrue(resolveEffectiveDark(MapStyleThemeMode.DARK, systemInDarkTheme = false))
    }

    @Test
    fun mapLibreCatalogContainsAllPresetsPlusCustomDark() {
        assertEquals(
            setOf(
                "demo",
                "maptiler-toner-ja",
                "maptiler-toner-en",
                "osm-bright",
                "osm-bright-en",
                "osm-bright-ja",
                "maptiler-basic-en",
                "openmaptiles",
                "maptiler-basic-ja",
                "custom-carto-dark-matter",
            ),
            MAPLIBRE_STYLE_ENTRIES.map { it.design.id }.toSet(),
        )
        assertTrue(MAPLIBRE_STYLE_ENTRIES.single { it.custom }.design.styleJsonURL.startsWith("https://"))
    }

    @Test
    fun openMobileMapsCatalogContainsAllPresetsPlusCustomDark() {
        assertEquals(
            setOf("osm", "osm-japan", "opentopomap", "custom-carto-dark-all"),
            OPENMOBILEMAPS_STYLE_ENTRIES.map { it.design.id }.toSet(),
        )
        val custom = OPENMOBILEMAPS_STYLE_ENTRIES.single { it.custom }
        // Open Mobile Maps 側は {z}/{x}/{y} のみ置換されるため、サブドメインは固定する
        assertEquals("https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png", custom.design.tileUrlTemplate)
        assertFalse(custom.design.tileUrlTemplate.contains("{s}"))
    }

    @Test
    fun themeEntriesPickDarkCustomOrLightDefault() {
        assertEquals("custom-carto-dark-matter", mapLibreEntryForTheme(dark = true).design.id)
        assertEquals("custom-carto-dark-all", openMobileMapsEntryForTheme(dark = true).design.id)
        assertEquals("osm-bright-ja", mapLibreEntryForTheme(dark = false).design.id)
        assertEquals("osm-japan", openMobileMapsEntryForTheme(dark = false).design.id)
    }

    @Test
    fun tagFilterSeparatesLightMonoAndDark() {
        assertTrue(filterMapLibreEntries(MapStyleTag.DARK).all { it.tag == MapStyleTag.DARK })
        assertEquals(1, filterMapLibreEntries(MapStyleTag.DARK).size)
        assertTrue(filterOpenMobileMapsEntries(MapStyleTag.DARK).all { it.tag == MapStyleTag.DARK })
        assertTrue(filterMapLibreEntries(MapStyleTag.LIGHT).none { it.tag == MapStyleTag.DARK })
        assertEquals(MAPLIBRE_STYLE_ENTRIES.size, filterMapLibreEntries(null).size)
    }

    @Test
    fun overlayPaletteDiffersBetweenLightAndDark() {
        val light = overlayPalette(dark = false)
        val dark = overlayPalette(dark = true)

        assertNotEquals(light.markerFill, dark.markerFill)
        assertNotEquals(light.polyline, dark.polyline)
        assertNotEquals(light.polygonStroke, dark.polygonStroke)
    }

    @Test
    fun entryIdsAreUniqueWithinEachProvider() {
        assertEquals(
            MAPLIBRE_STYLE_ENTRIES.size,
            MAPLIBRE_STYLE_ENTRIES.map { it.key }.toSet().size,
        )
        assertEquals(
            OPENMOBILEMAPS_STYLE_ENTRIES.size,
            OPENMOBILEMAPS_STYLE_ENTRIES.map { it.key }.toSet().size,
        )
    }
}
