package com.example.mapconductorprc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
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
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState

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

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 13.5,
)

@Composable
fun HelloMapScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var selectedMarker by remember { mutableStateOf<MarkerState?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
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

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す
    val mapContent: @Composable MapViewScope.() -> Unit = {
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

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onMapClick = { selectedMarker = null },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { selectedMarker = null },
                content = mapContent,
            )
        }

        Button(
            onClick = { useOpenMobileMaps = !useOpenMobileMaps },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp),
        ) {
            Text(if (useOpenMobileMaps) "MapLibre に切り替え" else "Open Mobile Maps に切り替え")
        }
    }
}
