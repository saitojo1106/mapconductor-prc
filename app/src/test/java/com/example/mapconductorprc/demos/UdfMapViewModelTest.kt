package com.example.mapconductorprc.demos

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UdfMapViewModelTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialStateShowsAllSpotsWithoutSelection() {
        val viewModel = UdfMapViewModel()

        val state = viewModel.uiState.value

        assertEquals(UDF_SPOTS, state.spots)
        assertEquals(UDF_SPOTS, state.visibleSpots)
        assertNull(state.selectedSpotId)
        assertNull(state.selectedSpot)
        assertNull(state.category)
        assertEquals("", state.query)
        assertEquals(MapProvider.MAPLIBRE, state.provider)
        assertTrue(state.cameraLog.isEmpty())
    }

    @Test
    fun categoryFilterNarrowsVisibleSpotsAndClearsHiddenSelection() {
        val viewModel = UdfMapViewModel()
        viewModel.onSpotSelected("udf-park-yoyogi")

        viewModel.onCategorySelected(UdfSpotCategory.CAFE)

        val state = viewModel.uiState.value
        assertEquals(UdfSpotCategory.CAFE, state.category)
        assertEquals(2, state.visibleSpots.size)
        assertTrue(state.visibleSpots.all { it.category == UdfSpotCategory.CAFE })
        assertNull(state.selectedSpotId)
    }

    @Test
    fun queryFilterMatchesNameDescriptionAndKeepsVisibleSelection() {
        val viewModel = UdfMapViewModel()
        viewModel.onSpotSelected("udf-station-tokyo")

        viewModel.onQueryChanged("東京駅")

        val state = viewModel.uiState.value
        assertEquals("東京駅", state.query)
        assertEquals(listOf("udf-station-tokyo"), state.visibleSpots.map { it.id })
        assertEquals("udf-station-tokyo", state.selectedSpotId)
    }

    @Test
    fun selectingSpotUpdatesStateAndEmitsMoveCamera() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = UdfMapViewModel()
        val effects = mutableListOf<UdfUiEffect>()
        val collectJob = launch { viewModel.effects.collect { effects += it } }

        viewModel.onSpotSelected("udf-museum-tnm")

        advanceUntilIdle()
        collectJob.cancel()

        val spot = UDF_SPOTS.first { it.id == "udf-museum-tnm" }
        assertEquals("udf-museum-tnm", viewModel.uiState.value.selectedSpotId)
        assertEquals(spot, viewModel.uiState.value.selectedSpot)
        assertEquals(
            listOf(
                UdfUiEffect.MoveCamera(
                    position = spot.position,
                    zoom = UDF_FOCUS_ZOOM,
                    durationMillis = UDF_CAMERA_ANIMATION_MS,
                ),
            ),
            effects,
        )
    }

    @Test
    fun markerClickAdjustsFilterSoSpotBecomesVisible() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = UdfMapViewModel()
        val effects = mutableListOf<UdfUiEffect>()
        val collectJob = launch { viewModel.effects.collect { effects += it } }
        viewModel.onCategorySelected(UdfSpotCategory.CAFE)
        viewModel.onQueryChanged("絞り込みで公園を隠す")

        viewModel.onMarkerClicked("udf-park-ueno")

        advanceUntilIdle()
        collectJob.cancel()

        val state = viewModel.uiState.value
        assertEquals(UdfSpotCategory.PARK, state.category)
        assertEquals("", state.query)
        assertEquals("udf-park-ueno", state.selectedSpotId)
        assertTrue(state.visibleSpots.any { it.id == "udf-park-ueno" })
        assertEquals(1, effects.size)
        assertTrue(effects.single() is UdfUiEffect.MoveCamera)
    }

    @Test
    fun fitBoundsEmitsBoundsOfVisibleSpots() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = UdfMapViewModel()
        val effects = mutableListOf<UdfUiEffect>()
        val collectJob = launch { viewModel.effects.collect { effects += it } }
        viewModel.onCategorySelected(UdfSpotCategory.STATION)

        viewModel.onFitBoundsClicked()

        advanceUntilIdle()
        collectJob.cancel()

        val fit = effects.single() as UdfUiEffect.FitBounds
        assertEquals(UDF_FIT_PADDING_PX, fit.paddingPx)
        assertEquals(35.6702, fit.bounds.minLatitude, 0.0001)
        assertEquals(35.6812, fit.bounds.maxLatitude, 0.0001)
        assertEquals(139.7026, fit.bounds.minLongitude, 0.0001)
        assertEquals(139.7671, fit.bounds.maxLongitude, 0.0001)
    }

    @Test
    fun fitBoundsWithNoVisibleSpotsShowsMessageInstead() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = UdfMapViewModel()
        val effects = mutableListOf<UdfUiEffect>()
        val collectJob = launch { viewModel.effects.collect { effects += it } }
        viewModel.onQueryChanged("存在しないキーワード")

        viewModel.onFitBoundsClicked()

        advanceUntilIdle()
        collectJob.cancel()

        assertTrue(viewModel.uiState.value.visibleSpots.isEmpty())
        assertEquals(
            listOf(UdfUiEffect.ShowMessage("表示中のスポットがありません")),
            effects,
        )
    }

    @Test
    fun providerChangeUpdatesStateAndEmitsMessageOnce() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = UdfMapViewModel()
        val effects = mutableListOf<UdfUiEffect>()
        val collectJob = launch { viewModel.effects.collect { effects += it } }

        viewModel.onProviderSelected(MapProvider.OPEN_MOBILE_MAPS)
        viewModel.onProviderSelected(MapProvider.OPEN_MOBILE_MAPS)

        advanceUntilIdle()
        collectJob.cancel()

        assertEquals(MapProvider.OPEN_MOBILE_MAPS, viewModel.uiState.value.provider)
        assertEquals(
            listOf(UdfUiEffect.ShowMessage("Open Mobile Maps に切り替えました")),
            effects,
        )
    }

    @Test
    fun cameraIdleAppendsToLogAndCapsAtLimit() {
        val viewModel = UdfMapViewModel()

        repeat(UDF_CAMERA_LOG_LIMIT + 2) { index ->
            viewModel.onCameraIdle(latitude = 35.68 + index * 0.01, longitude = 139.76, zoom = 14.0)
        }

        val log = viewModel.uiState.value.cameraLog
        assertEquals(UDF_CAMERA_LOG_LIMIT, log.size)
        assertTrue(log.last().contains("35.7400"))
        assertTrue(log.first().contains("35.7000"))
    }

    @Test
    fun mapClickClearsSelectionWithoutEmittingEffect() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = UdfMapViewModel()
        val effects = mutableListOf<UdfUiEffect>()
        val collectJob = launch { viewModel.effects.collect { effects += it } }
        viewModel.onSpotSelected("udf-cafe-ranburu")
        effects.clear()

        viewModel.onMapClicked()

        advanceUntilIdle()
        collectJob.cancel()

        assertNull(viewModel.uiState.value.selectedSpotId)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun unknownSpotIdIsIgnored() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = UdfMapViewModel()
        val effects = mutableListOf<UdfUiEffect>()
        val collectJob = launch { viewModel.effects.collect { effects += it } }

        viewModel.onSpotSelected("udf-no-such-spot")
        viewModel.onMarkerClicked("udf-no-such-spot")

        advanceUntilIdle()
        collectJob.cancel()

        assertNull(viewModel.uiState.value.selectedSpotId)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun consumedEffectIsNotReplayedToLateCollector() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = UdfMapViewModel()
        val firstEffects = mutableListOf<UdfUiEffect>()
        val firstJob = launch { viewModel.effects.collect { firstEffects += it } }

        viewModel.onSpotSelected("udf-station-tokyo")

        advanceUntilIdle()
        firstJob.cancel()
        assertEquals(1, firstEffects.size)
        assertTrue(firstEffects.single() is UdfUiEffect.MoveCamera)

        val lateEffects = mutableListOf<UdfUiEffect>()
        val lateJob = launch { viewModel.effects.collect { lateEffects += it } }
        advanceUntilIdle()
        lateJob.cancel()

        assertTrue(lateEffects.isEmpty())
    }
}
