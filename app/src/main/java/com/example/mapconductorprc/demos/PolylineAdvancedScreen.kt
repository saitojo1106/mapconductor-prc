package com.example.mapconductorprc.demos

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)

private val INITIAL_CAMERA = MapCameraPosition(
    // 山手線一周・皇居・東京湾横断ロングラインをまとめて見られる位置
    position = GeoPoint(35.6350, 139.8250),
    zoom = 11.4,
)

// 複数ルート同時描画用の定義。色・太さ・zIndex をルートごとに変える。
private data class RouteSpec(
    val id: String,
    val name: String,
    val shortLabel: String,
    val description: String,
    val points: List<GeoPoint>,
    val baseColor: Color,
    val baseWidth: Dp,
    val zIndex: Int,
)

private val ROUTE_SPECS = listOf(
    RouteSpec(
        id = "yamanote-loop",
        name = "山手線ルート",
        shortLabel = "山手線",
        description = "東京駅から品川・新宿・池袋・上野を回って東京駅へ戻る一周ルート",
        points = listOf(
            GeoPoint(35.6812, 139.7671), // 東京
            GeoPoint(35.6752, 139.7629), // 有楽町
            GeoPoint(35.6664, 139.7583), // 新橋
            GeoPoint(35.6554, 139.7573), // 浜松町
            GeoPoint(35.6457, 139.7477), // 田町
            GeoPoint(35.6285, 139.7387), // 品川
            GeoPoint(35.6197, 139.7285), // 大崎
            GeoPoint(35.6239, 139.7233), // 五反田
            GeoPoint(35.6339, 139.7158), // 目黒
            GeoPoint(35.6467, 139.7101), // 恵比寿
            GeoPoint(35.6585, 139.7013), // 渋谷
            GeoPoint(35.6702, 139.7069), // 原宿
            GeoPoint(35.6896, 139.7006), // 新宿
            GeoPoint(35.7127, 139.7036), // 高田馬場
            GeoPoint(35.7219, 139.7067), // 目白
            GeoPoint(35.7295, 139.7109), // 池袋
            GeoPoint(35.7316, 139.7280), // 大塚
            GeoPoint(35.7366, 139.7468), // 駒込
            GeoPoint(35.7381, 139.7609), // 田端
            GeoPoint(35.7279, 139.7709), // 日暮里
            GeoPoint(35.7141, 139.7741), // 上野
            GeoPoint(35.6984, 139.7731), // 秋葉原
            GeoPoint(35.6918, 139.7709), // 神田
            GeoPoint(35.6812, 139.7671), // 東京（閉合）
        ),
        baseColor = Color(0xFF80C241), // 山手線の黄緑
        baseWidth = 5.dp,
        zIndex = 3,
    ),
    RouteSpec(
        id = "imperial-palace-run",
        name = "皇居ランルート",
        shortLabel = "皇居ラン",
        description = "皇居の周回コースを模したループ（約5km）。東京駅の西側",
        points = listOf(
            GeoPoint(35.6924, 139.7556), // 北桟橋付近
            GeoPoint(35.6910, 139.7490),
            GeoPoint(35.6880, 139.7445), // 西側
            GeoPoint(35.6820, 139.7420),
            GeoPoint(35.6765, 139.7450), // 南西
            GeoPoint(35.6740, 139.7500), // 南側
            GeoPoint(35.6755, 139.7570),
            GeoPoint(35.6795, 139.7620), // 二重橋付近
            GeoPoint(35.6850, 139.7645),
            GeoPoint(35.6895, 139.7600),
            GeoPoint(35.6924, 139.7556), // 閉合
        ),
        baseColor = Color(0xFFFF6D00),
        baseWidth = 4.dp,
        zIndex = 2,
    ),
    RouteSpec(
        id = "tokyo-bay-long-line",
        name = "東京湾横断ロングライン",
        shortLabel = "東京湾",
        description = "千葉みなと〜木更津〜川崎と東京湾を横断する疎な点のロングライン。測地線 ON/OFF の差が出やすい",
        points = listOf(
            GeoPoint(35.6812, 139.7671), // 東京
            GeoPoint(35.6540, 139.7930), // 豊洲
            GeoPoint(35.6380, 139.8700), // 葛西
            GeoPoint(35.6530, 139.9010), // 浦安
            GeoPoint(35.5760, 140.1030), // 千葉みなと
            GeoPoint(35.3810, 139.9210), // 木更津
            GeoPoint(35.5000, 139.7300), // 川崎沖
            GeoPoint(35.5494, 139.7798), // 羽田
            GeoPoint(35.6812, 139.7671), // 東京（閉合）
        ),
        baseColor = Color(0xFF1565C0),
        baseWidth = 3.dp,
        zIndex = 1,
    ),
)

// 距離表示用に haversine で概算する（ライブラリの距離計算ではなく画面表示用）。
private fun haversineMeters(from: GeoPointInterface, to: GeoPointInterface): Double {
    val earthRadiusMeters = 6_371_000.0
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val a = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2 * earthRadiusMeters * atan2(sqrt(a), sqrt(1 - a))
}

private fun routeDistanceMeters(points: List<GeoPointInterface>): Double =
    points.zipWithNext { from, to -> haversineMeters(from, to) }.sum()

private fun formatDistance(meters: Double): String =
    if (meters >= 1000.0) {
        String.format(Locale.US, "%.1f km", meters / 1000.0)
    } else {
        String.format(Locale.US, "%.0f m", meters)
    }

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
fun PolylineAdvancedScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var geodesicAll by remember { mutableStateOf(false) }
    var clickableAll by remember { mutableStateOf(true) }
    var selectedRouteId by remember { mutableStateOf<String?>(null) }
    var clickedPoint by remember { mutableStateOf<GeoPoint?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    // タップ位置（線上の最近点）に置くマーカー。位置はタップのたびに書き換える。
    val clickedMarkerState = remember {
        MarkerState(
            position = TOKYO_STATION,
            id = "polyline-clicked-point",
        )
    }

    val routeDistances = remember {
        ROUTE_SPECS.associate { spec -> spec.id to routeDistanceMeters(spec.points) }
    }

    // PolylineState は snapshot state のプロパティを持つため、生成後に
    // strokeColor / strokeWidth / geodesic / clickable / zIndex を書き換えれば
    // fingerprint 経由で地図側に反映される。onClick には PolylineEvent が渡る。
    val polylineStates = remember {
        ROUTE_SPECS.associate { spec ->
            spec.id to PolylineState(
                points = spec.points,
                id = spec.id,
                strokeColor = spec.baseColor,
                strokeWidth = spec.baseWidth,
                geodesic = false,
                clickable = true,
                zIndex = spec.zIndex,
                // extra は Serializable の任意データ。ルート名を載せてタップ時に読み戻す。
                extra = spec.name,
                onClick = { event ->
                    selectedRouteId = event.state.id ?: spec.id
                    val clicked = GeoPoint(event.clicked.latitude, event.clicked.longitude)
                    clickedPoint = clicked
                    clickedMarkerState.position = clicked
                },
            )
        }
    }

    // 選択中のルートだけ太く・上に、その他は薄くするハイライト。
    // zIndex は描画順に効くが、タップ判定の優先順位には効かない（判定は最寄りセグメント優先）。
    LaunchedEffect(selectedRouteId) {
        ROUTE_SPECS.forEach { spec ->
            val state = polylineStates[spec.id] ?: return@forEach
            when {
                selectedRouteId == null -> {
                    state.strokeColor = spec.baseColor
                    state.strokeWidth = spec.baseWidth
                    state.zIndex = spec.zIndex
                }
                selectedRouteId == spec.id -> {
                    state.strokeColor = spec.baseColor
                    state.strokeWidth = spec.baseWidth * 2f
                    state.zIndex = spec.zIndex + 10
                }
                else -> {
                    state.strokeColor = spec.baseColor.copy(alpha = 0.35f)
                    state.strokeWidth = spec.baseWidth
                    state.zIndex = spec.zIndex
                }
            }
        }
    }

    fun setGeodesicAll(value: Boolean) {
        geodesicAll = value
        polylineStates.values.forEach { it.geodesic = value }
    }

    fun setClickableAll(value: Boolean) {
        clickableAll = value
        polylineStates.values.forEach { it.clickable = value }
    }

    val selectedSpec = ROUTE_SPECS.firstOrNull { it.id == selectedRouteId }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す
    val mapContent: @Composable MapViewScope.() -> Unit = {
        ROUTE_SPECS.forEach { spec ->
            polylineStates[spec.id]?.let { state -> Polyline(state) }
        }
        if (clickedPoint != null && selectedSpec != null) {
            Marker(clickedMarkerState)
            InfoBubble(marker = clickedMarkerState) {
                Text(selectedSpec.name)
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

    // dispatchTap の仕様上、onMapClick はオーバーレイに吸収されなかったタップでのみ
    // 発火する。そのためここで選択を解除しても、ルートのタップを取り消すことはない。
    fun handleMapClick() {
        selectedRouteId = null
        clickedPoint = null
    }

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onMapClick = { handleMapClick() },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { handleMapClick() },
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
                    "Polyline ×${ROUTE_SPECS.size} / 測地線 ${if (geodesicAll) "ON" else "OFF"} / " +
                        "タップ判定 ${if (clickableAll) "ON" else "OFF"} / " +
                        "${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                )
                val spec = selectedSpec
                if (spec != null) {
                    val distance = routeDistances[spec.id] ?: 0.0
                    val state = polylineStates[spec.id]
                    Text(
                        text = "選択中: ${spec.name}（${formatDistance(distance)} / ${spec.points.size}点）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Text(
                        text = spec.description,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (state != null) {
                        Text(
                            text = "id=${state.id} / extra=${state.extra} / zIndex=${state.zIndex} / " +
                                "線幅=${state.strokeWidth.value}dp",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    clickedPoint?.let { clicked ->
                        Text(
                            text = String.format(
                                Locale.US,
                                "タップ位置（線上の最近点）: %.4f, %.4f",
                                clicked.latitude,
                                clicked.longitude,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    Text(
                        text = "ルートをタップするか、下部ボタンで選択してください",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    contentPadding = POLYLINE_BUTTON_PADDING,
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
                .padding(12.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Text(
                    text = "ルート選択（ハイライト）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ROUTE_SPECS.forEach { spec ->
                        Button(
                            onClick = {
                                if (selectedRouteId == spec.id) {
                                    selectedRouteId = null
                                    clickedPoint = null
                                } else {
                                    selectedRouteId = spec.id
                                }
                            },
                            contentPadding = POLYLINE_BUTTON_PADDING,
                            colors = toggleButtonColors(selectedRouteId == spec.id),
                        ) {
                            Text(
                                "${spec.shortLabel} (${formatDistance(routeDistances[spec.id] ?: 0.0)})",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Text(
                    text = "線の描き方: geodesic（全ルート共通）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { setGeodesicAll(true) },
                        contentPadding = POLYLINE_BUTTON_PADDING,
                        colors = toggleButtonColors(geodesicAll),
                    ) {
                        Text("測地線 ON", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { setGeodesicAll(false) },
                        contentPadding = POLYLINE_BUTTON_PADDING,
                        colors = toggleButtonColors(!geodesicAll),
                    ) {
                        Text("直線 OFF", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                Text(
                    text = "ON では WGS84 測地線で補間し、OFF では緯度・経度の直線補間で描く。" +
                        "点の間隔が広い東京湾横断ラインで差が大きい。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )

                Text(
                    text = "タップ判定: clickable（全ルート共通）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { setClickableAll(true) },
                        contentPadding = POLYLINE_BUTTON_PADDING,
                        colors = toggleButtonColors(clickableAll),
                    ) {
                        Text("判定 ON", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { setClickableAll(false) },
                        contentPadding = POLYLINE_BUTTON_PADDING,
                        colors = toggleButtonColors(!clickableAll),
                    ) {
                        Text("判定 OFF", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = {
                            selectedRouteId = null
                            clickedPoint = null
                        },
                        contentPadding = POLYLINE_BUTTON_PADDING,
                        colors = toggleButtonColors(selectedRouteId == null),
                    ) {
                        Text("選択解除", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                Text(
                    text = "OFF にしたルートはタップされても onClick が呼ばれません" +
                        "（判定は最寄りセグメント優先で、zIndex は判定順位に効きません）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

private val POLYLINE_BUTTON_PADDING = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
