package com.example.mapconductorprc

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)

@Composable
fun HelloMapScreen(modifier: Modifier = Modifier) {
    val mapState = rememberMapLibreMapViewState(
        cameraPosition = MapCameraPosition(
            position = TOKYO_STATION,
            zoom = 14.0,
        ),
        mapDesign = MapLibreDesign.OsmBrightJa,
    )

    MapLibreMapView(
        modifier = modifier,
        state = mapState,
    )
}
