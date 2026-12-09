package com.example.mapconductorprc.demos

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polygon.Polygon
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polygon.PolygonState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale

private val MEASURE_INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6840, 139.7640),
    zoom = 13.5,
)

private const val MEASURE_FIT_PADDING_PX = 120

private val VERTEX_FIRST_COLOR = Color(0xFFD32F2F)
private val VERTEX_COLOR = Color(0xFF1565C0)
private val MEASURE_LINE_COLOR = Color(0xFF1565C0)
private val MEASURE_AREA_FILL = Color(0x552E7D32)
private val MEASURE_AREA_STROKE = Color(0xFF2E7D32)

@Composable
private fun measureToggleColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
private fun measureSecondaryColors(): ButtonColors =
    ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

private fun vertexIcon(index: Int): ColorDefaultIcon = ColorDefaultIcon(
    fillColor = if (index == 0) VERTEX_FIRST_COLOR else VERTEX_COLOR,
    strokeColor = Color.White,
    strokeWidth = 2.dp,
)

@Composable
fun MeasureToolScreen(modifier: Modifier = Modifier) {
    var mode by remember { mutableStateOf(MeasureMode.DISTANCE) }
    var vertices by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var focusedVertexIndex by remember { mutableStateOf<Int?>(null) }
    var loadedPresetId by remember { mutableStateOf<String?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = MEASURE_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = MEASURE_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )
    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    val segmentsMeters = measureSegmentsMeters(vertices)
    val pathMeters = segmentsMeters.sum()
    val perimeterMeters = measurePerimeterMeters(vertices)
    val sphericalArea = measureSphericalAreaSquareMeters(vertices)
    val projectedArea = measureProjectedAreaSquareMeters(vertices)
    val areaDifference = areaDifferencePercent(sphericalArea, projectedArea)
    val canMeasureArea = vertices.size >= 3

    fun fitToVertices() {
        val bounds = measureBounds(vertices) ?: return
        activeState.fitBounds(bounds, MEASURE_FIT_PADDING_PX)
    }

    fun addVertex(point: GeoPoint) {
        vertices = vertices + GeoPoint(point.latitude, point.longitude)
        focusedVertexIndex = null
        loadedPresetId = null
    }

    fun applyPreset(preset: MeasurePreset) {
        vertices = preset.points.toList()
        focusedVertexIndex = null
        loadedPresetId = preset.id
        val bounds = measureBounds(preset.points) ?: return
        activeState.fitBounds(bounds, MEASURE_FIT_PADDING_PX)
    }

    fun undoVertex() {
        if (vertices.isEmpty()) return
        vertices = vertices.dropLast(1)
        focusedVertexIndex = null
        loadedPresetId = null
    }

    fun clearVertices() {
        vertices = emptyList()
        focusedVertexIndex = null
        loadedPresetId = null
    }

    val markerStates = remember(vertices) {
        vertices.mapIndexed { index, point ->
            MarkerState(
                position = point,
                id = "measure-vertex-$index",
                icon = vertexIcon(index),
                zIndex = index,
                onClick = { focusedVertexIndex = index },
            )
        }
    }
    val polylineState = remember(vertices, mode) {
        PolylineState(
            points = vertices,
            id = "measure-path",
            strokeColor = if (mode == MeasureMode.AREA) MEASURE_AREA_STROKE else MEASURE_LINE_COLOR,
            strokeWidth = 5.dp,
            geodesic = true,
            clickable = false,
            zIndex = 3,
        )
    }
    val polygonState = remember(vertices) {
        PolygonState(
            points = vertices,
            id = "measure-area",
            strokeColor = MEASURE_AREA_STROKE,
            strokeWidth = 3.dp,
            fillColor = MEASURE_AREA_FILL,
            zIndex = 2,
        )
    }

    val focusIndex = focusedVertexIndex

    val mapContent: @Composable MapViewScope.() -> Unit = {
        if (mode == MeasureMode.AREA && canMeasureArea) {
            Polygon(polygonState)
        }
        if (vertices.size >= 2) {
            Polyline(polylineState)
        }
        markerStates.forEach { state -> Marker(state) }
        if (focusIndex != null) {
            val marker = markerStates.getOrNull(focusIndex)
            if (marker != null) {
                InfoBubble(marker = marker) {
                    Column {
                        Text("頂点 ${focusIndex + 1}")
                        Text(
                            String.format(
                                Locale.US,
                                "%.5f, %.5f",
                                marker.position.latitude,
                                marker.position.longitude,
                            ),
                        )
                        if (focusIndex > 0) {
                            Text(formatMeasureDistance(segmentsMeters[focusIndex - 1]) + " 手前から")
                        }
                    }
                }
            }
        }
    }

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
                onMapClick = { point -> addVertex(point) },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { point -> addVertex(point) },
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
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "距離・面積計測 / プロバイダ: " +
                        if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MeasureMode.entries.forEach { candidate ->
                        Button(
                            onClick = {
                                mode = candidate
                                focusedVertexIndex = null
                            },
                            colors = measureToggleColors(mode == candidate),
                        ) {
                            Text(candidate.label)
                        }
                    }
                }
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        colors = measureSecondaryColors(),
                    ) {
                        Text(if (useOpenMobileMaps) "MapLibre へ" else "Open Maps へ")
                    }
                    Button(
                        onClick = { fitToVertices() },
                        enabled = vertices.isNotEmpty(),
                        colors = measureSecondaryColors(),
                    ) {
                        Text("全体を表示")
                    }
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
                if (mode == MeasureMode.DISTANCE) {
                    Text(
                        text = "総距離: ${formatMeasureDistance(pathMeters)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${vertices.size} 頂点 / ${segmentsMeters.size} 区間（最後の頂点と最初は結びません）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (canMeasureArea) {
                        Text(
                            text = "閉合した場合: ${formatMeasureDistance(perimeterMeters)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    Text(
                        text = if (canMeasureArea) {
                            "面積: ${formatHectares(sphericalArea)}（${formatSquareMeters(sphericalArea)}）"
                        } else {
                            "面積: 頂点を3つ以上追加してください"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (canMeasureArea) {
                            "外周長: ${formatMeasureDistance(perimeterMeters)}"
                        } else {
                            "外周長: ${formatMeasureDistance(pathMeters)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (canMeasureArea) {
                        Text(
                            text = "東京ドーム ${formatTokyoDomeRatio(sphericalArea)}" +
                                "（1個 = 46,755 m²）",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "投影近似: ${formatHectares(projectedArea)} / " +
                                String.format(Locale.US, "球面との差 %+.2f%%", areaDifference),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { undoVertex() },
                        enabled = vertices.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        colors = measureSecondaryColors(),
                    ) {
                        Text("1つ戻す")
                    }
                    Button(
                        onClick = { clearVertices() },
                        enabled = vertices.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        colors = measureSecondaryColors(),
                    ) {
                        Text("クリア")
                    }
                }

                Text(
                    text = "プリセット",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MEASURE_PRESETS.forEach { preset ->
                        Button(
                            onClick = { applyPreset(preset) },
                            colors = measureToggleColors(loadedPresetId == preset.id),
                        ) {
                            Text(preset.name, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                val selectedPreset = MEASURE_PRESETS.firstOrNull { it.id == loadedPresetId }
                Text(
                    text = selectedPreset?.description
                        ?: "地図をタップして頂点を追加 / 頂点マーカーをタップで座標表示",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )

                if (mode == MeasureMode.DISTANCE && segmentsMeters.isNotEmpty()) {
                    Text(
                        text = "区間距離",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 132.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        segmentsMeters.forEachIndexed { index, meters ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                            ) {
                                Text(
                                    text = "区間 ${index + 1}（P${index + 1}→P${index + 2}）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = formatMeasureDistance(meters),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
