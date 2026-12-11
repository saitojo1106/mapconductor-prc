package com.example.mapconductorprc.demos

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.info.InfoBubbleCustom
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.features.GeoPoint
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

private val INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6860, 139.7700),
    zoom = 13.5,
)

internal enum class BubbleDisplayMode {
    SINGLE,
    MULTIPLE,
}

internal enum class BubbleStyle {
    STANDARD,
    CARD,
    CUSTOM,
}

internal data class BubblePlace(
    val id: String,
    val name: String,
    val shortLabel: String,
    val position: GeoPoint,
    val accentColor: Color,
    val badge: String?,
    val tags: List<String>,
    val description: String,
    val detail: String,
)

internal val BUBBLE_PLACES: List<BubblePlace> = listOf(
    BubblePlace(
        id = "tokyo",
        name = "東京駅",
        shortLabel = "東京",
        position = GeoPoint(35.6812, 139.7671),
        accentColor = Color(0xFFE60012),
        badge = "新幹線",
        tags = listOf("JR山手線", "東海道線", "丸の内"),
        description = "日本の玄関口。大規模な駅ビルと丸の内側の赤レンガ駅舎",
        detail = "地下街・駅ナカ商業施設が広く、乗り換え導線が複雑。タクシー乗り場は丸の内側と八重洲側で分かれる。",
    ),
    BubblePlace(
        id = "otemachi",
        name = "大手町駅",
        shortLabel = "大手町",
        position = GeoPoint(35.6876, 139.7657),
        accentColor = Color(0xFF1976D2),
        badge = "乗換駅",
        tags = listOf("千代田線", "半蔵門線", "東西線"),
        description = "オフィスビルの地下に広がる大きな乗換ターミナル",
        detail = "5路線が乗り入れる。コンコースが広く、出口番号だけで距離感がつかみにくい点に注意。",
    ),
    BubblePlace(
        id = "kanda",
        name = "神田駅",
        shortLabel = "神田",
        position = GeoPoint(35.6918, 139.7709),
        accentColor = Color(0xFF2E7D32),
        badge = null,
        tags = listOf("JR山手線", "銀座線", "古書店街"),
        description = "ガード下の飲食店と古書店街が残る下町情緒の駅",
        detail = "南北で印象が異なる。西口側はオフィスと神田川、東口側は電気街に近い。",
    ),
    BubblePlace(
        id = "akihabara",
        name = "秋葉原駅",
        shortLabel = "秋葉原",
        position = GeoPoint(35.6984, 139.7731),
        accentColor = Color(0xFFEF6C00),
        badge = "電気街",
        tags = listOf("JR山手線", "日比谷線", "UDX"),
        description = "家電量販店とサブカルチャーの店舗が集まる地区",
        detail = "駅前広場はUDX側と電気街側で動線が分かれる。週末は人流が大きく変わる。",
    ),
    BubblePlace(
        id = "nihonbashi",
        name = "日本橋駅",
        shortLabel = "日本橋",
        position = GeoPoint(35.6834, 139.7745),
        accentColor = Color(0xFF6A1B9A),
        badge = null,
        tags = listOf("銀座線", "東西線", "三越前"),
        description = "老舗百貨店と金融機関が並ぶビジネス街の中心",
        detail = "日本橋交差点からは東京駅まで徒歩圏内。地下通路が各ビルをつないでいる。",
    ),
    BubblePlace(
        id = "yurakucho",
        name = "有楽町駅",
        shortLabel = "有楽町",
        position = GeoPoint(35.6752, 139.7633),
        accentColor = Color(0xFF00838F),
        badge = "高架下",
        tags = listOf("JR山手線", "有楽町線", "日比谷"),
        description = "高架下の飲食店街と国際フォーラムが近い駅",
        detail = "高架下店舗は線路沿いに続き、出口によって雰囲気が大きく変わる。",
    ),
)

private val IMPERIAL_PALACE_POINT = GeoPoint(35.6850, 139.7528)

// SINGLE では同じマーカーを再タップすると閉じ、別のマーカーなら置き換える。
// MULTIPLE ではタップした吹き出しの追加／削除を切り替える。
internal fun toggleBubbleSelection(
    selected: List<String>,
    placeId: String,
    mode: BubbleDisplayMode,
): List<String> = when (mode) {
    BubbleDisplayMode.SINGLE ->
        if (selected == listOf(placeId)) emptyList() else listOf(placeId)

    BubbleDisplayMode.MULTIPLE ->
        if (placeId in selected) selected - placeId else selected + placeId
}

internal fun reduceToSingle(selected: List<String>): List<String> = selected.takeLast(1)

@Composable
fun InfoBubbleScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var displayMode by remember { mutableStateOf(BubbleDisplayMode.SINGLE) }
    var bubbleStyle by remember { mutableStateOf(BubbleStyle.CARD) }
    // タップ順を保持する。複数→単一への切替では最後に開いた吹き出しを残す。
    val selectedIds = remember { mutableStateListOf<String>() }
    val expandedIds = remember { mutableStateListOf<String>() }
    val favoriteIds = remember { mutableStateListOf<String>() }
    var showAnchorBubble by remember { mutableStateOf(false) }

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

    fun moveHere(place: BubblePlace) {
        activeState.moveCameraTo(
            MapCameraPosition(position = place.position, zoom = 16.0),
            durationMillis = 800L,
        )
    }

    val placeMarkers = remember {
        BUBBLE_PLACES.map { place ->
            place to MarkerState(
                position = place.position,
                id = place.id,
                icon = ColorDefaultIcon(
                    fillColor = place.accentColor,
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    label = place.shortLabel,
                    labelTextColor = Color.White,
                    labelTextSize = 15.sp,
                    labelStrokeColor = Color.Black,
                ),
                onClick = { clicked ->
                    val next = toggleBubbleSelection(selectedIds.toList(), clicked.id, displayMode)
                    selectedIds.clear()
                    selectedIds.addAll(next)
                },
            )
        }
    }

    fun switchMode(mode: BubbleDisplayMode) {
        displayMode = mode
        if (mode == BubbleDisplayMode.SINGLE) {
            val reduced = reduceToSingle(selectedIds.toList())
            selectedIds.clear()
            selectedIds.addAll(reduced)
        }
    }

    fun closeBubble(placeId: String) {
        selectedIds.remove(placeId)
    }

    @Composable
    fun richContent(place: BubblePlace, dark: Boolean) {
        val expanded = place.id in expandedIds
        val favorite = place.id in favoriteIds
        val starColor by animateColorAsState(
            targetValue = if (favorite) Color(0xFFFFC107) else Color.Gray,
            label = "favoriteStar",
        )
        val textColor = if (dark) Color.White else MaterialTheme.colorScheme.onSurface
        val subTextColor = if (dark) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
        Column(modifier = Modifier.animateContentSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                place.badge?.let { badge ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = place.accentColor,
                    ) {
                        Text(
                            badge,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                TextButton(
                    onClick = {
                        if (favorite) favoriteIds.remove(place.id) else favoriteIds.add(place.id)
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text(if (favorite) "★" else "☆", color = starColor, fontSize = 20.sp)
                }
            }
            Text(
                place.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = textColor,
            )
            place.tags.chunked(2).forEach { rowTags ->
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    rowTags.forEach { tag ->
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (dark) {
                                Color.White.copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        ) {
                            Text(
                                tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = textColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            Text(
                place.description,
                style = MaterialTheme.typography.bodySmall,
                color = subTextColor,
                modifier = Modifier.padding(top = 6.dp),
            )
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(modifier = Modifier.padding(top = 6.dp)) {
                    Text(
                        place.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = subTextColor,
                    )
                    Text(
                        String.format(Locale.US, "%.4f, %.4f", place.position.latitude, place.position.longitude),
                        style = MaterialTheme.typography.labelSmall,
                        color = subTextColor,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        if (expanded) expandedIds.remove(place.id) else expandedIds.add(place.id)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Text(if (expanded) "詳細を閉じる" else "詳細", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { moveHere(place) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = place.accentColor,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("ここへ移動", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = { closeBubble(place.id) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("閉じる", style = MaterialTheme.typography.labelMedium, color = subTextColor)
                }
            }
        }
    }

    // 地図に載せるものはプロバイダに関係なく一度だけ書き、どちらの MapView にも渡す
    val mapContent: @Composable MapViewScope.() -> Unit = {
        placeMarkers.forEach { (place, marker) -> Marker(marker) }

        // 吹き出しは marker.id をキーにコレクタへ登録されるため、
        // 選択中のマーカーごとに1件ずつ合成すればそのまま複数同時表示になる。
        selectedIds.toList().forEach { placeId ->
            val entry = placeMarkers.firstOrNull { it.first.id == placeId } ?: return@forEach
            val (place, marker) = entry
            when (bubbleStyle) {
                BubbleStyle.STANDARD -> InfoBubble(marker = marker) {
                    Column(modifier = Modifier.width(180.dp)) {
                        Text(place.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(place.description, style = MaterialTheme.typography.bodySmall)
                        Text(
                            String.format(Locale.US, "%.4f, %.4f", place.position.latitude, place.position.longitude),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        TextButton(onClick = { closeBubble(place.id) }) {
                            Text("閉じる")
                        }
                    }
                }

                BubbleStyle.CARD -> InfoBubble(
                    marker = marker,
                    bubbleColor = Color.White,
                    borderColor = place.accentColor,
                    borderWidth = 2.dp,
                    contentPadding = 12.dp,
                    cornerRadius = 16.dp,
                    tailSize = 12.dp,
                ) {
                    Box(modifier = Modifier.width(240.dp)) {
                        richContent(place, dark = false)
                    }
                }

                BubbleStyle.CUSTOM -> InfoBubbleCustom(
                    marker = marker,
                    tailOffset = Offset(0.5f, 1.0f),
                ) {
                    Column(modifier = Modifier.width(240.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(place.accentColor)
                                .padding(12.dp),
                        ) {
                            richContent(place, dark = true)
                        }
                        Canvas(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .width(20.dp)
                                .height(10.dp),
                        ) {
                            val path = Path().apply {
                                moveTo(0f, 0f)
                                lineTo(size.width, 0f)
                                lineTo(size.width / 2f, size.height)
                                close()
                            }
                            drawPath(path, color = place.accentColor)
                        }
                    }
                }
            }
        }

        if (showAnchorBubble) {
            InfoBubble(
                position = IMPERIAL_PALACE_POINT,
                bubbleColor = Color(0xFFE8F5E9),
                borderColor = Color(0xFF2E7D32),
                borderWidth = 1.dp,
                cornerRadius = 8.dp,
                tailSize = 10.dp,
            ) {
                Column(modifier = Modifier.width(180.dp)) {
                    Text("皇居（ピンなし）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "GeoPoint 版 InfoBubble。マーカーを介さず座標へ直接置く",
                        style = MaterialTheme.typography.bodySmall,
                    )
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

    val selectedNames = selectedIds.mapNotNull { id -> BUBBLE_PLACES.firstOrNull { it.id == id }?.name }

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onMapClick = { selectedIds.clear() },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { selectedIds.clear() },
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
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "InfoBubble: ${if (displayMode == BubbleDisplayMode.SINGLE) "単一表示" else "複数表示"}" +
                        " / 見た目: ${bubbleStyle.name}",
                )
                Text(
                    "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"} / " +
                        "表示中: ${selectedIds.size}件" +
                        if (selectedNames.isNotEmpty()) "（${selectedNames.joinToString("・")}）" else "",
                    style = MaterialTheme.typography.bodySmall,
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
                .padding(12.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("マーカーをタップで吹き出し開閉。地図タップで全て閉じる")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { switchMode(BubbleDisplayMode.SINGLE) },
                        modifier = Modifier.weight(1f),
                        contentPadding = INFO_BUTTON_PADDING,
                        colors = modeButtonColors(active = displayMode == BubbleDisplayMode.SINGLE),
                    ) {
                        Text("単一表示", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { switchMode(BubbleDisplayMode.MULTIPLE) },
                        modifier = Modifier.weight(1f),
                        contentPadding = INFO_BUTTON_PADDING,
                        colors = modeButtonColors(active = displayMode == BubbleDisplayMode.MULTIPLE),
                    ) {
                        Text("複数表示", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BubbleStyle.entries.forEach { style ->
                        Button(
                            onClick = { bubbleStyle = style },
                            modifier = Modifier.weight(1f),
                            contentPadding = INFO_BUTTON_PADDING,
                            colors = modeButtonColors(active = bubbleStyle == style),
                        ) {
                            Text(
                                when (style) {
                                    BubbleStyle.STANDARD -> "標準"
                                    BubbleStyle.CARD -> "カード"
                                    BubbleStyle.CUSTOM -> "カスタム"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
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
                            selectedIds.clear()
                            selectedIds.addAll(BUBBLE_PLACES.map { it.id })
                        },
                        enabled = displayMode == BubbleDisplayMode.MULTIPLE,
                        modifier = Modifier.weight(1f),
                        contentPadding = INFO_BUTTON_PADDING,
                    ) {
                        Text("すべて表示", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { selectedIds.clear() },
                        enabled = selectedIds.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        contentPadding = INFO_BUTTON_PADDING,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text("すべて閉じる", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    Button(
                        onClick = { showAnchorBubble = !showAnchorBubble },
                        modifier = Modifier.weight(1.2f),
                        contentPadding = INFO_BUTTON_PADDING,
                        colors = modeButtonColors(active = showAnchorBubble),
                    ) {
                        Text("ピンなし", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun modeButtonColors(active: Boolean) = if (active) {
    ButtonDefaults.buttonColors()
} else {
    ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private val INFO_BUTTON_PADDING = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
