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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.marker.Markers
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoRectBounds
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan
import kotlin.random.Random

private val INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6840, 139.7550),
    zoom = 12.5,
)

internal const val CLUSTER_CELL_PX = 64.0
internal const val MIN_CLUSTER_SIZE = 2
internal const val MAX_CLUSTER_ZOOM = 18.0

private const val TILE_SIZE_PX = 256.0
private const val ZOOM_BUCKET_STEP = 0.5
private const val MAX_MERCATOR_LATITUDE = 85.05112878
private const val CLUSTER_TAP_ANIMATION_MS = 800L
private const val FIT_ALL_PADDING_PX = 48

internal data class ClusteringSpot(
    val id: String,
    val name: String,
    val hubName: String,
    val position: GeoPoint,
)

internal data class GridCluster(
    val id: String,
    val center: GeoPoint,
    val spots: List<ClusteringSpot>,
) {
    val count: Int get() = spots.size
}

internal data class GridClusteringResult(
    val clusters: List<GridCluster>,
    val singles: List<ClusteringSpot>,
) {
    val displayedCount: Int get() = clusters.size + singles.size
}

private data class SpotHub(
    val hubName: String,
    val idPrefix: String,
    val center: GeoPoint,
    val count: Int,
    val spreadLatitude: Double,
    val spreadLongitude: Double,
)

// 東京〜渋谷〜新宿〜浅草の4拠点に計200件を散らした疑似データ。固定シードなので表示は再現する。
private val SPOT_HUBS = listOf(
    SpotHub("東京駅", "tokyo", GeoPoint(35.6812, 139.7671), count = 55, spreadLatitude = 0.008, spreadLongitude = 0.010),
    SpotHub("渋谷駅", "shibuya", GeoPoint(35.6580, 139.7016), count = 50, spreadLatitude = 0.007, spreadLongitude = 0.009),
    SpotHub("新宿駅", "shinjuku", GeoPoint(35.6895, 139.6917), count = 50, spreadLatitude = 0.009, spreadLongitude = 0.011),
    SpotHub("浅草駅", "asakusa", GeoPoint(35.7101, 139.8107), count = 45, spreadLatitude = 0.007, spreadLongitude = 0.009),
)

internal fun generateClusteringSpots(): List<ClusteringSpot> {
    val random = Random(13)
    return SPOT_HUBS.flatMap { hub ->
        List(hub.count) { indexInHub ->
            // 3つの一様乱数の平均で三角分布にし、駅周辺ほど密度が高くなるようにする
            fun triangular(): Double =
                (random.nextDouble() + random.nextDouble() + random.nextDouble()) / 3.0 * 2.0 - 1.0
            ClusteringSpot(
                id = "spot-${hub.idPrefix}-$indexInHub",
                name = "${hub.hubName} スポット ${String.format(Locale.US, "%02d", indexInHub + 1)}",
                hubName = hub.hubName,
                position = GeoPoint(
                    hub.center.latitude + triangular() * hub.spreadLatitude,
                    hub.center.longitude + triangular() * hub.spreadLongitude,
                ),
            )
        }
    }
}

internal fun zoomBucket(zoom: Double): Double =
    floor(zoom / ZOOM_BUCKET_STEP) * ZOOM_BUCKET_STEP

// 1セル分の経度幅（度）。ズームが1上がるごとに半分になる。
internal fun cellSizeDegrees(zoom: Double): Double {
    val worldSizePx = TILE_SIZE_PX * 2.0.pow(zoomBucket(zoom))
    return CLUSTER_CELL_PX * 360.0 / worldSizePx
}

private data class GridCellKey(val cellX: Long, val cellY: Long)

// Web Mercator のピクセル座標へ投影する。タイルサイズ256px換算なので、
// 緯度による伸縮を含めて画面上の見え方とセルが対応する。
private fun pixelCoordinates(point: GeoPoint, bucketZoom: Double): Pair<Double, Double> {
    val worldSizePx = TILE_SIZE_PX * 2.0.pow(bucketZoom)
    val x = (point.longitude + 180.0) / 360.0 * worldSizePx
    val clampedLatitude = point.latitude.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
    val latitudeRad = Math.toRadians(clampedLatitude)
    val y = (1.0 - ln(tan(latitudeRad) + 1.0 / cos(latitudeRad)) / PI) / 2.0 * worldSizePx
    return x to y
}

// ズームを0.5刻みに丸めたうえでピクセルグリッドに割り付け、
// MIN_CLUSTER_SIZE 件以上のセルをクラスタ、残りを個別スポットにする。
// セル幅はピクセル基準なので、ズームインするとセルあたりの度幅が狭まり自然に展開する。
internal fun computeClustering(
    spots: List<ClusteringSpot>,
    zoom: Double,
    enabled: Boolean,
): GridClusteringResult {
    if (!enabled || spots.isEmpty()) {
        return GridClusteringResult(clusters = emptyList(), singles = spots)
    }
    val bucketZoom = zoomBucket(zoom)
    val cells = spots.groupBy { spot ->
        val (x, y) = pixelCoordinates(spot.position, bucketZoom)
        GridCellKey(
            cellX = floor(x / CLUSTER_CELL_PX).toLong(),
            cellY = floor(y / CLUSTER_CELL_PX).toLong(),
        )
    }
    val clusters = mutableListOf<GridCluster>()
    val singles = mutableListOf<ClusteringSpot>()
    for ((cell, members) in cells) {
        if (members.size >= MIN_CLUSTER_SIZE) {
            val center = GeoPoint(
                members.sumOf { it.position.latitude } / members.size,
                members.sumOf { it.position.longitude } / members.size,
            )
            clusters += GridCluster(
                id = "cluster-$bucketZoom-${cell.cellX}-${cell.cellY}",
                center = center,
                spots = members,
            )
        } else {
            singles += members
        }
    }
    return GridClusteringResult(clusters = clusters, singles = singles)
}

// クラスタの広がりが画面の約1タイル幅に収まるズームを目安にしつつ、
// 現在からの変化は +1〜+3 の範囲に収める（1タップで行き先を決め打ちしない）。
internal fun suggestedZoomForCluster(spots: List<ClusteringSpot>, currentZoom: Double): Double {
    if (spots.isEmpty() || currentZoom >= MAX_CLUSTER_ZOOM) {
        return currentZoom
    }
    val latitudeSpan = spots.maxOf { it.position.latitude } - spots.minOf { it.position.latitude }
    val centerLatitude = spots.sumOf { it.position.latitude } / spots.size
    val longitudeSpan = spots.maxOf { it.position.longitude } - spots.minOf { it.position.longitude }
    val effectiveLongitudeSpan = longitudeSpan * cos(Math.toRadians(centerLatitude))
    val span = max(latitudeSpan, effectiveLongitudeSpan)
    if (span <= 1e-9) {
        return minOf(currentZoom + 2.0, MAX_CLUSTER_ZOOM)
    }
    val fitZoom = log2(360.0 / span)
    return fitZoom.coerceIn(
        minimumValue = minOf(currentZoom + 1.0, MAX_CLUSTER_ZOOM),
        maximumValue = minOf(currentZoom + 3.0, MAX_CLUSTER_ZOOM),
    )
}

private fun boundsOf(points: List<GeoPoint>): GeoRectBounds {
    val bounds = GeoRectBounds()
    points.forEach { bounds.extend(it) }
    return bounds
}

private fun hubColor(hubName: String): Color = when (hubName) {
    "東京駅" -> Color(0xFFE60012)
    "渋谷駅" -> Color(0xFF1976D2)
    "新宿駅" -> Color(0xFFEF6C00)
    "浅草駅" -> Color(0xFF2E7D32)
    else -> Color(0xFF37474F)
}

private fun formatClusterCount(count: Int): String = when {
    count >= 1_000 -> "1k+"
    count >= 100 -> "100+"
    else -> count.toString()
}

// 件数バッジ付きクラスタアイコン。CircleIcon（1.3.1）にはラベル指定が無いため、
// 件数を label に入れた ColorDefaultIcon で代用し、件数帯で色と大きさを変える。
private fun clusterIcon(count: Int): ColorDefaultIcon {
    val fillColor = when {
        count >= 50 -> Color(0xFFD32F2F)
        count >= 10 -> Color(0xFFEF6C00)
        else -> Color(0xFF1976D2)
    }
    val scale = when {
        count >= 50 -> 1.35f
        count >= 10 -> 1.2f
        else -> 1.05f
    }
    return ColorDefaultIcon(
        fillColor = fillColor,
        strokeColor = Color.White,
        strokeWidth = 2.dp,
        scale = scale,
        label = formatClusterCount(count),
        labelTextColor = Color.White,
        labelTextSize = if (count >= 100) 12.sp else 14.sp,
        labelStrokeColor = Color.Black,
    )
}

@Composable
fun MarkerClusteringScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var clusteringEnabled by remember { mutableStateOf(true) }
    var selectedSpotId by remember { mutableStateOf<String?>(null) }
    var lastClusterTap by remember { mutableStateOf<String?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    // いま表示中のプロバイダの State。カメラ操作はすべてこちらへ送る。
    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    val spots = remember { generateClusteringSpots() }

    // cameraPosition は Compose の MutableState 裏付け。読むだけでカメラ移動に再コンポーズされる。
    // クラスタ計算はズームを0.5刻みに丸めてから行うので、ピンチ中も毎フレーム再計算にはならない。
    val currentZoom = activeState.cameraPosition.zoom
    val bucketZoom = zoomBucket(currentZoom)
    val clustering = remember(spots, bucketZoom, clusteringEnabled) {
        computeClustering(spots, zoom = bucketZoom, enabled = clusteringEnabled)
    }

    // useOpenMobileMaps をキーに含めるのは、クラスタの onClick が activeState を捕まえるため。
    // プロバイダ切替後に古い（非表示側の）State へズーム命令を送らないようにする。
    val singleMarkerStates = remember(clustering, useOpenMobileMaps) {
        clustering.singles.map { spot ->
            MarkerState(
                position = spot.position,
                id = spot.id,
                extra = spot.id,
                icon = ColorDefaultIcon(
                    fillColor = hubColor(spot.hubName),
                    strokeColor = Color.White,
                    strokeWidth = 1.5.dp,
                    scale = 0.65f,
                ),
                onClick = { clicked ->
                    selectedSpotId = clicked.id
                    lastClusterTap = null
                },
            )
        }
    }

    val clusterMarkerStates = remember(clustering, useOpenMobileMaps) {
        clustering.clusters.map { cluster ->
            MarkerState(
                position = cluster.center,
                id = cluster.id,
                extra = cluster.id,
                icon = clusterIcon(cluster.count),
                zIndex = 10,
                onClick = {
                    val targetZoom = suggestedZoomForCluster(cluster.spots, currentZoom)
                    selectedSpotId = null
                    lastClusterTap =
                        "クラスタ ${cluster.count}件 をタップ → ズーム %.1f へ移動".format(Locale.US, targetZoom)
                    activeState.moveCameraTo(
                        MapCameraPosition(position = cluster.center, zoom = targetZoom),
                        durationMillis = CLUSTER_TAP_ANIMATION_MS,
                    )
                },
            )
        }
    }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す。
    // 個別スポットはバルク Markers、クラスタだけ zIndex 付きで個別に載せる。
    val mapContent: @Composable MapViewScope.() -> Unit = {
        if (singleMarkerStates.isNotEmpty()) {
            Markers(states = singleMarkerStates)
        }
        clusterMarkerStates.forEach { state -> Marker(state) }

        // 選択中のスポットがクラスタに飲まれて singles から外れたら吹き出しも消える
        singleMarkerStates.firstOrNull { it.id == selectedSpotId }?.let { marker ->
            val spot = spots.firstOrNull { it.id == marker.id }
            if (spot != null) {
                InfoBubble(marker = marker) {
                    Column {
                        Text(spot.name)
                        Text("${spot.hubName}周辺")
                        Text(
                            String.format(
                                Locale.US,
                                "%.4f, %.4f",
                                spot.position.latitude,
                                spot.position.longitude,
                            ),
                        )
                    }
                }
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
                onMapClick = { selectedSpotId = null },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { selectedSpotId = null },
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
                    String.format(
                        Locale.US,
                        "ズーム %.2f（グリッド幅 約 %.5f°）",
                        currentZoom,
                        cellSizeDegrees(currentZoom),
                    ),
                )
                Text(
                    "表示中 ${clustering.displayedCount}件 / 全 ${spots.size}件" +
                        "（クラスタ ${clustering.clusters.size} / 個別 ${clustering.singles.size}）",
                )
                Text(
                    "クラスタリング: ${if (clusteringEnabled) "ON" else "OFF"} / " +
                        "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                )
                lastClusterTap?.let { message ->
                    Text(message)
                }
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
                Text("クラスタをタップでズームイン、個別マーカーをタップで詳細表示")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("クラスタリング")
                    Switch(
                        checked = clusteringEnabled,
                        onCheckedChange = { checked ->
                            clusteringEnabled = checked
                            selectedSpotId = null
                            if (!checked) {
                                lastClusterTap = null
                            }
                        },
                    )
                    Text(if (clusteringEnabled) "ON" else "OFF")
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            selectedSpotId = null
                            activeState.fitBounds(
                                boundsOf(spots.map { it.position }),
                                padding = FIT_ALL_PADDING_PX,
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("全体を表示")
                    }
                    Button(
                        onClick = {
                            activeState.moveCameraTo(
                                MapCameraPosition(
                                    position = GeoPoint(35.6812, 139.7671),
                                    zoom = 12.5,
                                ),
                                durationMillis = CLUSTER_TAP_ANIMATION_MS,
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("初期位置へ")
                    }
                }
            }
        }
    }
}
