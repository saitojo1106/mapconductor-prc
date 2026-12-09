package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PolygonHolesClassifyTest {

    @Test
    fun pointInImperialRingIsInsideImperialPalace() {
        val judgement = classifyPoint(GeoPoint(35.6930, 139.7560), showHoles = true)

        assertEquals(JudgementKind.INSIDE, judgement.kind)
        assertEquals("imperial-palace", judgement.area?.id)
    }

    @Test
    fun pointInImperialPalaceHoleIsInHole() {
        val judgement = classifyPoint(GeoPoint(35.6860, 139.7560), showHoles = true)

        assertEquals(JudgementKind.IN_HOLE, judgement.kind)
        assertEquals("imperial-palace", judgement.area?.id)
    }

    @Test
    fun pointInSecondImperialPalaceHoleIsInHole() {
        val judgement = classifyPoint(GeoPoint(35.6778, 139.7488), showHoles = true)

        assertEquals(JudgementKind.IN_HOLE, judgement.kind)
        assertEquals("imperial-palace", judgement.area?.id)
    }

    @Test
    fun pointInHibiyaHoleIsInHole() {
        val judgement = classifyPoint(GeoPoint(35.6705, 139.7600), showHoles = true)

        assertEquals(JudgementKind.IN_HOLE, judgement.kind)
        assertEquals("hibiya", judgement.area?.id)
    }

    @Test
    fun tokyoStationPointIsInsideMarunouchi() {
        val judgement = classifyPoint(GeoPoint(35.6812, 139.7671), showHoles = true)

        assertEquals(JudgementKind.INSIDE, judgement.kind)
        assertEquals("marunouchi", judgement.area?.id)
    }

    @Test
    fun gapBetweenAreasIsOutside() {
        val judgement = classifyPoint(GeoPoint(35.6930, 139.7720), showHoles = true)

        assertEquals(JudgementKind.OUTSIDE, judgement.kind)
        assertEquals(null, judgement.area)
    }

    @Test
    fun holeCenterIsInsideWhenHolesAreHidden() {
        val judgement = classifyPoint(GeoPoint(35.6860, 139.7560), showHoles = false)

        assertEquals(JudgementKind.INSIDE, judgement.kind)
        assertEquals("imperial-palace", judgement.area?.id)
    }

    @Test
    fun pointOnOuterEdgeIsInside() {
        val imperial = AREAS.first { it.id == "imperial-palace" }

        assertTrue(pointInRing(GeoPoint(35.6950, 139.7560), imperial.outer))
    }
}
