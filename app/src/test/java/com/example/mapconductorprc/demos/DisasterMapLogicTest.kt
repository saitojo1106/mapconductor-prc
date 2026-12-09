package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DisasterMapLogicTest {

    private val tokyoStation = GeoPoint(35.6812, 139.7671)

    @Test
    fun demoDataHasSeventeenUniqueSpotsAcrossFourCategories() {
        assertEquals(17, DISASTER_SPOTS.size)
        assertEquals(17, DISASTER_SPOTS.map { it.id }.toSet().size)
        assertEquals(
            DisasterCategory.entries.toSet(),
            DISASTER_SPOTS.map { it.category }.toSet(),
        )
        val counts = disasterCategoryCounts(DISASTER_SPOTS)
        assertEquals(5, counts[DisasterCategory.SHELTER])
        assertEquals(4, counts[DisasterCategory.WIDE_AREA])
        assertEquals(4, counts[DisasterCategory.AED])
        assertEquals(4, counts[DisasterCategory.STATION])
        DISASTER_SPOTS.forEach { spot ->
            assertTrue("${spot.id} name must not be blank", spot.name.isNotBlank())
            assertTrue("${spot.id} description must not be blank", spot.description.isNotBlank())
        }
    }

    @Test
    fun allSpotsAreInsideTokyoStationImperialPalaceArea() {
        DISASTER_SPOTS.forEach { spot ->
            assertTrue(
                "${spot.id} latitude out of area: ${spot.position.latitude}",
                spot.position.latitude in 35.66..35.72,
            )
            assertTrue(
                "${spot.id} longitude out of area: ${spot.position.longitude}",
                spot.position.longitude in 139.73..139.79,
            )
        }
    }

    @Test
    fun assetJsonMirrorsBuiltinDataset() {
        val asset = File("src/main/assets/tokyo_disaster_spots.json")
        assertTrue("asset must exist: ${asset.absolutePath}", asset.isFile)
        val text = asset.readText()
        assertEquals(17, text.split("\"id\":").size - 1)
        DISASTER_SPOTS.forEach { spot ->
            assertTrue("asset must contain id ${spot.id}", text.contains("\"${spot.id}\""))
            assertTrue("asset must contain name ${spot.name}", text.contains(spot.name))
        }
        DisasterCategory.entries.forEach { category ->
            val expected = DISASTER_SPOTS.count { it.category == category }
            val actual = text.split("\"category\": \"${category.jsonKey}\"").size - 1
            assertEquals("asset count for ${category.jsonKey}", expected, actual)
        }
    }

    @Test
    fun haversineMatchesKnownDistances() {
        assertEquals(
            6_078.2,
            disasterDistanceMeters(tokyoStation, GeoPoint(35.6896, 139.7006)),
            10.0,
        )
        assertEquals(
            111_195.08,
            disasterDistanceMeters(GeoPoint(0.0, 0.0), GeoPoint(1.0, 0.0)),
            5.0,
        )
        assertEquals(0.0, disasterDistanceMeters(tokyoStation, tokyoStation), 1e-6)
    }

    @Test
    fun categoryFromKeyAcceptsJsonKeysCaseInsensitively() {
        assertEquals(DisasterCategory.SHELTER, disasterCategoryFromKey("shelter"))
        assertEquals(DisasterCategory.WIDE_AREA, disasterCategoryFromKey("wide_area"))
        assertEquals(DisasterCategory.AED, disasterCategoryFromKey("AED"))
        assertEquals(DisasterCategory.STATION, disasterCategoryFromKey(" station "))
        assertNull(disasterCategoryFromKey("hospital"))
        assertNull(disasterCategoryFromKey(""))
    }

    @Test
    fun categoryFilterKeepsOnlySelectedCategories() {
        val shelters = filterDisasterSpots(DISASTER_SPOTS, setOf(DisasterCategory.SHELTER))
        assertEquals(5, shelters.size)
        assertTrue(shelters.all { it.category == DisasterCategory.SHELTER })

        val shelterAndAed = filterDisasterSpots(
            DISASTER_SPOTS,
            setOf(DisasterCategory.SHELTER, DisasterCategory.AED),
        )
        assertEquals(9, shelterAndAed.size)

        assertEquals(
            DISASTER_SPOTS,
            filterDisasterSpots(DISASTER_SPOTS, DisasterCategory.entries.toSet()),
        )
        assertTrue(filterDisasterSpots(DISASTER_SPOTS, emptySet()).isEmpty())
        assertEquals(
            DISASTER_SPOTS.size,
            disasterCategoryCounts(DISASTER_SPOTS).values.sum(),
        )
        assertEquals(
            0,
            disasterCategoryCounts(emptyList())[DisasterCategory.SHELTER],
        )
    }

    @Test
    fun nearestFromTokyoStationIsMarunouchiShelter() {
        val result = findNearestShelter(tokyoStation, DISASTER_SPOTS)
        assertNotNull(result)
        assertEquals("shelter-marunouchi-es", result!!.spot.id)
        assertTrue(
            "distance must be near 420m: ${result.distanceMeters}",
            result.distanceMeters in 350.0..500.0,
        )
        assertEquals(
            disasterWalkingMinutes(result.distanceMeters),
            result.walkingMinutes,
        )
        assertEquals(listOf(tokyoStation, result.spot.position), result.routePoints)
        assertEquals(tokyoStation, result.origin)
    }

    @Test
    fun nearestSearchIncludesWideAreaEvacuationSites() {
        val hibiya = DisasterOriginPreset.HIBIYA_PARK_SOUTH.position
        val result = findNearestShelter(hibiya, DISASTER_SPOTS)
        assertNotNull(result)
        assertEquals("wide-hibiya-park", result!!.spot.id)
        assertEquals(DisasterCategory.WIDE_AREA, result.spot.category)

        val tokyoStationOnly = findNearestShelter(
            tokyoStation,
            DISASTER_SPOTS,
            categories = setOf(DisasterCategory.STATION),
        )
        assertNotNull(tokyoStationOnly)
        assertEquals("station-tokyo", tokyoStationOnly!!.spot.id)
        assertEquals(0.0, tokyoStationOnly.distanceMeters, 1e-6)
        assertEquals("現在地付近", formatDisasterWalkingTime(tokyoStationOnly.walkingMinutes))
    }

    @Test
    fun nearestReturnsNullWhenNoCandidateExists() {
        assertNull(findNearestShelter(tokyoStation, emptyList()))
        assertNull(
            findNearestShelter(
                tokyoStation,
                DISASTER_SPOTS,
                categories = emptySet(),
            ),
        )
        val aedOnly = DISASTER_SPOTS.filter { it.category == DisasterCategory.AED }
        assertNull(findNearestShelter(tokyoStation, aedOnly))
    }

    @Test
    fun rankingIsSortedLimitedAndStartsWithNearest() {
        val ranking = rankNearestShelters(tokyoStation, DISASTER_SPOTS, limit = 3)
        assertEquals(3, ranking.size)
        assertEquals("shelter-marunouchi-es", ranking.first().spot.id)
        assertEquals(
            findNearestShelter(tokyoStation, DISASTER_SPOTS)?.spot?.id,
            ranking.first().spot.id,
        )
        val distances = ranking.map { it.distanceMeters }
        assertEquals(distances.sorted(), distances)
        assertTrue(ranking.all { it.spot.category in DISASTER_EVACUATION_CATEGORIES })

        assertTrue(rankNearestShelters(tokyoStation, DISASTER_SPOTS, limit = 0).isEmpty())
        assertEquals(
            9,
            rankNearestShelters(tokyoStation, DISASTER_SPOTS, limit = 100).size,
        )
    }

    @Test
    fun nearestBreaksTiesByListOrder() {
        val origin = GeoPoint(0.0, 0.0)
        val east = DisasterSpot(
            id = "east",
            name = "East",
            category = DisasterCategory.SHELTER,
            position = GeoPoint(0.0, 0.001),
            description = "east",
            address = "east",
        )
        val west = east.copy(id = "west", name = "West", position = GeoPoint(0.0, -0.001))
        assertEquals(
            "east",
            findNearestShelter(origin, listOf(east, west))?.spot?.id,
        )
        assertEquals(
            "west",
            findNearestShelter(origin, listOf(west, east))?.spot?.id,
        )
    }

    @Test
    fun walkingMinutesCeilAndFormatting() {
        assertEquals(0, disasterWalkingMinutes(0.0))
        assertEquals(0, disasterWalkingMinutes(-5.0))
        assertEquals(1, disasterWalkingMinutes(79.0))
        assertEquals(1, disasterWalkingMinutes(80.0))
        assertEquals(2, disasterWalkingMinutes(81.0))
        assertEquals(10, disasterWalkingMinutes(800.0))
        assertEquals(
            5,
            disasterWalkingMinutes(500.0, speedMetersPerMinute = 100.0),
        )

        assertEquals("412 m", formatDisasterDistance(412.3))
        assertEquals("999 m", formatDisasterDistance(999.4))
        assertEquals("6.14 km", formatDisasterDistance(6_141.5))
        assertEquals("現在地付近", formatDisasterWalkingTime(0))
        assertEquals("徒歩約1分", formatDisasterWalkingTime(1))
        assertEquals("徒歩約12分", formatDisasterWalkingTime(12))

        val result = findNearestShelter(tokyoStation, DISASTER_SPOTS)!!
        val summary = disasterRouteSummary(result)
        assertTrue(summary.startsWith("丸の内小学校（避難所）まで "))
        assertTrue(summary.contains(" m / 徒歩約"))
    }

    @Test
    fun boundsContainEverySpotAndOriginPreset() {
        assertNull(disasterBounds(emptyList()))
        val points = DISASTER_SPOTS.map { it.position } +
            DisasterOriginPreset.entries.map { it.position }
        val bounds = disasterBounds(points)
        assertNotNull(bounds)
        points.forEach { point -> assertTrue(bounds!!.contains(point)) }
        assertFalse(bounds!!.isEmpty)
    }

    @Test
    fun originPresetsAreDistinctPointsInsideTheArea() {
        assertEquals(3, DisasterOriginPreset.entries.size)
        assertEquals(
            3,
            DisasterOriginPreset.entries.map { it.position }.toSet().size,
        )
        DisasterOriginPreset.entries.forEach { preset ->
            assertTrue(preset.label.isNotBlank())
            assertTrue(preset.position.latitude in 35.66..35.70)
            assertTrue(preset.position.longitude in 139.73..139.78)
        }
        assertEquals(tokyoStation, DisasterOriginPreset.TOKYO_STATION.position)
    }

    private fun assertFalse(value: Boolean) {
        assertTrue(!value)
    }
}
