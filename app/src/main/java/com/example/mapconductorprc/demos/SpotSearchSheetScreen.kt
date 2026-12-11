package com.example.mapconductorprc.demos

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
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
    position = GeoPoint(35.6860, 139.7500),
    zoom = 12.5,
)

internal const val SPOT_FOCUS_ZOOM = 15.5

internal enum class SpotCategory(
    val label: String,
    val shortLabel: String,
    val color: Color,
) {
    CAFE("カフェ", "珈", Color(0xFF8D6E63)),
    PARK("公園", "公", Color(0xFF2E7D32)),
    MUSEUM("美術館", "美", Color(0xFF6A1B9A)),
    STATION("駅", "駅", Color(0xFF1565C0)),
}

internal data class Spot(
    val id: String,
    val name: String,
    val category: SpotCategory,
    val position: GeoPoint,
    val description: String,
    val tags: List<String>,
    val rating: Double,
)

// 東京周辺の12スポット。カフェ4・公園3・美術館3・駅2の4カテゴリ。
internal val SPOT_SEARCH_SPOTS: List<Spot> = listOf(
    Spot(
        id = "cafe-ranburu",
        name = "カフェ・ド・ランブル",
        category = SpotCategory.CAFE,
        position = GeoPoint(35.6717, 139.7650),
        description = "銀座の路地裏にある老舗喫茶。琥珀色の珈琲と静かなカウンター",
        tags = listOf("銀座", "喫茶店", "珈琲"),
        rating = 4.4,
    ),
    Spot(
        id = "cafe-bluebottle",
        name = "ブルーボトルコーヒー 清澄白河",
        category = SpotCategory.CAFE,
        position = GeoPoint(35.6817, 139.7996),
        description = "倉庫を改装したロースタリー。浅煎りのシングルオリジンが並ぶ",
        tags = listOf("清澄白河", "ロースタリー", "浅煎り"),
        rating = 4.2,
    ),
    Spot(
        id = "cafe-koseto",
        name = "茶房 古瀬戸",
        category = SpotCategory.CAFE,
        position = GeoPoint(35.6955, 139.7627),
        description = "神田のビル2階。サイフォンで淹れる珈琲と自家製ケーキ",
        tags = listOf("神田", "サイフォン", "ケーキ"),
        rating = 4.3,
    ),
    Spot(
        id = "cafe-tsubakiya",
        name = "椿屋珈琲店 銀座本店",
        category = SpotCategory.CAFE,
        position = GeoPoint(35.6710, 139.7700),
        description = "大正ロマンの内装で知られる銀座の珈琲店。カツサンドも名物",
        tags = listOf("銀座", "大正ロマン", "カツサンド"),
        rating = 4.0,
    ),
    Spot(
        id = "park-yoyogi",
        name = "代々木公園",
        category = SpotCategory.PARK,
        position = GeoPoint(35.6717, 139.6949),
        description = "原宿に隣接する都立公園。芝生広場とランニングコースが広がる",
        tags = listOf("原宿", "芝生", "ランニング"),
        rating = 4.5,
    ),
    Spot(
        id = "park-ueno",
        name = "上野恩賜公園",
        category = SpotCategory.PARK,
        position = GeoPoint(35.7156, 139.7745),
        description = "博物館・美術館・動物園が集まる文化の森。春は桜の名所",
        tags = listOf("上野", "桜", "動物園"),
        rating = 4.5,
    ),
    Spot(
        id = "park-shinjuku-gyoen",
        name = "新宿御苑",
        category = SpotCategory.PARK,
        position = GeoPoint(35.6852, 139.7100),
        description = "新宿の中心に広がる庭園。芝生と温室、四季の植栽が見どころ",
        tags = listOf("新宿", "庭園", "温室"),
        rating = 4.6,
    ),
    Spot(
        id = "museum-tnm",
        name = "東京国立博物館",
        category = SpotCategory.MUSEUM,
        position = GeoPoint(35.7188, 139.7765),
        description = "日本最古の博物館。本館の日本美術と東洋館のコレクション",
        tags = listOf("上野", "日本美術", "国宝"),
        rating = 4.6,
    ),
    Spot(
        id = "museum-nact",
        name = "国立新美術館",
        category = SpotCategory.MUSEUM,
        position = GeoPoint(35.6655, 139.7265),
        description = "ガラスカーテンウォールが印象的な企画展専門の美術館",
        tags = listOf("六本木", "企画展", "建築"),
        rating = 4.3,
    ),
    Spot(
        id = "museum-mot",
        name = "東京都現代美術館",
        category = SpotCategory.MUSEUM,
        position = GeoPoint(35.6803, 139.8055),
        description = "木場公園に隣接。現代アートのコレクションと巨大な企画展示室",
        tags = listOf("清澄白河", "現代アート", "木場公園"),
        rating = 4.3,
    ),
    Spot(
        id = "station-tokyo",
        name = "東京駅",
        category = SpotCategory.STATION,
        position = GeoPoint(35.6812, 139.7671),
        description = "赤レンガ駅舎と丸の内・八重洲の地下街。新幹線の起点",
        tags = listOf("丸の内", "新幹線", "駅ビル"),
        rating = 4.4,
    ),
    Spot(
        id = "station-harajuku",
        name = "原宿駅",
        category = SpotCategory.STATION,
        position = GeoPoint(35.6702, 139.7026),
        description = "竹下通りと表参道に挟まれた小さな駅。明治神宮の最寄り",
        tags = listOf("表参道", "竹下通り", "明治神宮"),
        rating = 4.1,
    ),
)

internal data class SpotFilterSelection(
    val category: SpotCategory?,
    val query: String,
)

private fun Spot.matchesQuery(query: String): Boolean =
    name.contains(query, ignoreCase = true) ||
        description.contains(query, ignoreCase = true) ||
        tags.any { it.contains(query, ignoreCase = true) }

internal fun filterSpots(
    spots: List<Spot>,
    category: SpotCategory?,
    query: String,
): List<Spot> {
    val keyword = query.trim()
    return spots.filter { spot ->
        (category == null || spot.category == category) &&
            (keyword.isEmpty() || spot.matchesQuery(keyword))
    }
}

// マーカータップ時に、そのスポットが必ずカード一覧へ現れるフィルタへ寄せる。
// カテゴリで弾かれていればカテゴリを合わせ、キーワードで弾かれていればキーワードを消す。
internal fun ensureSpotVisible(
    spots: List<Spot>,
    category: SpotCategory?,
    query: String,
    spotId: String,
): SpotFilterSelection {
    val spot = spots.firstOrNull { it.id == spotId }
        ?: return SpotFilterSelection(category, query)
    if (filterSpots(listOf(spot), category, query).isNotEmpty()) {
        return SpotFilterSelection(category, query)
    }
    val nextCategory = if (category != null && category != spot.category) spot.category else category
    val nextQuery = if (filterSpots(listOf(spot), nextCategory, query).isEmpty()) "" else query
    return SpotFilterSelection(nextCategory, nextQuery)
}

internal fun indexOfSpot(spots: List<Spot>, spotId: String): Int =
    spots.indexOfFirst { it.id == spotId }

internal fun categoryCounts(spots: List<Spot>): Map<SpotCategory, Int> =
    SpotCategory.entries.associateWith { category -> spots.count { it.category == category } }

// すでに寄っている場合はユーザーのズームを尊重し、引いていれば寄りの倍率まで上げる。
internal fun focusZoom(currentZoom: Double): Double =
    if (currentZoom >= SPOT_FOCUS_ZOOM) currentZoom else SPOT_FOCUS_ZOOM

internal class SpotSearchController(private val spots: List<Spot>) {
    var category by mutableStateOf<SpotCategory?>(null)
        private set
    var query by mutableStateOf("")
        private set
    var selectedId by mutableStateOf<String?>(null)
        private set

    val visibleSpots: List<Spot>
        get() = filterSpots(spots, category, query)

    val selectedSpot: Spot?
        get() = selectedId?.let { id -> spots.firstOrNull { it.id == id } }

    fun updateQuery(value: String) {
        query = value
    }

    fun selectCategory(value: SpotCategory?) {
        category = value
    }

    fun select(spotId: String?) {
        selectedId = spotId
    }

    fun clearSelection() {
        selectedId = null
    }

    // マーカータップ: フィルタを寄せてから、一覧上の新しい位置を返す。
    fun selectFromMap(spotId: String): Int {
        val next = ensureSpotVisible(spots, category, query, spotId)
        category = next.category
        query = next.query
        selectedId = spotId
        return indexOfSpot(visibleSpots, spotId)
    }

    fun clearSelectionIfHidden() {
        val id = selectedId ?: return
        if (visibleSpots.none { it.id == id }) selectedId = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotSearchSheetScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var pendingScrollId by remember { mutableStateOf<String?>(null) }
    val controller = remember { SpotSearchController(SPOT_SEARCH_SPOTS) }
    val cardListState = rememberLazyListState()

    val sheetState = rememberStandardBottomSheetState(
        initialValue = SheetValue.PartiallyExpanded,
        skipHiddenState = true,
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)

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

    val visibleSpots = controller.visibleSpots
    val selectedSpot = controller.selectedSpot
    val category = controller.category

    fun onMarkerTap(spotId: String) {
        controller.selectFromMap(spotId)
        pendingScrollId = spotId
    }

    fun focusSpot(spot: Spot) {
        controller.select(spot.id)
        activeState.moveCameraTo(
            MapCameraPosition(
                position = spot.position,
                zoom = focusZoom(activeState.cameraPosition.zoom),
            ),
            durationMillis = 650L,
        )
    }

    val markers: Map<String, MarkerState> = remember {
        SPOT_SEARCH_SPOTS.associate { spot ->
            spot.id to MarkerState(
                position = spot.position,
                id = spot.id,
                icon = ColorDefaultIcon(
                    fillColor = spot.category.color,
                    strokeColor = Color.White,
                    strokeWidth = 2.dp,
                    label = spot.category.shortLabel,
                    labelTextColor = Color.White,
                    labelTextSize = 12.sp,
                    labelStrokeColor = Color.Black,
                ),
                onClick = { clicked -> onMarkerTap(clicked.id) },
            )
        }
    }

    // マーカータップでフィルタが変わったとき、その新しい一覧の位置へカルーセルを寄せる
    LaunchedEffect(controller.category, controller.query, pendingScrollId) {
        val id = pendingScrollId ?: return@LaunchedEffect
        val index = indexOfSpot(controller.visibleSpots, id)
        if (index >= 0) {
            sheetState.expand()
            cardListState.animateScrollToItem(index)
            pendingScrollId = null
        }
    }

    // フィルタで選択中スポットが外れたら、吹き出しも閉じる
    LaunchedEffect(controller.category, controller.query) {
        controller.clearSelectionIfHidden()
    }

    // プロバイダを切り替えたら、いま見ているカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        visibleSpots.forEach { spot ->
            markers[spot.id]?.let { marker -> Marker(marker) }
        }

        val marker = selectedSpot
            ?.takeIf { spot -> visibleSpots.any { it.id == spot.id } }
            ?.let { spot -> markers[spot.id] }
        if (selectedSpot != null && marker != null) {
            InfoBubble(
                marker = marker,
                bubbleColor = MaterialTheme.colorScheme.surface,
                borderColor = selectedSpot.category.color,
                borderWidth = 2.dp,
                contentPadding = 12.dp,
                cornerRadius = 14.dp,
                tailSize = 10.dp,
            ) {
                Column(modifier = Modifier.width(210.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = selectedSpot.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = selectedSpot.category.color,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = String.format(Locale.US, "★ %.1f", selectedSpot.rating),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = selectedSpot.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = selectedSpot.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }

    BottomSheetScaffold(
        modifier = modifier,
        scaffoldState = scaffoldState,
        sheetPeekHeight = 292.dp,
        sheetContainerColor = MaterialTheme.colorScheme.surface,
        sheetDragHandle = { BottomSheetDefaults.DragHandle() },
        sheetContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "店舗・スポット検索",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (selectedSpot != null) "選択中: ${selectedSpot.name}"
                        else "${visibleSpots.size} / ${SPOT_SEARCH_SPOTS.size} 件",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedTextField(
                    value = controller.query,
                    onValueChange = controller::updateQuery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    placeholder = { Text("店名・タグ・説明で検索") },
                    singleLine = true,
                    trailingIcon = {
                        if (controller.query.isNotEmpty()) {
                            TextButton(onClick = { controller.updateQuery("") }) {
                                Text("クリア")
                            }
                        }
                    },
                )

                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = controller.category == null,
                            onClick = { controller.selectCategory(null) },
                            label = { Text("すべて ${SPOT_SEARCH_SPOTS.size}") },
                        )
                    }
                    items(SpotCategory.entries, key = { it.name }) { category ->
                        FilterChip(
                            selected = controller.category == category,
                            onClick = {
                                controller.selectCategory(
                                    if (controller.category == category) null else category,
                                )
                            },
                            label = {
                                Text("${category.label} ${categoryCounts(SPOT_SEARCH_SPOTS)[category] ?: 0}")
                            },
                        )
                    }
                }

                if (visibleSpots.isEmpty()) {
                    Text(
                        text = "条件に合うスポットがありません。キーワードかカテゴリを変えてください。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 28.dp),
                    )
                } else {
                    LazyRow(
                        state = cardListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        items(visibleSpots, key = { it.id }) { spot ->
                            SpotCard(
                                spot = spot,
                                selected = controller.selectedId == spot.id,
                                onClick = { focusSpot(spot) },
                            )
                        }
                    }
                }

                SpotDetailPanel(
                    spot = selectedSpot,
                    onFocus = { spot -> focusSpot(spot) },
                    onClose = { controller.clearSelection() },
                )
            }
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (useOpenMobileMaps) {
                OpenMobileMapsMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = openMobileMapsState,
                    onMapClick = { controller.clearSelection() },
                    content = mapContent,
                )
            } else {
                MapLibreMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = mapLibreState,
                    onMapClick = { controller.clearSelection() },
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
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 2.dp,
                shadowElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "マーカー ${visibleSpots.size} 件 / " +
                                if (category == null) "すべて" else category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    ) {
                        Text(
                            text = if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotCard(
    spot: Spot,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.width(232.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = spot.category.color,
                ) {
                    Text(
                        text = spot.category.shortLabel,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = spot.category.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = String.format(Locale.US, "★ %.1f", spot.rating),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = spot.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = spot.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SpotDetailPanel(
    spot: Spot?,
    onFocus: (Spot) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 132.dp)
            .padding(top = 12.dp),
    ) {
        AnimatedVisibility(visible = spot != null) {
            spot?.let { selected ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "選択中: ${selected.name}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${selected.category.label} / " +
                            String.format(
                                Locale.US,
                                "%.4f, %.4f",
                                selected.position.latitude,
                                selected.position.longitude,
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = selected.tags.joinToString("・"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Row(
                        modifier = Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { onFocus(selected) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("地図の中心へ", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = onClose) {
                            Text("吹き出しを閉じる", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        if (spot == null) {
            Text(
                text = "上のカードをタップすると地図が移動して吹き出しを表示します。地図のマーカーをタップすると、" +
                    "そのカードまで自動スクロールし、カテゴリも合わせます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
