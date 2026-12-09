package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotSearchSheetTest {

    private val spots = listOf(
        Spot(
            id = "cafe-a",
            name = "Blue Bottle 清澄白河",
            category = SpotCategory.CAFE,
            position = GeoPoint(35.6817, 139.7996),
            description = "倉庫を改装したロースタリー",
            tags = listOf("清澄白河", "珈琲"),
            rating = 4.2,
        ),
        Spot(
            id = "cafe-b",
            name = "カフェ・ド・ランブル",
            category = SpotCategory.CAFE,
            position = GeoPoint(35.6717, 139.7650),
            description = "銀座の老舗喫茶",
            tags = listOf("銀座", "喫茶店"),
            rating = 4.4,
        ),
        Spot(
            id = "museum-a",
            name = "東京国立博物館",
            category = SpotCategory.MUSEUM,
            position = GeoPoint(35.7188, 139.7765),
            description = "日本最古の博物館",
            tags = listOf("上野", "国宝"),
            rating = 4.6,
        ),
    )

    @Test
    fun demoDataHasTwelveUniqueSpotsAcrossFourCategories() {
        assertEquals(12, SPOT_SEARCH_SPOTS.size)
        assertEquals(12, SPOT_SEARCH_SPOTS.map { it.id }.toSet().size)
        assertEquals(
            SpotCategory.entries.toSet(),
            SPOT_SEARCH_SPOTS.map { it.category }.toSet(),
        )
    }

    @Test
    fun nullCategoryAndBlankQueryReturnsEverything() {
        assertEquals(spots, filterSpots(spots, category = null, query = ""))
        assertEquals(spots, filterSpots(spots, category = null, query = "   "))
    }

    @Test
    fun categoryFilterKeepsOnlyThatCategory() {
        val cafes = filterSpots(spots, category = SpotCategory.CAFE, query = "")

        assertEquals(listOf("cafe-a", "cafe-b"), cafes.map { it.id })
    }

    @Test
    fun queryMatchesNameDescriptionAndTags() {
        assertEquals(listOf("cafe-b"), filterSpots(spots, null, "ランブル").map { it.id })
        assertEquals(listOf("museum-a"), filterSpots(spots, null, "日本最古").map { it.id })
        assertEquals(listOf("cafe-a"), filterSpots(spots, null, "珈琲").map { it.id })
    }

    @Test
    fun queryIsTrimmedAndCaseInsensitive() {
        assertEquals(listOf("cafe-a"), filterSpots(spots, null, "  blue bottle  ").map { it.id })
    }

    @Test
    fun categoryAndQueryAreCombinedWithAnd() {
        val result = filterSpots(spots, SpotCategory.CAFE, "銀座")

        assertEquals(listOf("cafe-b"), result.map { it.id })
        assertTrue(filterSpots(spots, SpotCategory.MUSEUM, "銀座").isEmpty())
    }

    @Test
    fun ensureSpotVisibleKeepsFilterWhenSpotAlreadyMatches() {
        val selection = ensureSpotVisible(spots, SpotCategory.CAFE, "ランブル", "cafe-b")

        assertEquals(SpotFilterSelection(SpotCategory.CAFE, "ランブル"), selection)
    }

    @Test
    fun ensureSpotVisibleSwitchesCategoryWhenFilteredOut() {
        val selection = ensureSpotVisible(spots, SpotCategory.CAFE, "", "museum-a")

        assertEquals(SpotFilterSelection(SpotCategory.MUSEUM, ""), selection)
        assertEquals(
            listOf("museum-a"),
            filterSpots(spots, selection.category, selection.query).map { it.id },
        )
    }

    @Test
    fun ensureSpotVisibleClearsQueryWhenKeywordHidesSpot() {
        val selection = ensureSpotVisible(spots, null, "銀座", "museum-a")

        assertEquals(SpotFilterSelection(null, ""), selection)
        assertTrue(
            filterSpots(spots, selection.category, selection.query).any { it.id == "museum-a" },
        )
    }

    @Test
    fun ensureSpotVisibleUnknownSpotKeepsFilter() {
        val selection = ensureSpotVisible(spots, SpotCategory.CAFE, "銀座", "missing")

        assertEquals(SpotFilterSelection(SpotCategory.CAFE, "銀座"), selection)
    }

    @Test
    fun indexOfSpotFindsVisiblePosition() {
        assertEquals(1, indexOfSpot(spots, "cafe-b"))
        assertEquals(-1, indexOfSpot(spots, "missing"))
    }

    @Test
    fun categoryCountsSumsToTotal() {
        val counts = categoryCounts(SPOT_SEARCH_SPOTS)

        assertEquals(SPOT_SEARCH_SPOTS.size, counts.values.sum())
        assertEquals(4, counts[SpotCategory.CAFE])
        assertEquals(2, counts[SpotCategory.STATION])
    }

    @Test
    fun focusZoomOnlyZoomsInAndNeverZoomsOut() {
        assertEquals(SPOT_FOCUS_ZOOM, focusZoom(12.5), 1e-9)
        assertEquals(SPOT_FOCUS_ZOOM, focusZoom(SPOT_FOCUS_ZOOM), 1e-9)
        assertEquals(17.0, focusZoom(17.0), 1e-9)
    }

    @Test
    fun controllerRevealsMarkerSpotAndReportsNewIndex() {
        val controller = SpotSearchController(spots)
        controller.selectCategory(SpotCategory.CAFE)
        controller.updateQuery("銀座")

        val index = controller.selectFromMap("museum-a")

        assertEquals(SpotCategory.MUSEUM, controller.category)
        assertEquals("", controller.query)
        assertEquals("museum-a", controller.selectedId)
        assertEquals(0, index)
    }

    @Test
    fun controllerClearsSelectionWhenFilterHidesIt() {
        val controller = SpotSearchController(spots)
        controller.select("museum-a")
        controller.selectCategory(SpotCategory.CAFE)

        controller.clearSelectionIfHidden()

        assertNull(controller.selectedSpot)
    }

    @Test
    fun controllerKeepsSelectionWhenItStaysVisible() {
        val controller = SpotSearchController(spots)
        controller.select("cafe-a")
        controller.selectCategory(SpotCategory.CAFE)

        controller.clearSelectionIfHidden()

        assertEquals("cafe-a", controller.selectedSpot?.id)
    }
}
