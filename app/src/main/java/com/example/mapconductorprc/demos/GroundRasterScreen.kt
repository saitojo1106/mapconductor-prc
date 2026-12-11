package com.example.mapconductorprc.demos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.groundimage.GroundImage
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.raster.RasterLayer
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoRectBounds
import com.mapconductor.core.groundimage.GroundImageState
import com.mapconductor.core.map.AttributionRule
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.raster.RasterLayerSource
import com.mapconductor.core.raster.RasterLayerState
import com.mapconductor.core.raster.TileScheme
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale

private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)
private val IMPERIAL_PALACE_CENTER = GeoPoint(35.6850, 139.7525)

// 東京駅〜皇居エリアを覆う GroundImage の範囲（南西隅〜北東隅）
private val GROUND_BOUNDS = GeoRectBounds(
    southWest = GeoPoint(35.6700, 139.7400),
    northEast = GeoPoint(35.6950, 139.7800),
)

private val INITIAL_CAMERA = MapCameraPosition(
    // GROUND_BOUNDS の中心 (35.6825, 139.7600)。
    // GeoRectBounds.center は nullable なため、座標を直接指定する
    position = GeoPoint(35.6825, 139.7600),
    zoom = 13.5,
)

private enum class GsiTileType(
    val label: String,
    val tileId: String,
    val extension: String,
    val minZoom: Int,
    val maxZoom: Int,
) {
    Standard("標準地図", "std", "png", 2, 18),
    Pale("淡色地図", "pale", "png", 2, 18),
    SeamlessPhoto("写真", "seamlessphoto", "jpg", 2, 18),
    ;

    override fun toString(): String = label

    fun template(): String =
        "https://cyberjapandata.gsi.go.jp/xyz/$tileId/{z}/{x}/{y}.$extension"

    fun source(): RasterLayerSource.UrlTemplate = RasterLayerSource.UrlTemplate(
        template = template(),
        // 地理院タイルは 256px。既定値 512 のままでは解像度が合わないため明示する
        tileSize = 256,
        minZoom = minZoom,
        maxZoom = maxZoom,
        attributionRules = listOf(
            AttributionRule(attribution = "地理院タイル（国土地理院）"),
        ),
        scheme = TileScheme.XYZ,
    )
}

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

private fun formatPercent(opacity: Float): String =
    String.format(Locale.US, "%.0f%%", opacity.coerceIn(0f, 1f) * 100f)

// GroundImage 用の画像をアプリ内で生成する（リソース画像なしで完結するサンプルにする）。
// 半透明の地色＋斜線＋中央の円と十字＋ラベルを描くことで、
// 画像が地図上にどの範囲・どの向きで貼られているか一目で分かるようにしている。
private fun createGroundImageDrawable(context: Context): Drawable {
    val size = 1024
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    canvas.drawRect(
        0f,
        0f,
        size.toFloat(),
        size.toFloat(),
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(90, 255, 0, 128)
            style = Paint.Style.FILL
        },
    )

    val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(110, 255, 140, 0)
        strokeWidth = 36f
        style = Paint.Style.STROKE
    }
    var x = -size.toFloat()
    while (x < size * 2f) {
        canvas.drawLine(x, size.toFloat(), x + size * 0.5f, 0f, stripePaint)
        x += 160f
    }

    val center = size / 2f
    canvas.drawCircle(
        center,
        center,
        size * 0.28f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(200, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 18f
        },
    )
    canvas.drawLine(
        center - size * 0.38f,
        center,
        center + size * 0.38f,
        center,
        stripePaint,
    )
    canvas.drawLine(
        center,
        center - size * 0.38f,
        center,
        center + size * 0.38f,
        stripePaint,
    )
    canvas.drawRect(
        0f,
        0f,
        size.toFloat(),
        size.toFloat(),
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 24f
        },
    )

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 84f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText("DEMO", center, center - 110f, textPaint)
    val subTextPaint = Paint(textPaint).apply { textSize = 56f }
    canvas.drawText("東京駅〜皇居", center, center + 200f, subTextPaint)

    return BitmapDrawable(context.resources, bitmap)
}

@Composable
fun GroundRasterScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var selectedTile by remember { mutableStateOf(GsiTileType.Standard) }
    var groundImageVisible by remember { mutableStateOf(true) }
    var selectedMarker by remember { mutableStateOf<MarkerState?>(null) }
    val groundClickMessage = remember { mutableStateOf<String?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    // RasterLayerState の source / opacity / visible は Compose の snapshot state で持たれるため、
    // UI からプロパティを書き換えるだけで地図側に反映される
    val rasterLayerState = remember {
        RasterLayerState(
            source = GsiTileType.Standard.source(),
            opacity = 1.0f,
            visible = true,
            zIndex = 1,
            id = "gsi-raster",
        )
    }

    val context = LocalContext.current
    val groundImageState = remember(context) {
        GroundImageState(
            bounds = GROUND_BOUNDS,
            image = createGroundImageDrawable(context),
            opacity = 0.55f,
            tileSize = 512,
            clickable = true,
            id = "demo-ground-image",
            onClick = { event ->
                // GroundImageEvent.clicked は nullable なため、null のときは表示しない
                event.clicked?.let { clicked ->
                    groundClickMessage.value = String.format(
                        Locale.US,
                        "GroundImage タップ: %.4f, %.4f",
                        clicked.latitude,
                        clicked.longitude,
                    )
                }
            },
        )
    }

    val tokyoMarkerState = remember {
        MarkerState(
            position = TOKYO_STATION,
            id = "tokyo-station",
            onClick = { selectedMarker = it },
        )
    }
    val palaceMarkerState = remember {
        MarkerState(
            position = IMPERIAL_PALACE_CENTER,
            id = "imperial-palace",
            onClick = { selectedMarker = it },
        )
    }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す。
    // GroundImageState には visible プロパティがないため、ON/OFF は呼び出し自体で切り替える。
    val mapContent: @Composable MapViewScope.() -> Unit = {
        RasterLayer(rasterLayerState)
        if (groundImageVisible) {
            GroundImage(groundImageState)
        }
        Marker(tokyoMarkerState)
        Marker(palaceMarkerState)

        selectedMarker?.let { marker ->
            InfoBubble(marker = marker) {
                Text(
                    if (marker.id == tokyoMarkerState.id) "東京駅" else "皇居",
                )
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
                onMapClick = {
                    selectedMarker = null
                    groundClickMessage.value = null
                },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = {
                    selectedMarker = null
                    groundClickMessage.value = null
                },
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
                    "RasterLayer: $selectedTile (${formatPercent(rasterLayerState.opacity)}) / " +
                        "GroundImage: ${if (groundImageVisible) "ON" else "OFF"} " +
                        "(${formatPercent(groundImageState.opacity)})",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        modifier = Modifier.weight(1f),
                        contentPadding = GROUND_BUTTON_PADDING,
                    ) {
                        Text(
                            if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Text(
                        "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.weight(1.6f),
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Text(
                    text = "RasterLayer（地理院タイル）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GsiTileType.entries.forEach { tile ->
                        Button(
                            onClick = {
                                selectedTile = tile
                                rasterLayerState.source = tile.source()
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = GROUND_BUTTON_PADDING,
                            colors = selectionButtonColors(tile == selectedTile),
                        ) {
                            Text(
                                tile.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "不透明度 ${formatPercent(rasterLayerState.opacity)}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        modifier = Modifier.width(104.dp),
                    )
                    Slider(
                        value = rasterLayerState.opacity,
                        onValueChange = { rasterLayerState.opacity = it },
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = selectedTile.template(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "出典: 地理院タイル（国土地理院）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "GroundImage",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { groundImageVisible = true },
                        contentPadding = GROUND_BUTTON_PADDING,
                        colors = selectionButtonColors(groundImageVisible),
                    ) {
                        Text("表示", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { groundImageVisible = false },
                        contentPadding = GROUND_BUTTON_PADDING,
                        colors = selectionButtonColors(!groundImageVisible),
                    ) {
                        Text("非表示", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "不透明度 ${formatPercent(groundImageState.opacity)}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        modifier = Modifier.width(104.dp),
                    )
                    Slider(
                        value = groundImageState.opacity,
                        onValueChange = { groundImageState.opacity = it },
                        valueRange = 0f..1f,
                        enabled = groundImageVisible,
                        modifier = Modifier.weight(1f),
                    )
                }
                groundClickMessage.value?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

private val GROUND_BUTTON_PADDING = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
