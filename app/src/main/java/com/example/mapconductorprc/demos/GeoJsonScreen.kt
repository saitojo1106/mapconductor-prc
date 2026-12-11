package com.example.mapconductorprc.demos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.geojson.GeoJSONFeature
import com.mapconductor.geojson.GeoJSONGeometry
import com.mapconductor.geojson.GeoJSONLayer
import com.mapconductor.geojson.GeoJSONLayerState
import com.mapconductor.geojson.GeoJSONParser
import com.mapconductor.geojson.GeoJSONStyleProviderInterface
import com.mapconductor.geojson.GeoJSONTileRenderer
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 13.5,
)

private const val GEOJSON_ASSET = "tokyo_station.geojson"

private const val DEFAULT_STROKE_WIDTH = 2.5f
private const val DEFAULT_POINT_RADIUS = 9f
private const val DEFAULT_OPACITY = 1f

// ジオメトリ種別とフィーチャー id を見て色を分けるカスタムスタイル。
// 線幅・点半径はレイヤー側の設定を引き継ぐので、UI のスライダーがそのまま効く。
private val TokyoGeoJsonStyleProvider = GeoJSONStyleProviderInterface { feature, defaultStyle ->
    when (feature.geometry) {
        is GeoJSONGeometry.Point, is GeoJSONGeometry.MultiPoint -> {
            GeoJSONTileRenderer.LayerStyle(
                strokeColor = android.graphics.Color.argb(255, 255, 255, 255),
                fillColor = android.graphics.Color.argb(255, 230, 0, 18),
                strokeWidth = defaultStyle.strokeWidth,
                pointRadius = defaultStyle.pointRadius,
            )
        }
        is GeoJSONGeometry.LineString, is GeoJSONGeometry.MultiLineString -> {
            val lineColor = when (feature.id) {
                "yamanote-line" -> android.graphics.Color.argb(255, 128, 194, 65)
                "marunouchi-line" -> android.graphics.Color.argb(255, 200, 30, 60)
                "keiyo-line" -> android.graphics.Color.argb(255, 30, 90, 200)
                else -> defaultStyle.strokeColor
            }
            GeoJSONTileRenderer.LayerStyle(
                strokeColor = lineColor,
                fillColor = lineColor,
                strokeWidth = defaultStyle.strokeWidth * 1.6f,
                pointRadius = defaultStyle.pointRadius,
            )
        }
        is GeoJSONGeometry.Polygon, is GeoJSONGeometry.MultiPolygon -> {
            val (stroke, fill) = when (feature.id) {
                "imperial-palace-area" ->
                    android.graphics.Color.argb(255, 46, 125, 50) to
                        android.graphics.Color.argb(70, 46, 175, 80)
                "nihonbashi-area" ->
                    android.graphics.Color.argb(255, 0, 150, 136) to
                        android.graphics.Color.argb(70, 0, 180, 166)
                else ->
                    android.graphics.Color.argb(255, 156, 39, 176) to
                        android.graphics.Color.argb(70, 186, 104, 200)
            }
            GeoJSONTileRenderer.LayerStyle(
                strokeColor = stroke,
                fillColor = fill,
                strokeWidth = defaultStyle.strokeWidth,
                pointRadius = defaultStyle.pointRadius,
            )
        }
        else -> defaultStyle
    }
}

private fun geometryLabel(geometry: GeoJSONGeometry): String =
    when (geometry) {
        is GeoJSONGeometry.Point -> "Point"
        is GeoJSONGeometry.MultiPoint -> "MultiPoint"
        is GeoJSONGeometry.LineString -> "LineString"
        is GeoJSONGeometry.MultiLineString -> "MultiLineString"
        is GeoJSONGeometry.Polygon -> "Polygon"
        is GeoJSONGeometry.MultiPolygon -> "MultiPolygon"
        is GeoJSONGeometry.GeometryCollection -> "GeometryCollection"
        GeoJSONGeometry.Empty -> "Empty"
    }

private fun GeoJSONFeature.isPointKind(): Boolean =
    geometry is GeoJSONGeometry.Point || geometry is GeoJSONGeometry.MultiPoint

private fun GeoJSONFeature.isLineKind(): Boolean =
    geometry is GeoJSONGeometry.LineString || geometry is GeoJSONGeometry.MultiLineString

private fun GeoJSONFeature.isPolygonKind(): Boolean =
    geometry is GeoJSONGeometry.Polygon || geometry is GeoJSONGeometry.MultiPolygon

@Composable
private fun toggleButtonColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
fun GeoJsonScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var showPoints by remember { mutableStateOf(true) }
    var showLines by remember { mutableStateOf(true) }
    var showPolygons by remember { mutableStateOf(true) }
    var features by remember { mutableStateOf<List<GeoJSONFeature>>(emptyList()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var selectedFeature by remember { mutableStateOf<GeoJSONFeature?>(null) }
    var selectedPosition by remember { mutableStateOf<GeoPoint?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val layerState = remember {
        GeoJSONLayerState(
            opacity = DEFAULT_OPACITY,
            strokeWidth = DEFAULT_STROKE_WIDTH,
            pointRadius = DEFAULT_POINT_RADIUS,
            styleProvider = TokyoGeoJsonStyleProvider,
            onClick = { feature, position ->
                selectedFeature = feature
                selectedPosition = position
            },
        )
    }

    // FeatureCollection を assets から読み、IO スレッドでストリームパースする。
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        try {
            features = withContext(Dispatchers.IO) {
                context.assets.open(GEOJSON_ASSET).use { input ->
                    GeoJSONParser.parseStream(input)
                }
            }
        } catch (e: Exception) {
            loadError = e.message ?: e.javaClass.simpleName
        }
    }

    val pointCount = remember(features) { features.count { it.isPointKind() } }
    val lineCount = remember(features) { features.count { it.isLineKind() } }
    val polygonCount = remember(features) { features.count { it.isPolygonKind() } }

    // 種別ごとの表示切替は features の絞り込みで行う。GeoJSONLayer は
    // features 参照の変化で再描画される。
    val visibleFeatures = remember(features, showPoints, showLines, showPolygons) {
        features.filter { feature ->
            feature.isPointKind() && showPoints ||
                feature.isLineKind() && showLines ||
                feature.isPolygonKind() && showPolygons ||
                (!feature.isPointKind() && !feature.isLineKind() && !feature.isPolygonKind())
        }
    }

    LaunchedEffect(visibleFeatures) {
        val selected = selectedFeature
        if (selected != null && selected !in visibleFeatures) {
            selectedFeature = null
            selectedPosition = null
        }
    }

    fun handleMapClick(point: GeoPoint) {
        val zoom = if (useOpenMobileMaps) {
            openMobileMapsState.cameraPosition.zoom
        } else {
            mapLibreState.cameraPosition.zoom
        }
        val consumed = layerState.processClick(
            geoPoint = point,
            pixelTolerance = 24.0,
            zoom = zoom,
        )
        if (!consumed) {
            selectedFeature = null
            selectedPosition = null
        }
    }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す
    val mapContent: @Composable MapViewScope.() -> Unit = {
        GeoJSONLayer(state = layerState, features = visibleFeatures)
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
                onMapClick = { point -> handleMapClick(point) },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { point -> handleMapClick(point) },
                content = mapContent,
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(8.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "GeoJSON: ${visibleFeatures.size}/${features.size}件" +
                        "（点$pointCount・線$lineCount・面$polygonCount）" +
                        " / ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                )
                if (loadError != null) {
                    Text(
                        text = "読み込み失敗: $loadError",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else if (features.isEmpty()) {
                    Text(
                        text = "GeoJSON 読み込み中…",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                selectedFeature?.let { feature ->
                    val name = feature.properties["name"]?.toString()
                        ?: feature.id
                        ?: "(名称なし)"
                    val description = feature.properties["description"]?.toString()
                    val position = selectedPosition
                    Column(
                        modifier = Modifier.padding(top = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "選択中: $name（${geometryLabel(feature.geometry)}）",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (description != null) {
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (position != null) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.4f, %.4f",
                                    position.latitude,
                                    position.longitude,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    contentPadding = GEOJSON_BUTTON_PADDING,
                ) {
                    Text(
                        if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { showPoints = !showPoints },
                        modifier = Modifier.weight(1f),
                        contentPadding = GEOJSON_BUTTON_PADDING,
                        colors = toggleButtonColors(showPoints),
                    ) {
                        Text("点 ($pointCount)", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { showLines = !showLines },
                        modifier = Modifier.weight(1f),
                        contentPadding = GEOJSON_BUTTON_PADDING,
                        colors = toggleButtonColors(showLines),
                    ) {
                        Text("線 ($lineCount)", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { showPolygons = !showPolygons },
                        modifier = Modifier.weight(1f),
                        contentPadding = GEOJSON_BUTTON_PADDING,
                        colors = toggleButtonColors(showPolygons),
                    ) {
                        Text("面 ($polygonCount)", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                Column(modifier = Modifier.padding(top = 4.dp)) {
                    GeoJsonSliderRow(
                        label = "線幅",
                        value = String.format(Locale.US, "%.1f", layerState.strokeWidth),
                    ) {
                        Slider(
                            value = layerState.strokeWidth,
                            onValueChange = { layerState.strokeWidth = it },
                            valueRange = 1f..6f,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    GeoJsonSliderRow(
                        label = "点半径",
                        value = String.format(Locale.US, "%.1f", layerState.pointRadius),
                    ) {
                        Slider(
                            value = layerState.pointRadius,
                            onValueChange = { layerState.pointRadius = it },
                            valueRange = 4f..18f,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    GeoJsonSliderRow(
                        label = "透明度",
                        value = String.format(Locale.US, "%.2f", layerState.opacity),
                    ) {
                        Slider(
                            value = layerState.opacity,
                            onValueChange = { layerState.opacity = it },
                            valueRange = 0.3f..1f,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            layerState.strokeWidth = DEFAULT_STROKE_WIDTH
                            layerState.pointRadius = DEFAULT_POINT_RADIUS
                            layerState.opacity = DEFAULT_OPACITY
                            layerState.visible = true
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = GEOJSON_BUTTON_PADDING,
                        colors = toggleButtonColors(
                            layerState.strokeWidth == DEFAULT_STROKE_WIDTH &&
                                layerState.pointRadius == DEFAULT_POINT_RADIUS &&
                                layerState.opacity == DEFAULT_OPACITY,
                        ),
                    ) {
                        Text("標準に戻す", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            layerState.visible = !layerState.visible
                            if (!layerState.visible) {
                                selectedFeature = null
                                selectedPosition = null
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = GEOJSON_BUTTON_PADDING,
                        colors = toggleButtonColors(layerState.visible),
                    ) {
                        Text(
                            if (layerState.visible) "レイヤー非表示" else "レイヤー表示",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private val GEOJSON_BUTTON_PADDING = PaddingValues(horizontal = 6.dp, vertical = 6.dp)

@Composable
private fun GeoJsonSliderRow(
    label: String,
    value: String,
    slider: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "$label $value",
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.width(78.dp),
        )
        slider()
    }
}
