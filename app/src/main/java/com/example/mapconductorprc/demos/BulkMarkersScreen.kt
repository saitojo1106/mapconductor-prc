package com.example.mapconductorprc.demos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.marker.Markers
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlin.random.Random

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 14.0,
)

private val MARKER_COUNTS = listOf(100, 500, 1000)

private enum class BulkMarkerMode(private val label: String) {
    Individual("個別 Marker"),
    Bulk("バルク Markers"),
    ;

    override fun toString(): String = label
}

// 固定シードで生成するので、件数を増やしても先頭のマーカー位置は変わらない
private fun generateMarkerStates(
    count: Int,
    onClick: (MarkerState) -> Unit,
): List<MarkerState> {
    val random = Random(42)
    return List(count) { index ->
        MarkerState(
            position = GeoPoint(
                TOKYO_STATION.latitude + (random.nextDouble() * 2 - 1) * 0.025,
                TOKYO_STATION.longitude + (random.nextDouble() * 2 - 1) * 0.032,
            ),
            id = "bulk-$index",
            extra = index,
            onClick = onClick,
        )
    }
}

private fun formatCount(count: Int): String = String.format(Locale.US, "%,d", count)

@Composable
private fun selectionButtonColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
fun BulkMarkersScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var markerCount by remember { mutableIntStateOf(MARKER_COUNTS.first()) }
    var mode by remember { mutableStateOf(BulkMarkerMode.Bulk) }
    var selectedMarker by remember { mutableStateOf<MarkerState?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val markerStates = remember(markerCount) {
        generateMarkerStates(markerCount) { clicked -> selectedMarker = clicked }
    }

    LaunchedEffect(markerCount, mode) {
        selectedMarker = null
    }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す
    val mapContent: @Composable MapViewScope.() -> Unit = {
        if (mode == BulkMarkerMode.Bulk) {
            Markers(states = markerStates)
        } else {
            markerStates.forEach { state -> Marker(state) }
        }

        selectedMarker?.let {
            InfoBubble(marker = it) {
                Text("Marker #${(it.extra as? Int)?.plus(1) ?: "?"}")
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

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "マーカー数: ${formatCount(markerCount)}件 / 描画: $mode / " +
                        "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                )
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text(if (useOpenMobileMaps) "MapLibre に切り替え" else "Open Mobile Maps に切り替え")
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MARKER_COUNTS.forEach { count ->
                        Button(
                            onClick = { markerCount = count },
                            colors = selectionButtonColors(count == markerCount),
                        ) {
                            Text(formatCount(count))
                        }
                    }
                }
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { mode = BulkMarkerMode.Individual },
                        colors = selectionButtonColors(mode == BulkMarkerMode.Individual),
                    ) {
                        Text(BulkMarkerMode.Individual.toString())
                    }
                    Button(
                        onClick = { mode = BulkMarkerMode.Bulk },
                        colors = selectionButtonColors(mode == BulkMarkerMode.Bulk),
                    ) {
                        Text(BulkMarkerMode.Bulk.toString())
                    }
                }
            }
        }
    }
}
