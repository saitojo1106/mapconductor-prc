package com.example.mapconductorprc

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.circle.Circle
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polygon.Polygon
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.circle.CircleState
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polygon.PolygonState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)
private val KANDA_STATION = GeoPoint(35.6918, 139.7709)
private val AKIHABARA_STATION = GeoPoint(35.6984, 139.7731)

private val IMPERIAL_PALACE = listOf(
    GeoPoint(35.6895, 139.7505),
    GeoPoint(35.6890, 139.7570),
    GeoPoint(35.6838, 139.7585),
    GeoPoint(35.6790, 139.7555),
    GeoPoint(35.6795, 139.7490),
    GeoPoint(35.6850, 139.7470),
)

@Composable
fun HelloMapScreen(modifier: Modifier = Modifier) {
    var selectedMarker by remember { mutableStateOf<MarkerState?>(null) }

    val mapState = rememberMapLibreMapViewState(
        cameraPosition = MapCameraPosition(
            position = TOKYO_STATION,
            zoom = 13.5,
        ),
        mapDesign = MapLibreDesign.OsmBrightJa,
    )

    val markerState = remember {
        MarkerState(
            position = TOKYO_STATION,
            onClick = { selectedMarker = it },
        )
    }

    val circleState = remember {
        CircleState(
            center = TOKYO_STATION,
            radiusMeters = 1000.0,
            fillColor = Color.Blue.copy(alpha = 0.4f),
            strokeColor = Color.Blue,
            strokeWidth = 2.dp,
        )
    }

    val polylineState = remember {
        PolylineState(
            points = listOf(TOKYO_STATION, KANDA_STATION, AKIHABARA_STATION),
            strokeColor = Color.Red,
            strokeWidth = 6.dp,
        )
    }

    val polygonState = remember {
        PolygonState(
            points = IMPERIAL_PALACE,
            fillColor = Color.Magenta.copy(alpha = 0.4f),
            strokeColor = Color.Magenta,
            strokeWidth = 2.dp,
        )
    }

    MapLibreMapView(
        modifier = modifier,
        state = mapState,
        onMapClick = { selectedMarker = null },
    ) {
        Circle(circleState)
        Polyline(polylineState)
        Polygon(polygonState)
        Marker(markerState)

        selectedMarker?.let {
            InfoBubble(marker = it) {
                Text("Hello, MapConductor")
            }
        }
    }
}
