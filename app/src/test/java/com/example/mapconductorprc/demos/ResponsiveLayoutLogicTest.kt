package com.example.mapconductorprc.demos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveLayoutLogicTest {

    @Test
    fun compactBelowMediumBreakpoint() {
        assertEquals(WindowSizeClass.COMPACT, windowSizeClassForWidthDp(0))
        assertEquals(WindowSizeClass.COMPACT, windowSizeClassForWidthDp(360))
        assertEquals(WindowSizeClass.COMPACT, windowSizeClassForWidthDp(599))
    }

    @Test
    fun mediumStartsAtSixHundredDpInclusive() {
        assertEquals(WindowSizeClass.MEDIUM, windowSizeClassForWidthDp(600))
        assertEquals(WindowSizeClass.MEDIUM, windowSizeClassForWidthDp(839))
    }

    @Test
    fun expandedStartsAtEightHundredFortyDpInclusive() {
        assertEquals(WindowSizeClass.EXPANDED, windowSizeClassForWidthDp(840))
        assertEquals(WindowSizeClass.EXPANDED, windowSizeClassForWidthDp(1280))
    }

    @Test
    fun negativeWidthIsTreatedAsCompact() {
        assertEquals(WindowSizeClass.COMPACT, windowSizeClassForWidthDp(-1))
        assertEquals(
            ResponsiveLayoutMode.ONE_PANE,
            layoutModeForWidth(-1, forceLargePreview = false),
        )
    }

    @Test
    fun effectiveWidthKeepsActualWidthWhenPreviewIsOff() {
        assertEquals(360, effectiveWidthDp(360, forceLargePreview = false))
        assertEquals(599, effectiveWidthDp(599, forceLargePreview = false))
        assertEquals(1024, effectiveWidthDp(1024, forceLargePreview = false))
    }

    @Test
    fun effectiveWidthLiftsPhoneToMediumBreakpointWhenForced() {
        assertEquals(600, effectiveWidthDp(360, forceLargePreview = true))
        assertEquals(600, effectiveWidthDp(0, forceLargePreview = true))
        // すでに大画面なら、実際の幅をそのまま使う（切り詰めない）
        assertEquals(800, effectiveWidthDp(800, forceLargePreview = true))
        assertEquals(1280, effectiveWidthDp(1280, forceLargePreview = true))
    }

    @Test
    fun largePreviewToggleSwitchesPhoneToTwoPane() {
        assertEquals(
            ResponsiveLayoutMode.ONE_PANE,
            layoutModeForWidth(360, forceLargePreview = false),
        )
        assertEquals(
            ResponsiveLayoutMode.TWO_PANE,
            layoutModeForWidth(360, forceLargePreview = true),
        )
        assertEquals(
            WindowSizeClass.MEDIUM,
            responsiveWindowSizeClass(360, forceLargePreview = true),
        )
        assertEquals(
            WindowSizeClass.COMPACT,
            responsiveWindowSizeClass(360, forceLargePreview = false),
        )
    }

    @Test
    fun twoPaneStartsAtMediumBreakpointWithoutToggle() {
        assertFalse(isTwoPaneLayout(599, forceLargePreview = false))
        assertTrue(isTwoPaneLayout(600, forceLargePreview = false))
        assertTrue(isTwoPaneLayout(840, forceLargePreview = false))
        assertTrue(isTwoPaneLayout(1280, forceLargePreview = false))
    }

    @Test
    fun expandedKeepsActualSizeClassWithToggleOn() {
        assertEquals(
            WindowSizeClass.EXPANDED,
            responsiveWindowSizeClass(1280, forceLargePreview = true),
        )
        assertEquals(
            ResponsiveLayoutMode.TWO_PANE,
            layoutModeForWidth(1280, forceLargePreview = true),
        )
    }

    @Test
    fun isTwoPaneMatchesLayoutModeAcrossSampleWidths() {
        val widths = listOf(0, 320, 411, 599, 600, 700, 839, 840, 1024, 1920)
        for (width in widths) {
            for (forced in listOf(false, true)) {
                assertEquals(
                    "width=$width forced=$forced",
                    layoutModeForWidth(width, forced) == ResponsiveLayoutMode.TWO_PANE,
                    isTwoPaneLayout(width, forced),
                )
            }
        }
    }

    @Test
    fun breakpointsMatchMaterialWindowSizeClasses() {
        assertEquals(600, MEDIUM_BREAKPOINT_DP)
        assertEquals(840, EXPANDED_BREAKPOINT_DP)
        assertEquals(WindowSizeClass.COMPACT.label, "compact")
        assertEquals(WindowSizeClass.MEDIUM.label, "medium")
        assertEquals(WindowSizeClass.EXPANDED.label, "expanded")
    }

    @Test
    fun demoDatasetIsSharedWithSpotSearch() {
        // リストとマーカーは同一データから描く。件数と ID の一意性が崩れると連動が壊れる
        assertEquals(12, SPOT_SEARCH_SPOTS.size)
        assertEquals(12, SPOT_SEARCH_SPOTS.map { it.id }.toSet().size)
        assertEquals(SpotCategory.entries.toSet(), SPOT_SEARCH_SPOTS.map { it.category }.toSet())
    }
}
