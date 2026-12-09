package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OsrmRouteParserTest {

    private val tokyo = LatLon(35.681236, 139.767125)
    private val shibuya = LatLon(35.658034, 139.701636)

    private val successBody = """
        {
          "code": "Ok",
          "waypoints": [
            {"location": [139.767125, 35.681236]},
            {"location": [139.701636, 35.658034]}
          ],
          "routes": [
            {
              "geometry": {
                "type": "LineString",
                "coordinates": [
                  [139.767125, 35.681236],
                  [139.750000, 35.670000],
                  [139.701636, 35.658034]
                ]
              },
              "distance": 8234.5,
              "duration": 1020.8
            }
          ]
        }
    """.trimIndent()

    @Test
    fun urlUsesLonLatOrderAndGeoJsonOverview() {
        assertEquals(
            "https://router.project-osrm.org/route/v1/driving/" +
                "139.767125,35.681236;139.701636,35.658034" +
                "?overview=full&geometries=geojson&alternatives=false&steps=false",
            buildOsrmRouteUrl(tokyo, shibuya),
        )
    }

    @Test
    fun parsesSuccessfulRoute() {
        val result = parseOsrmRouteResponse(successBody)

        assertTrue(result is OsrmParseResult.Success)
        val route = (result as OsrmParseResult.Success).route
        assertEquals(3, route.points.size)
        assertEquals(8234.5, route.distanceMeters, 1e-9)
        assertEquals(1020.8, route.durationSeconds, 1e-9)
    }

    @Test
    fun parsedCoordinatesAreLatLonNotLonLat() {
        val result = parseOsrmRouteResponse(successBody) as OsrmParseResult.Success

        val first = result.route.points.first()
        assertEquals(35.681236, first.latitude, 1e-9)
        assertEquals(139.767125, first.longitude, 1e-9)
        val last = result.route.points.last()
        assertEquals(35.658034, last.latitude, 1e-9)
        assertEquals(139.701636, last.longitude, 1e-9)
    }

    @Test
    fun convertsRouteToGeoPoints() {
        val route = (parseOsrmRouteResponse(successBody) as OsrmParseResult.Success).route

        val geoPoints = route.toGeoPoints()

        assertEquals(3, geoPoints.size)
        assertEquals(35.681236, geoPoints.first().latitude, 1e-9)
        assertEquals(139.701636, geoPoints.last().longitude, 1e-9)
    }

    @Test
    fun noRouteCodeBecomesFailure() {
        val result = parseOsrmRouteResponse(
            """{"code":"NoRoute","message":"Impossible route between points"}""",
        )

        assertTrue(result is OsrmParseResult.Failure)
        val failure = result as OsrmParseResult.Failure
        assertEquals("NoRoute", failure.code)
        assertEquals("Impossible route between points", failure.message)
    }

    @Test
    fun malformedJsonBecomesInvalidResponse() {
        val result = parseOsrmRouteResponse("this is not json")

        assertTrue(result is OsrmParseResult.Failure)
        assertEquals(
            "InvalidResponse",
            (result as OsrmParseResult.Failure).code,
        )
    }

    @Test
    fun emptyRoutesBecomesNoRoute() {
        val result = parseOsrmRouteResponse("""{"code":"Ok","routes":[]}""")

        assertTrue(result is OsrmParseResult.Failure)
        assertEquals("NoRoute", (result as OsrmParseResult.Failure).code)
    }

    @Test
    fun geometryWithLessThanTwoPointsBecomesFailure() {
        val body = """
            {
              "code": "Ok",
              "routes": [
                {
                  "geometry": {"type": "LineString", "coordinates": [[139.76, 35.68]]},
                  "distance": 0,
                  "duration": 0
                }
              ]
            }
        """.trimIndent()

        val result = parseOsrmRouteResponse(body)

        assertTrue(result is OsrmParseResult.Failure)
        assertEquals("InvalidGeometry", (result as OsrmParseResult.Failure).code)
    }

    @Test
    fun skippedInvalidCoordinatesStillParse() {
        val body = """
            {
              "code": "Ok",
              "routes": [
                {
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [[139.76, 35.68], ["broken"], [139.70, 35.65]]
                  },
                  "distance": 100.0,
                  "duration": 60.0
                }
              ]
            }
        """.trimIndent()

        val result = parseOsrmRouteResponse(body) as OsrmParseResult.Success

        assertEquals(2, result.route.points.size)
    }

    @Test
    fun formatRouteDistanceSwitchesUnits() {
        assertEquals("850 m", formatRouteDistance(850.0))
        assertEquals("1.2 km", formatRouteDistance(1234.5))
        assertEquals("12.3 km", formatRouteDistance(12_345.0))
    }

    @Test
    fun formatRouteDurationHandlesSecondsMinutesAndHours() {
        assertEquals("0秒", formatRouteDuration(0.0))
        assertEquals("45秒", formatRouteDuration(45.0))
        assertEquals("3分", formatRouteDuration(150.0))
        assertEquals("40分", formatRouteDuration(2400.0))
        assertEquals("1時間", formatRouteDuration(3600.0))
        assertEquals("2時間2分", formatRouteDuration(7320.0))
    }

    @Test
    fun fallbackRouteInterpolatesEndpointsAndEstimatesDistance() {
        val route = fallbackRoute(tokyo, shibuya)

        assertEquals(13, route.points.size)
        assertEquals(tokyo.latitude, route.points.first().latitude, 1e-9)
        assertEquals(tokyo.longitude, route.points.first().longitude, 1e-9)
        assertEquals(shibuya.latitude, route.points.last().latitude, 1e-9)
        assertEquals(shibuya.longitude, route.points.last().longitude, 1e-9)

        val straight = haversineMeters(tokyo, shibuya)
        assertEquals(straight * FALLBACK_ROAD_FACTOR, route.distanceMeters, 1e-6)
        assertEquals(
            route.distanceMeters / FALLBACK_SPEED_METERS_PER_SECOND,
            route.durationSeconds,
            1e-9,
        )
        assertTrue(route.distanceMeters > straight)
    }

    @Test
    fun fallbackRouteHandlesIdenticalPoints() {
        val route = fallbackRoute(tokyo, tokyo)

        assertEquals(0.0, route.distanceMeters, 1e-9)
        assertEquals(0.0, route.durationSeconds, 1e-9)
        assertEquals(13, route.points.size)
    }
}
