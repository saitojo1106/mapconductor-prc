package com.example.mapconductorprc.demos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val DISASTER_INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6860, 139.7600),
    zoom = 13.0,
)

private const val DISASTER_ASSET_NAME = "tokyo_disaster_spots.json"
private const val DISASTER_FIT_PADDING_PX = 120

private val DISASTER_ROUTE_COLOR = Color(0xFF00897B)
private val DISASTER_ORIGIN_COLOR = Color(0xFF263238)

// カテゴリ色分け: 避難所=赤 / 広域避難場所=橙 / AED=紫 / 駅=青。
private fun disasterCategoryColor(category: DisasterCategory): Color = when (category) {
    DisasterCategory.SHELTER -> Color(0xFFD32F2F)
    DisasterCategory.WIDE_AREA -> Color(0xFFEF6C00)
    DisasterCategory.AED -> Color(0xFF6A1B9A)
    DisasterCategory.STATION -> Color(0xFF1565C0)
}

// assets の GeoJSON 風 JSON を DisasterSpot 列へ変換する。不正なフィーチャーは捨てる。
private fun parseDisasterSpotsJson(text: String): List<DisasterSpot> {
    val features = JSONObject(text).optJSONArray("features") ?: return emptyList()
    val spots = mutableListOf<DisasterSpot>()
    for (index in 0 until features.length()) {
        val feature = features.optJSONObject(index) ?: continue
        val id = feature.optString("id").trim()
        if (id.isBlank()) continue
        val geometry = feature.optJSONObject("geometry") ?: continue
        val geometryType = geometry.optString("type", "Point")
        if (geometryType != "Point") continue
        val coordinates = geometry.optJSONArray("coordinates") ?: continue
        if (coordinates.length() < 2) continue
        val longitude = coordinates.optDouble(0, Double.NaN)
        val latitude = coordinates.optDouble(1, Double.NaN)
        if (!latitude.isFinite() || !longitude.isFinite()) continue
        val properties = feature.optJSONObject("properties") ?: continue
        val category = disasterCategoryFromKey(properties.optString("category")) ?: continue
        val name = properties.optString("name").trim()
        if (name.isBlank()) continue
        val description = properties.optString("description").trim()
            .ifBlank { category.label }
        val address = properties.optString("address").trim().ifBlank { "住所不明" }
        spots += DisasterSpot(
            id = id,
            name = name,
            category = category,
            position = GeoPoint(latitude, longitude),
            description = description,
            address = address,
        )
    }
    return spots
}

@Composable
private fun disasterToggleButtonColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
private fun disasterSecondaryButtonColors(): ButtonColors =
    ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisasterMapScreen(modifier: Modifier = Modifier) {
    // 初期表示は同梱データですぐ描き、assets の JSON 読み込みが終わったら差し替える。
    var spots by remember { mutableStateOf(DISASTER_SPOTS) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var selectedCategories by remember {
        mutableStateOf<Set<DisasterCategory>>(DisasterCategory.entries.toSet())
    }
    var origin by remember {
        mutableStateOf(DisasterOriginPreset.TOKYO_STATION.position)
    }
    var selectedSpotId by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    LaunchedEffect(Unit) {
        try {
            val text = withContext(Dispatchers.IO) {
                context.assets.open(DISASTER_ASSET_NAME).bufferedReader().use { it.readText() }
            }
            val parsed = parseDisasterSpotsJson(text)
            if (parsed.isNotEmpty()) {
                spots = parsed
            }
        } catch (e: Exception) {
            loadError = e.message ?: e.javaClass.simpleName
        }
    }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = DISASTER_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = DISASTER_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )
    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    val visibleSpots = remember(spots, selectedCategories) {
        filterDisasterSpots(spots, selectedCategories)
    }
    val counts = remember(spots) { disasterCategoryCounts(spots) }
    // 最寄り探索はカテゴリフィルタに依らず全データから行う（フィルタで避難所を隠しても誘導は続く）。
    val nearestResult = remember(origin, spots) { findNearestShelter(origin, spots) }
    val ranking = remember(origin, spots) { rankNearestShelters(origin, spots, limit = 3) }
    val selectedSpot = spots.firstOrNull { it.id == selectedSpotId }

    // フィルタで選択中スポットが隠れたら吹き出しも閉じる。
    LaunchedEffect(visibleSpots) {
        val id = selectedSpotId
        if (id != null && visibleSpots.none { it.id == id }) {
            selectedSpotId = null
        }
    }

    fun fitAll() {
        val points = visibleSpots.map { it.position } + origin
        val bounds = disasterBounds(points) ?: return
        activeState.fitBounds(bounds, DISASTER_FIT_PADDING_PX)
    }

    fun onMapTap(point: GeoPoint) {
        origin = GeoPoint(point.latitude, point.longitude)
    }

    fun toggleCategory(category: DisasterCategory) {
        selectedCategories = if (category in selectedCategories) {
            selectedCategories - category
        } else {
            selectedCategories + category
        }
    }

    val markerStates = remember(visibleSpots, nearestResult?.spot?.id) {
        visibleSpots.map { spot ->
            val isNearest = spot.id == nearestResult?.spot?.id
            MarkerState(
                position = spot.position,
                id = spot.id,
                icon = ColorDefaultIcon(
                    fillColor = disasterCategoryColor(spot.category),
                    strokeColor = Color.White,
                    strokeWidth = if (isNearest) 3.5.dp else 2.dp,
                    label = spot.category.shortLabel,
                    labelTextColor = Color.White,
                    labelTextSize = if (spot.category == DisasterCategory.AED) 10.sp else 12.sp,
                    labelStrokeColor = Color.Black,
                ),
                zIndex = if (isNearest) 5 else 1,
                onClick = { clicked -> selectedSpotId = clicked.id },
            )
        }
    }
    val originMarker = remember(origin) {
        MarkerState(
            position = origin,
            id = "disaster-origin",
            icon = ColorDefaultIcon(
                fillColor = DISASTER_ORIGIN_COLOR,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "現在地",
                labelTextColor = Color.White,
                labelTextSize = 10.sp,
                labelStrokeColor = Color.Black,
            ),
            zIndex = 6,
            clickable = false,
        )
    }
    val routeState = remember(nearestResult) {
        nearestResult?.let { result ->
            PolylineState(
                points = result.routePoints,
                id = "disaster-route",
                strokeColor = DISASTER_ROUTE_COLOR,
                strokeWidth = 5.dp,
                geodesic = true,
                clickable = false,
                zIndex = 3,
            )
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        routeState?.let { state -> Polyline(state) }
        markerStates.forEach { state -> Marker(state) }
        Marker(originMarker)
        val spot = selectedSpot
        if (spot != null) {
            val marker = markerStates.firstOrNull { it.id == spot.id }
            if (marker != null) {
                val summary = disasterRouteSummary(
                    NearestShelterResult(
                        origin = origin,
                        spot = spot,
                        distanceMeters = disasterDistanceMeters(origin, spot.position),
                    ),
                )
                InfoBubble(marker = marker) {
                    Column {
                        Text(spot.name, fontWeight = FontWeight.Bold)
                        Text(
                            text = "${spot.category.label} / ${spot.address}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(spot.description, style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }

    // プロバイダを切り替えたら、いま見ているカメラ位置を引き継ぐ。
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
                onMapClick = { point -> onMapTap(point) },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { point -> onMapTap(point) },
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
                    text = "防災マップ（東京駅〜皇居周辺）: ${visibleSpots.size} / ${spots.size} 件" +
                        " / プロバイダ: " + if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (loadError != null) {
                    Text(
                        text = "assets JSON の読み込みに失敗したため同梱データを使用: $loadError",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        colors = disasterSecondaryButtonColors(),
                    ) {
                        Text(if (useOpenMobileMaps) "MapLibre へ" else "Open Maps へ")
                    }
                    Button(
                        onClick = { fitAll() },
                        colors = disasterSecondaryButtonColors(),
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
                Text(
                    text = "カテゴリ",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = selectedCategories == DisasterCategory.entries.toSet(),
                            onClick = {
                                selectedCategories = DisasterCategory.entries.toSet()
                            },
                            label = { Text("すべて ${spots.size}") },
                        )
                    }
                    items(DisasterCategory.entries, key = { it.name }) { category ->
                        FilterChip(
                            selected = category in selectedCategories,
                            onClick = { toggleCategory(category) },
                            label = {
                                Text("${category.label} ${counts[category] ?: 0}")
                            },
                        )
                    }
                }

                Text(
                    text = "基準地点",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DisasterOriginPreset.entries.forEach { preset ->
                        Button(
                            onClick = { origin = preset.position },
                            modifier = Modifier.weight(1f),
                            colors = disasterToggleButtonColors(origin == preset.position),
                        ) {
                            Text(preset.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (nearestResult != null) {
                    Text(
                        text = "最寄りの避難先: ${disasterRouteSummary(nearestResult)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Text(
                        text = "直線距離の目安です（徒歩時間は 80 m/分で換算。道路ルートではありません）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (ranking.isNotEmpty()) {
                        Text(
                            text = "近くの避難先 上位${ranking.size}件",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        ranking.forEachIndexed { index, entry ->
                            Text(
                                text = "${index + 1}. ${disasterRouteSummary(entry)}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                } else {
                    Text(
                        text = "避難所・広域避難場所が見つかりません",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }

                selectedSpot?.let { spot ->
                    val summary = disasterRouteSummary(
                        NearestShelterResult(
                            origin = origin,
                            spot = spot,
                            distanceMeters = disasterDistanceMeters(origin, spot.position),
                        ),
                    )
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        Text(
                            text = "選択中: ${spot.name}（${spot.category.label}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${spot.address} / $summary",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = spot.description,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                Text(
                    text = "地図をタップすると基準地点が移動し、最寄り避難所と誘導線が再計算されます。" +
                        "マーカーをタップすると詳細を表示します。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}
