package com.example.mapconductorprc.demos

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polygon.Polygon
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polygon.PolygonState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

private val INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6840, 139.7640),
    zoom = 13.5,
)

internal data class AreaPolygon(
    val id: String,
    val name: String,
    val description: String,
    val outer: List<GeoPoint>,
    val holes: List<List<GeoPoint>>,
    val strokeColor: Color,
    val focusPoint: GeoPoint,
)

internal enum class JudgementKind {
    INSIDE,
    IN_HOLE,
    OUTSIDE,
}

internal data class Judgement(
    val kind: JudgementKind,
    val area: AreaPolygon?,
)

// 皇居周辺の模式的なエリア。外周・穴とも [GeoPoint(latitude, longitude)] で定義し、
// リングは閉じていなくてよい（ライブラリ側で先頭点へ閉じられる）。
internal val AREAS: List<AreaPolygon> = listOf(
    AreaPolygon(
        id = "imperial-palace",
        name = "皇居エリア",
        description = "穴2つのドーナツ型。穴の中はエリア外として扱う",
        outer = listOf(
            GeoPoint(35.6950, 139.7460),
            GeoPoint(35.6950, 139.7640),
            GeoPoint(35.6750, 139.7640),
            GeoPoint(35.6750, 139.7460),
        ),
        holes = listOf(
            listOf(
                GeoPoint(35.6900, 139.7520),
                GeoPoint(35.6900, 139.7600),
                GeoPoint(35.6820, 139.7600),
                GeoPoint(35.6820, 139.7520),
            ),
            listOf(
                GeoPoint(35.6790, 139.7470),
                GeoPoint(35.6790, 139.7505),
                GeoPoint(35.6765, 139.7505),
                GeoPoint(35.6765, 139.7470),
            ),
        ),
        strokeColor = Color(0xFF2E7D32),
        focusPoint = GeoPoint(35.6930, 139.7560),
    ),
    AreaPolygon(
        id = "marunouchi",
        name = "東京駅・丸の内エリア",
        description = "穴なしの通常ポリゴン",
        outer = listOf(
            GeoPoint(35.6880, 139.7660),
            GeoPoint(35.6880, 139.7760),
            GeoPoint(35.6760, 139.7760),
            GeoPoint(35.6760, 139.7660),
        ),
        holes = emptyList(),
        strokeColor = Color(0xFFE60012),
        focusPoint = GeoPoint(35.6812, 139.7671),
    ),
    AreaPolygon(
        id = "hibiya",
        name = "日比谷・有楽町エリア",
        description = "中央に公園相当の穴がある",
        outer = listOf(
            GeoPoint(35.6740, 139.7540),
            GeoPoint(35.6740, 139.7660),
            GeoPoint(35.6660, 139.7660),
            GeoPoint(35.6660, 139.7540),
        ),
        holes = listOf(
            listOf(
                GeoPoint(35.6720, 139.7580),
                GeoPoint(35.6720, 139.7620),
                GeoPoint(35.6690, 139.7620),
                GeoPoint(35.6690, 139.7580),
            ),
        ),
        strokeColor = Color(0xFF1976D2),
        focusPoint = GeoPoint(35.6705, 139.7600),
    ),
    AreaPolygon(
        id = "nihonbashi",
        name = "日本橋エリア",
        description = "穴なし。丸の内エリアの北東隣",
        outer = listOf(
            GeoPoint(35.6960, 139.7780),
            GeoPoint(35.6960, 139.7880),
            GeoPoint(35.6860, 139.7880),
            GeoPoint(35.6860, 139.7780),
        ),
        holes = emptyList(),
        strokeColor = Color(0xFFEF6C00),
        focusPoint = GeoPoint(35.6910, 139.7830),
    ),
)

private class TestPoint(
    val label: String,
    val point: GeoPoint,
)

private val TEST_POINTS = listOf(
    TestPoint("皇居リング内", GeoPoint(35.6930, 139.7560)),
    TestPoint("皇居の穴の中", GeoPoint(35.6860, 139.7560)),
    TestPoint("東京駅エリア内", GeoPoint(35.6812, 139.7671)),
    TestPoint("日比谷の穴の中", GeoPoint(35.6705, 139.7600)),
    TestPoint("エリア外", GeoPoint(35.6930, 139.7720)),
)

// コアの PolygonManager.find と同じ巻き数（winding number）方式。
// 辺上の点は内側扱いにし、経度・緯度の平面で判定する（日付変更線またぎは扱わない）。
internal fun pointInRing(point: GeoPointInterface, ring: List<GeoPointInterface>): Boolean {
    if (ring.size < 3) {
        return false
    }
    val closedRing = if (ring.first() != ring.last()) ring + ring.first() else ring
    val testX = point.longitude
    val testY = point.latitude
    val eps = 1e-6
    var windingNumber = 0
    for (i in 0 until closedRing.size - 1) {
        val ax = closedRing[i].longitude
        val ay = closedRing[i].latitude
        val bx = closedRing[i + 1].longitude
        val by = closedRing[i + 1].latitude
        if (pointOnSegment(testX, testY, ax, ay, bx, by, eps)) {
            return true
        }
        if (ay <= testY) {
            if (by > testY && isLeft(ax, ay, bx, by, testX, testY) > 0) {
                windingNumber++
            }
        } else if (by <= testY && isLeft(ax, ay, bx, by, testX, testY) < 0) {
            windingNumber--
        }
    }
    return windingNumber != 0
}

private fun isLeft(
    ax: Double,
    ay: Double,
    bx: Double,
    by: Double,
    px: Double,
    py: Double,
): Double = (bx - ax) * (py - ay) - (by - ay) * (px - ax)

private fun pointOnSegment(
    px: Double,
    py: Double,
    ax: Double,
    ay: Double,
    bx: Double,
    by: Double,
    eps: Double,
): Boolean {
    val dx = bx - ax
    val dy = by - ay
    val cross = dx * (py - ay) - dy * (px - ax)
    val segLen = sqrt(dx * dx + dy * dy)
    if (abs(cross) > eps * max(1.0, segLen)) {
        return false
    }
    val dot = (px - ax) * (px - bx) + (py - ay) * (py - by)
    return dot <= eps * max(1.0, segLen)
}

// エリア内（外周内かつ全ての穴の外）> 穴の中（外周内かついずれかの穴の中）> エリア外 の順に判定する。
internal fun classifyPoint(point: GeoPointInterface, showHoles: Boolean): Judgement {
    var holeHit: Judgement? = null
    for (area in AREAS) {
        if (!pointInRing(point, area.outer)) {
            continue
        }
        val holes = if (showHoles) area.holes else emptyList()
        if (holes.any { hole -> pointInRing(point, hole) }) {
            if (holeHit == null) {
                holeHit = Judgement(JudgementKind.IN_HOLE, area)
            }
        } else {
            return Judgement(JudgementKind.INSIDE, area)
        }
    }
    return holeHit ?: Judgement(JudgementKind.OUTSIDE, null)
}

@Composable
fun PolygonHolesScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var selectedAreaId by remember { mutableStateOf<String?>(null) }
    var showHoles by remember { mutableStateOf(true) }
    var judgementPoint by remember { mutableStateOf<GeoPoint?>(null) }
    var pinSelected by remember { mutableStateOf(false) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    // ポリゴンのタップはコアのヒットテスト（穴の中は外周内でも対象外）が
    // PolygonEvent として配送する。ここでは選択と判定ピンの設置だけ行う。
    val basePolygonStates = remember {
        AREAS.associateBy(
            keySelector = { area -> area.id },
            valueTransform = { area ->
                PolygonState(
                    points = area.outer,
                    holes = area.holes,
                    id = area.id,
                    strokeColor = area.strokeColor,
                    strokeWidth = 2.dp,
                    fillColor = area.strokeColor.copy(alpha = 0.28f),
                    zIndex = 1,
                    onClick = { event ->
                        selectedAreaId = area.id
                        judgementPoint = GeoPoint(event.clicked.latitude, event.clicked.longitude)
                        pinSelected = false
                    },
                )
            },
        )
    }

    // 選択ハイライトと穴の表示切替は copy() で新しい State を作って反映する。
    // id は引き継がれるため、プロバイダ側は同じポリゴンの更新として扱う。
    val polygonStates = remember(selectedAreaId, showHoles) {
        AREAS.map { area ->
            val selected = area.id == selectedAreaId
            basePolygonStates.getValue(area.id).copy(
                holes = if (showHoles) area.holes else emptyList(),
                fillColor = area.strokeColor.copy(alpha = if (selected) 0.55f else 0.28f),
                strokeColor = area.strokeColor,
                strokeWidth = if (selected) 4.dp else 2.dp,
            )
        }
    }

    val judgement = judgementPoint?.let { classifyPoint(it, showHoles) }
    val judgementText = when (judgement?.kind) {
        JudgementKind.INSIDE -> "エリア内: ${judgement.area?.name}"
        JudgementKind.IN_HOLE -> "穴の中: ${judgement.area?.name} の穴"
        JudgementKind.OUTSIDE -> "エリア外"
        null -> "地図をタップしてください"
    }
    val selectedArea = AREAS.firstOrNull { it.id == selectedAreaId }

    val pinState = remember(judgementPoint) {
        judgementPoint?.let { point ->
            MarkerState(
                position = point,
                id = "judgement-pin",
                icon = ColorDefaultIcon(
                    fillColor = Color(0xFF6A1B9A),
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                ),
                onClick = { pinSelected = true },
            )
        }
    }

    // 穴の中・エリア外のタップはポリゴンの onClick が発火せず地図クリックとして届く。
    fun handleMapTap(point: GeoPoint) {
        pinSelected = false
        judgementPoint = point
        selectedAreaId = classifyPoint(point, showHoles).area?.id
    }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す
    val mapContent: @Composable MapViewScope.() -> Unit = {
        polygonStates.forEach { state -> Polygon(state) }
        pinState?.let { pin ->
            Marker(pin)
            if (pinSelected) {
                InfoBubble(marker = pin) {
                    Column {
                        Text(judgementText)
                        Text(
                            String.format(
                                Locale.US,
                                "%.4f, %.4f",
                                pin.position.latitude,
                                pin.position.longitude,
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
                onMapClick = { point -> handleMapTap(point) },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { point -> handleMapTap(point) },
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
                    "穴あき ${AREAS.size}エリア / " +
                        "${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = if (selectedArea != null) {
                        "選択中: ${selectedArea.name}（${selectedArea.description}）"
                    } else {
                        "選択中: なし"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    text = judgementText,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
                judgementPoint?.let { point ->
                    Text(
                        text = String.format(Locale.US, "%.4f, %.4f", point.latitude, point.longitude),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    contentPadding = POLYGON_BUTTON_PADDING,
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
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    "ポリゴン内タップ=選択、穴の中・外=判定のみ。ピンで吹き出し表示",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { showHoles = !showHoles },
                        modifier = Modifier.weight(1f),
                        contentPadding = POLYGON_BUTTON_PADDING,
                        colors = if (showHoles) {
                            ButtonDefaults.buttonColors()
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    ) {
                        Text(
                            if (showHoles) "穴を表示中" else "穴を非表示",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            judgementPoint = null
                            pinSelected = false
                            selectedAreaId = null
                        },
                        enabled = judgementPoint != null || selectedAreaId != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = POLYGON_BUTTON_PADDING,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(
                            "判定をリセット",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = "判定テスト地点",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                TEST_POINTS.chunked(3).forEach { rowPoints ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowPoints.forEach { testPoint ->
                            Button(
                                onClick = { handleMapTap(testPoint.point) },
                                modifier = Modifier.weight(1f),
                                contentPadding = POLYGON_BUTTON_PADDING,
                            ) {
                                Text(
                                    testPoint.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                )
                            }
                        }
                        repeat(3 - rowPoints.size) {
                            Box(modifier = Modifier.weight(1f))
                        }
                    }
                }
                Text(
                    text = "エリアへ移動",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AREAS.forEach { area ->
                        Button(
                            onClick = {
                                selectedAreaId = area.id
                                activeState.moveCameraTo(
                                    MapCameraPosition(position = area.focusPoint, zoom = 15.0),
                                    durationMillis = 800L,
                                )
                            },
                            contentPadding = POLYGON_BUTTON_PADDING,
                            colors = if (area.id == selectedAreaId) {
                                ButtonDefaults.buttonColors()
                            } else {
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        ) {
                            Text(
                                area.name,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private val POLYGON_BUTTON_PADDING = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
