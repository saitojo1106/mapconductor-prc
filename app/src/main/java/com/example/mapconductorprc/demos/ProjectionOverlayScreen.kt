package com.example.mapconductorprc.demos

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapCapability
import com.mapconductor.core.map.MapCapabilityStatus
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.projection.WebMercatorScreenProjection
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)

private val INITIAL_CAMERA = MapCameraPosition(
    position = TOKYO_STATION,
    zoom = 14.5,
)

private const val PROJECTION_EARTH_RADIUS_METERS = 6_371_000.0

internal fun formatLatLng(point: GeoPointInterface?): String =
    if (point == null) {
        "—"
    } else {
        String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude)
    }

internal fun projectionDistanceMeters(a: GeoPointInterface, b: GeoPointInterface): Double {
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2 * PROJECTION_EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

private fun projectionCapabilityLabel(state: MapViewStateInterface<*>): String {
    val status = state.serviceRegistry.capabilityStatus(MapCapability.ScreenProjectionSync)
    return when (status) {
        MapCapabilityStatus.Supported -> "Supported（宣言あり）"
        is MapCapabilityStatus.Degraded -> "Degraded: ${status.reason}"
        is MapCapabilityStatus.Approximated -> "Approximated: ${status.reason}"
        is MapCapabilityStatus.Unsupported -> "Unsupported: ${status.reason}"
        MapCapabilityStatus.Unknown -> "未宣言（Unknown）"
    }
}

@Composable
fun ProjectionOverlayScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    val pins = remember { mutableStateListOf<MarkerState>() }
    var pinSeq by remember { mutableIntStateOf(0) }
    var containerSizePx by remember { mutableStateOf(IntSize.Zero) }
    var badgeSizePx by remember { mutableStateOf(IntSize.Zero) }
    var projectionTick by remember { mutableIntStateOf(0) }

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

    val trackedMarkerState = remember {
        MarkerState(
            position = TOKYO_STATION,
            id = "tracked-tokyo",
            icon = ColorDefaultIcon(
                fillColor = Color(0xFFFF6D00),
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "追従",
                labelTextColor = Color.White,
                labelTextSize = 13.sp,
            ),
        )
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Marker(trackedMarkerState)
        pins.forEach { pin -> Marker(pin) }
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    // getMapViewHolder() は MutableState ではないため、地図準備完了を Compose が検知できない。
    // Holder が現れるまでフレームを待ち、現れたら tick を上げて投影を再計算させる。
    LaunchedEffect(useOpenMobileMaps) {
        val targetState = if (useOpenMobileMaps) openMobileMapsState else mapLibreState
        while (targetState.getMapViewHolder() == null) {
            withFrameNanos { }
        }
        projectionTick += 1
    }

    // cameraPosition は MutableState 裏付けなので、読むだけでカメラ移動に追従して再コンポーズされる。
    // 投影計算（Holder 経由）はこの再コンポーズ時に同期で呼ぶのが 1.3.1 の想定利用に近い
    // （ライブラリ内部の InfoBubble / マーカーアニメーション層も配置時に toScreenOffset を呼ぶ）。
    // Holder 準備／カメラ停止のタイミングでも再計算させるための手動 tick（読み取りで再コンポーズ対象になる）
    val ignoredProjectionTick = projectionTick
    val camera = activeState.cameraPosition
    val holder = activeState.getMapViewHolder()
    val sizeKnown = containerSizePx.width > 0 && containerSizePx.height > 0
    val centreOffset = if (sizeKnown) {
        Offset(containerSizePx.width / 2f, containerSizePx.height / 2f)
    } else {
        null
    }
    // MapLibre 実装は runCatching なし（未準備時に例外があり得る）ため、呼び出し側で安全側に倒す。
    val centreFromHolder = centreOffset?.let { offset ->
        try {
            holder?.fromScreenOffsetSync(offset)
        } catch (e: Exception) {
            null
        }
    }
    // Holder が取れるまでの間は core の純数学投影で代用する（ベアリング対応／チルト・パディングは無視）。
    val centreFromFallback = centreOffset?.let { offset ->
        WebMercatorScreenProjection.fromScreenOffset(
            offset = offset,
            camera = camera,
            widthPx = containerSizePx.width.toFloat(),
            heightPx = containerSizePx.height.toFloat(),
        )
    }
    val centrePoint = centreFromHolder ?: centreFromFallback
    val centreSource = when {
        centreFromHolder != null -> "Holder.fromScreenOffsetSync"
        centreFromFallback != null -> "WebMercatorScreenProjection（純数学フォールバック）"
        else -> "取得不可"
    }

    val trackedPin = pins.lastOrNull()
    val trackedPoint: GeoPointInterface = trackedPin?.position ?: TOKYO_STATION
    val trackedLabel = trackedPin?.let { "ピン #${it.extra}" } ?: "固定マーカー（東京駅）"
    val trackedFromHolder = try {
        holder?.toScreenOffset(trackedPoint)
    } catch (e: Exception) {
        null
    }
    val trackedFromFallback = if (sizeKnown) {
        WebMercatorScreenProjection.toScreenOffset(
            position = trackedPoint,
            camera = camera,
            widthPx = containerSizePx.width.toFloat(),
            heightPx = containerSizePx.height.toFloat(),
        )
    } else {
        null
    }
    val trackedOffset = trackedFromHolder ?: trackedFromFallback
    val trackedSource = when {
        trackedFromHolder != null -> "Holder.toScreenOffset"
        trackedFromFallback != null -> "WebMercatorScreenProjection（純数学フォールバック）"
        else -> "取得不可"
    }
    val trackedOnScreen = trackedOffset != null && sizeKnown &&
        trackedOffset.x >= 0f && trackedOffset.x <= containerSizePx.width.toFloat() &&
        trackedOffset.y >= 0f && trackedOffset.y <= containerSizePx.height.toFloat()

    fun addPinAtCentre() {
        val point = centrePoint ?: return
        pinSeq += 1
        val seq = pinSeq
        pins += MarkerState(
            position = GeoPoint(point.latitude, point.longitude),
            id = "centre-pin-$seq",
            extra = seq,
            icon = ColorDefaultIcon(
                fillColor = Color(0xFF1976D2),
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "#$seq",
                labelTextColor = Color.White,
                labelTextSize = 13.sp,
            ),
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSizePx = it },
    ) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onCameraMoveEnd = { projectionTick += 1 },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onCameraMoveEnd = { projectionTick += 1 },
                content = mapContent,
            )
        }

        // 画面中央のクロスヘア。ポインタインプットを持たないので地図ジェスチャを奪わない。
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centre = Offset(size.width / 2f, size.height / 2f)
            val radius = 36.dp.toPx()
            val tick = 14.dp.toPx()
            drawCircle(
                color = Color.Black.copy(alpha = 0.55f),
                radius = radius + 2.dp.toPx(),
                center = centre,
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = Color(0xFFD32F2F),
                radius = radius,
                center = centre,
                style = Stroke(width = 2.dp.toPx()),
            )
            listOf(Color.Black.copy(alpha = 0.55f), Color(0xFFD32F2F)).forEachIndexed { index, color ->
                val width = if (index == 0) 4.dp.toPx() else 2.dp.toPx()
                drawLine(color, Offset(centre.x - radius - tick, centre.y), Offset(centre.x - radius, centre.y), strokeWidth = width)
                drawLine(color, Offset(centre.x + radius, centre.y), Offset(centre.x + radius + tick, centre.y), strokeWidth = width)
                drawLine(color, Offset(centre.x, centre.y - radius - tick), Offset(centre.x, centre.y - radius), strokeWidth = width)
                drawLine(color, Offset(centre.x, centre.y + radius), Offset(centre.x, centre.y + radius + tick), strokeWidth = width)
            }
            drawCircle(color = Color(0xFFD32F2F), radius = 3.dp.toPx(), center = centre)
        }

        // 追従対象マーカーの画面座標から左上を決める Compose バッジ（マーカーの上に表示）
        if (trackedOnScreen) {
            val badgeOffset = checkNotNull(trackedOffset)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset {
                        IntOffset(
                            x = (badgeOffset.x - badgeSizePx.width / 2f).roundToInt(),
                            y = (badgeOffset.y - badgeSizePx.height - 8.dp.roundToPx()).roundToInt(),
                        )
                    },
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xFFFF6D00),
                    shadowElevation = 4.dp,
                    modifier = Modifier.onSizeChanged { badgeSizePx = it },
                ) {
                    Text(
                        text = "追従中: $trackedLabel",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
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
                    text = "画面中央（クロスヘア）の緯度経度: ${formatLatLng(centrePoint)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "取得元: $centreSource",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "カメラ中心: ${formatLatLng(camera.position)} / " +
                        String.format(Locale.US, "ズーム %.2f", camera.zoom),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (centrePoint != null) {
                    Text(
                        text = "カメラ中心との差: " +
                            String.format(Locale.US, "%.1fm", projectionDistanceMeters(camera.position, centrePoint)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "追従対象: $trackedLabel（${formatLatLng(trackedPoint)}）",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = if (trackedOffset != null && sizeKnown) {
                        "画面座標: (${trackedOffset.x.roundToInt()}px, ${trackedOffset.y.roundToInt()}px) / " +
                            "${if (trackedOnScreen) "画面内" else "画面外"} / $trackedSource"
                    } else {
                        "画面座標: 取得不可 / $trackedSource"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"} / " +
                        "ScreenProjectionSync: ${projectionCapabilityLabel(activeState)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                Text(
                    text = "地図を動かすとクロスヘア直下の座標がリアルタイムに変わります。" +
                        "「ここにピンを打つ」で中央の地点にピンを追加し、オレンジのバッジがそのピンへ追従します。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { addPinAtCentre() },
                        enabled = centrePoint != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("ここにピンを打つ")
                    }
                    Button(
                        onClick = {
                            activeState.moveCameraTo(
                                MapCameraPosition(position = TOKYO_STATION, zoom = 14.5),
                                durationMillis = 800L,
                            )
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text("東京駅を表示")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            pins.clear()
                            if (trackedPin != null) {
                                pinSeq = 0
                            }
                        },
                        enabled = pins.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("ピンをクリア (${pins.size}件)")
                    }
                }
            }
        }
    }
}
