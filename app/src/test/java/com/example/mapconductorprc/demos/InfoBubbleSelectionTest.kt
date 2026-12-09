package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Test

class InfoBubbleSelectionTest {

    @Test
    fun singleModeReplacesSelection() {
        assertEquals(
            listOf("kanda"),
            toggleBubbleSelection(listOf("tokyo"), "kanda", BubbleDisplayMode.SINGLE),
        )
    }

    @Test
    fun singleModeTappingSelectedMarkerClosesIt() {
        assertEquals(
            emptyList<String>(),
            toggleBubbleSelection(listOf("tokyo"), "tokyo", BubbleDisplayMode.SINGLE),
        )
    }

    @Test
    fun multipleModeAccumulatesInTapOrder() {
        val first = toggleBubbleSelection(emptyList(), "tokyo", BubbleDisplayMode.MULTIPLE)
        val second = toggleBubbleSelection(first, "kanda", BubbleDisplayMode.MULTIPLE)

        assertEquals(listOf("tokyo", "kanda"), second)
    }

    @Test
    fun multipleModeTappingSelectedMarkerRemovesOnlyIt() {
        assertEquals(
            listOf("tokyo", "akihabara"),
            toggleBubbleSelection(listOf("tokyo", "kanda", "akihabara"), "kanda", BubbleDisplayMode.MULTIPLE),
        )
    }

    @Test
    fun reduceToSingleKeepsLastTapped() {
        assertEquals(listOf("kanda"), reduceToSingle(listOf("tokyo", "kanda")))
        assertEquals(emptyList<String>(), reduceToSingle(emptyList()))
    }

    @Test
    fun placesHaveUniqueIds() {
        val ids = BUBBLE_PLACES.map { it.id }

        assertEquals(ids.size, ids.toSet().size)
    }
}
