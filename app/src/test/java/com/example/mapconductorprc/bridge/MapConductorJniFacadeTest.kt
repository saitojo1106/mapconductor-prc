package com.example.mapconductorprc.bridge

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoRectBounds
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapConductorJniFacadeTest {

    // 東京駅 / 神田駅 / 秋葉原駅。JNI 境界では [lat, lon, ...] のフラット配列で渡す。
    private val tokyoStation = doubleArrayOf(35.6812, 139.7671)
    private val kandaStation = doubleArrayOf(35.6918, 139.7709)
    private val akihabaraStation = doubleArrayOf(35.6984, 139.7731)

    @Test
    fun distanceBetweenTokyoAndKandaIsAboutOnePointTwoKilometers() {
        val distance = MapConductorJniFacade.distanceMeters(
            kandaStation[0],
            kandaStation[1],
            tokyoStation[0],
            tokyoStation[1],
        )

        assertEquals(1_228.0, distance, 15.0)
    }

    @Test
    fun distanceIsSymmetricAndZeroForSamePoint() {
        val forward = MapConductorJniFacade.distanceMeters(35.6812, 139.7671, 35.6918, 139.7709)
        val backward = MapConductorJniFacade.distanceMeters(35.6918, 139.7709, 35.6812, 139.7671)
        val same = MapConductorJniFacade.distanceMeters(35.6812, 139.7671, 35.6812, 139.7671)

        assertEquals(forward, backward, 1e-9)
        assertEquals(0.0, same, 1e-9)
    }

    @Test
    fun distanceReturnsNaNForNonFiniteInput() {
        assertTrue(MapConductorJniFacade.distanceMeters(Double.NaN, 139.7, 35.6, 139.7).isNaN())
        assertTrue(MapConductorJniFacade.distanceMeters(35.6, 139.7, Double.POSITIVE_INFINITY, 139.7).isNaN())
    }

    @Test
    fun pathLengthSumsEverySegment() {
        val coordinates = tokyoStation + kandaStation + akihabaraStation
        val expected =
            MapConductorJniFacade.distanceMeters(35.6812, 139.7671, 35.6918, 139.7709) +
                MapConductorJniFacade.distanceMeters(35.6918, 139.7709, 35.6984, 139.7731)

        assertEquals(expected, MapConductorJniFacade.pathLengthMeters(coordinates), 1e-9)
    }

    @Test
    fun pathLengthIsZeroForSingleCoordinate() {
        assertEquals(0.0, MapConductorJniFacade.pathLengthMeters(tokyoStation), 1e-9)
    }

    @Test
    fun boundsAreReturnedAsSouthWestNorthEast() {
        val bounds = MapConductorJniFacade.boundsOf(
            tokyoStation + kandaStation + akihabaraStation,
        )

        assertArrayEquals(
            doubleArrayOf(35.6812, 139.7671, 35.6984, 139.7731),
            bounds,
            1e-9,
        )
    }

    @Test
    fun boundsIgnoreNonFiniteCoordinates() {
        val bounds = MapConductorJniFacade.boundsOf(
            doubleArrayOf(Double.NaN, 139.0, 35.5, 139.5, 35.7, 139.9),
        )

        assertArrayEquals(doubleArrayOf(35.5, 139.5, 35.7, 139.9), bounds, 1e-9)
    }

    @Test
    fun boundsOfEmptyInputIsEmptyArray() {
        assertEquals(0, MapConductorJniFacade.boundsOf(DoubleArray(0)).size)
    }

    @Test
    fun boundsCenterMatchesMapConductorModelCenter() {
        val coordinates = tokyoStation + kandaStation + akihabaraStation
        val center = MapConductorJniFacade.boundsCenter(coordinates)
        val expected = GeoRectBounds(
            GeoPoint(35.6812, 139.7671),
            GeoPoint(35.6984, 139.7731),
        ).center!!

        assertEquals(expected.latitude, center[0], 1e-9)
        assertEquals(expected.longitude, center[1], 1e-9)
    }

    @Test
    fun boundsCenterIsNaNForEmptyInput() {
        val center = MapConductorJniFacade.boundsCenter(DoubleArray(0))

        assertTrue(center[0].isNaN())
        assertTrue(center[1].isNaN())
    }

    @Test
    fun containsPointMatchesMapConductorGeoRectBounds() {
        val southWest = GeoPoint(35.68, 139.76)
        val northEast = GeoPoint(35.70, 139.78)
        val point = GeoPoint(35.69, 139.77)
        val expected = GeoRectBounds(southWest, northEast).contains(point)

        assertTrue(
            MapConductorJniFacade.containsPoint(35.68, 139.76, 35.70, 139.78, 35.69, 139.77),
        )
        assertEquals(
            expected,
            MapConductorJniFacade.containsPoint(35.68, 139.76, 35.70, 139.78, 35.69, 139.77),
        )
        assertFalse(
            MapConductorJniFacade.containsPoint(35.68, 139.76, 35.70, 139.78, 35.71, 139.77),
        )
    }

    @Test
    fun gridCoordinatesAreRowMajorAndIncludeBothCorners() {
        val grid = MapConductorJniFacade.gridCoordinates(
            south = 35.0,
            west = 139.0,
            north = 36.0,
            east = 140.0,
            rows = 3,
            columns = 2,
        )

        assertEquals(3 * 2 * 2, grid.size)
        assertEquals(35.0, grid[0], 1e-9)
        assertEquals(139.0, grid[1], 1e-9)
        assertEquals(36.0, grid[grid.size - 2], 1e-9)
        assertEquals(140.0, grid[grid.size - 1], 1e-9)
        // 行優先: 同じ行の 2 点目は東端。
        assertEquals(140.0, grid[3], 1e-9)
    }

    @Test
    fun gridCoordinatesClampRowsAndColumnsToAtLeastOne() {
        val grid = MapConductorJniFacade.gridCoordinates(35.0, 139.0, 36.0, 140.0, 0, 0)

        assertArrayEquals(doubleArrayOf(35.0, 139.0), grid, 1e-9)
    }

    @Test
    fun gridCoordinatesRejectNonFiniteBounds() {
        assertEquals(
            0,
            MapConductorJniFacade.gridCoordinates(
                Double.NaN,
                139.0,
                36.0,
                140.0,
                2,
                2,
            ).size,
        )
    }

    @Test
    fun coordinatesFromJsonParsesObjectsWithLatitudeAndLongitude() {
        val json = """
            [
              {"latitude":35.6812,"longitude":139.7671},
              {"latitude":35.6918,"longitude":139.7709}
            ]
        """.trimIndent()

        assertArrayEquals(tokyoStation + kandaStation, MapConductorJniFacade.coordinatesFromJson(json), 1e-9)
    }

    @Test
    fun coordinatesFromJsonAcceptsShortKeysAndPairs() {
        val shortKeys = MapConductorJniFacade.coordinatesFromJson(
            """[{"lat":35.6812,"lng":139.7671}]""",
        )
        val pairs = MapConductorJniFacade.coordinatesFromJson("""[[35.6812,139.7671]]""")

        assertArrayEquals(tokyoStation, shortKeys, 1e-9)
        assertArrayEquals(tokyoStation, pairs, 1e-9)
    }

    @Test
    fun coordinatesFromJsonReturnsEmptyArrayForMalformedInput() {
        assertEquals(0, MapConductorJniFacade.coordinatesFromJson("").size)
        assertEquals(0, MapConductorJniFacade.coordinatesFromJson("not json").size)
        assertEquals(0, MapConductorJniFacade.coordinatesFromJson("""[{"latitude":"x"}]""").size)
    }

    @Test
    fun coordinatesFromJsonRejectsOutOfRangePairs() {
        val json = """[[91.0,139.0],[35.0,181.0],[-90.0,180.0],[35.0,139.0]]"""

        assertArrayEquals(
            doubleArrayOf(-90.0, 180.0, 35.0, 139.0),
            MapConductorJniFacade.coordinatesFromJson(json),
            1e-9,
        )
    }

    @Test
    fun coordinatesJsonRoundTripsThroughFlattenedArray() {
        val coordinates = tokyoStation + kandaStation
        val json = MapConductorJniFacade.coordinatesToJson(coordinates)

        assertArrayEquals(coordinates, MapConductorJniFacade.coordinatesFromJson(json), 1e-9)
    }

    @Test
    fun markersJsonBuildsOnePayloadPerCoordinate() {
        val json = MapConductorJniFacade.markersJson(tokyoStation + kandaStation, "spot")

        assertTrue(json.startsWith("[{"))
        assertTrue(json.endsWith("}]"))
        assertEquals(2, "\\\"id\\\":".toRegex().findAll(json).count())
        assertTrue(json.contains("\"id\":\"marker-0\""))
        assertTrue(json.contains("\"title\":\"spot 1\""))
        assertTrue(json.contains("\"latitude\":35.6812"))
    }

    @Test
    fun markersJsonEscapesTitlePrefix() {
        val json = MapConductorJniFacade.markersJson(tokyoStation, "a\"b\\c")

        assertTrue(json.contains("\"title\":\"a\\\"b\\\\c 0\""))
    }

    @Test
    fun markersJsonSkipsInvalidCoordinates() {
        val json = MapConductorJniFacade.markersJson(
            doubleArrayOf(35.0, 139.0, Double.NaN, 139.5, 200.0, 139.5),
            "spot",
        )

        assertEquals(1, "\\\"id\\\":".toRegex().findAll(json).count())
    }

    @Test
    fun summaryJsonReportsCountBoundsCenterAndLength() {
        val json = MapConductorJniFacade.summaryJson(tokyoStation + kandaStation)

        assertTrue(json.contains("\"count\":2"))
        assertTrue(json.contains("\"south\":35.6812"))
        assertTrue(json.contains("\"east\":139.7709"))
        assertTrue(json.contains("\"center\":{"))
        assertFalse(json.contains("\"bounds\":null"))
    }

    @Test
    fun summaryJsonUsesNullBoundsWhenNoValidCoordinateExists() {
        val json = MapConductorJniFacade.summaryJson(DoubleArray(0))

        assertTrue(json.contains("\"count\":0"))
        assertTrue(json.contains("\"bounds\":null"))
        assertTrue(json.contains("\"center\":null"))
    }
}
