package com.example.mapconductorprc.demos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

// Issue #27 の UDF デモ。ViewModel は MapConductor の MapViewState / Compose / Android API を
// 一切持たず、UiState（StateFlow）と UiEffect（SharedFlow）だけで画面と通信する。
// 「いまのカメラ位置」を VM が知らないのが要点で、寄りズームの最終調整は画面（ブリッジ側）が行う。

internal const val UDF_FOCUS_ZOOM = 15.5
internal const val UDF_CAMERA_ANIMATION_MS = 650L
internal const val UDF_FIT_PADDING_PX = 64
internal const val UDF_CAMERA_LOG_LIMIT = 5

internal data class UdfLatLng(
    val latitude: Double,
    val longitude: Double,
)

internal data class UdfBounds(
    val minLatitude: Double,
    val maxLatitude: Double,
    val minLongitude: Double,
    val maxLongitude: Double,
)

internal enum class UdfSpotCategory(val label: String) {
    CAFE("カフェ"),
    PARK("公園"),
    MUSEUM("美術館"),
    STATION("駅"),
}

internal data class UdfSpot(
    val id: String,
    val name: String,
    val category: UdfSpotCategory,
    val position: UdfLatLng,
    val description: String,
    val rating: Double,
)

internal val UDF_SPOTS: List<UdfSpot> = listOf(
    UdfSpot(
        id = "udf-cafe-ranburu",
        name = "カフェ・ド・ランブル",
        category = UdfSpotCategory.CAFE,
        position = UdfLatLng(35.6717, 139.7650),
        description = "銀座の路地裏にある老舗喫茶。琥珀色の珈琲と静かなカウンター",
        rating = 4.4,
    ),
    UdfSpot(
        id = "udf-cafe-kanda",
        name = "茶房 古瀬戸",
        category = UdfSpotCategory.CAFE,
        position = UdfLatLng(35.6955, 139.7627),
        description = "神田のビル2階。サイフォンで淹れる珈琲と自家製ケーキ",
        rating = 4.3,
    ),
    UdfSpot(
        id = "udf-park-yoyogi",
        name = "代々木公園",
        category = UdfSpotCategory.PARK,
        position = UdfLatLng(35.6717, 139.6949),
        description = "原宿に隣接する都立公園。芝生広場とランニングコースが広がる",
        rating = 4.5,
    ),
    UdfSpot(
        id = "udf-park-ueno",
        name = "上野恩賜公園",
        category = UdfSpotCategory.PARK,
        position = UdfLatLng(35.7156, 139.7745),
        description = "博物館・美術館・動物園が集まる文化の森。春は桜の名所",
        rating = 4.5,
    ),
    UdfSpot(
        id = "udf-museum-tnm",
        name = "東京国立博物館",
        category = UdfSpotCategory.MUSEUM,
        position = UdfLatLng(35.7188, 139.7765),
        description = "日本最古の博物館。本館の日本美術と東洋館のコレクション",
        rating = 4.6,
    ),
    UdfSpot(
        id = "udf-museum-nact",
        name = "国立新美術館",
        category = UdfSpotCategory.MUSEUM,
        position = UdfLatLng(35.6655, 139.7265),
        description = "ガラスカーテンウォールが印象的な企画展専門の美術館",
        rating = 4.3,
    ),
    UdfSpot(
        id = "udf-station-tokyo",
        name = "東京駅",
        category = UdfSpotCategory.STATION,
        position = UdfLatLng(35.6812, 139.7671),
        description = "赤レンガ駅舎と丸の内・八重洲の地下街。新幹線の起点",
        rating = 4.4,
    ),
    UdfSpot(
        id = "udf-station-harajuku",
        name = "原宿駅",
        category = UdfSpotCategory.STATION,
        position = UdfLatLng(35.6702, 139.7026),
        description = "竹下通りと表参道に挟まれた小さな駅。明治神宮の最寄り",
        rating = 4.1,
    ),
)

internal data class UdfUiState(
    val spots: List<UdfSpot> = UDF_SPOTS,
    val category: UdfSpotCategory? = null,
    val query: String = "",
    val selectedSpotId: String? = null,
    val provider: MapProvider = MapProvider.MAPLIBRE,
    val cameraLog: List<String> = emptyList(),
) {
    // 保存するのではなく毎回導出する。フィルタと一覧の不整合（古いキャッシュ）が起きない。
    val visibleSpots: List<UdfSpot>
        get() = filterUdfSpots(spots, category, query)

    val selectedSpot: UdfSpot?
        get() = selectedSpotId?.let { id -> spots.firstOrNull { it.id == id } }
}

// ワンショットイベント。State に混ぜると回転のたびに再実行されてしまうため、別系統で届ける。
internal sealed interface UdfUiEffect {
    data class MoveCamera(
        val position: UdfLatLng,
        val zoom: Double,
        val durationMillis: Long,
    ) : UdfUiEffect

    data class FitBounds(
        val bounds: UdfBounds,
        val paddingPx: Int,
    ) : UdfUiEffect

    data class ShowMessage(val text: String) : UdfUiEffect
}

internal fun filterUdfSpots(
    spots: List<UdfSpot>,
    category: UdfSpotCategory?,
    query: String,
): List<UdfSpot> {
    val keyword = query.trim()
    return spots.filter { spot ->
        (category == null || spot.category == category) &&
            (keyword.isEmpty() || spot.matchesUdfQuery(keyword))
    }
}

private fun UdfSpot.matchesUdfQuery(keyword: String): Boolean =
    name.contains(keyword, ignoreCase = true) ||
        description.contains(keyword, ignoreCase = true)

internal data class UdfFilterSelection(
    val category: UdfSpotCategory?,
    val query: String,
)

// マーカータップ時、そのスポットが必ず一覧に現れるフィルタへ寄せる。
internal fun ensureUdfSpotVisible(
    spots: List<UdfSpot>,
    category: UdfSpotCategory?,
    query: String,
    spotId: String,
): UdfFilterSelection {
    val spot = spots.firstOrNull { it.id == spotId }
        ?: return UdfFilterSelection(category, query)
    if (filterUdfSpots(listOf(spot), category, query).isNotEmpty()) {
        return UdfFilterSelection(category, query)
    }
    val nextCategory = if (category != null && category != spot.category) spot.category else category
    val nextQuery = if (filterUdfSpots(listOf(spot), nextCategory, query).isEmpty()) "" else query
    return UdfFilterSelection(nextCategory, nextQuery)
}

internal fun boundsOfUdfPoints(points: List<UdfLatLng>): UdfBounds? {
    if (points.isEmpty()) return null
    return UdfBounds(
        minLatitude = points.minOf { it.latitude },
        maxLatitude = points.maxOf { it.latitude },
        minLongitude = points.minOf { it.longitude },
        maxLongitude = points.maxOf { it.longitude },
    )
}

internal fun formatUdfCameraLog(latitude: Double, longitude: Double, zoom: Double): String =
    String.format(Locale.US, "カメラ停止: %.4f, %.4f / z%.2f", latitude, longitude, zoom)

internal class UdfMapViewModel : ViewModel() {

    private val mutableUiState = MutableStateFlow(UdfUiState())
    val uiState: StateFlow<UdfUiState> = mutableUiState.asStateFlow()

    // replay = 0: 消費済みのカメラ移動を回転後の新しい収集者へ再配送しない。
    // extraBufferCapacity: 画面がまだ LaunchedEffect に入る前の発火を取りこぼさない。
    private val mutableEffects = MutableSharedFlow<UdfUiEffect>(
        replay = 0,
        extraBufferCapacity = 64,
    )
    val effects: SharedFlow<UdfUiEffect> = mutableEffects.asSharedFlow()

    fun onCategorySelected(category: UdfSpotCategory?) {
        mutableUiState.update { state ->
            state.copy(category = category).clearedSelectionIfHidden()
        }
    }

    fun onQueryChanged(query: String) {
        mutableUiState.update { state ->
            state.copy(query = query).clearedSelectionIfHidden()
        }
    }

    // 一覧タップ: 選択してカメラ移動を要求する。フィルタには触らない。
    fun onSpotSelected(spotId: String) {
        val spot = mutableUiState.value.spots.firstOrNull { it.id == spotId } ?: return
        mutableUiState.update { it.copy(selectedSpotId = spotId) }
        emitMoveCamera(spot)
    }

    // マーカータップ: フィルタで隠れていたらフィルタを寄せてから選択し、カメラを動かす。
    fun onMarkerClicked(spotId: String) {
        val state = mutableUiState.value
        val spot = state.spots.firstOrNull { it.id == spotId } ?: return
        val nextFilter = ensureUdfSpotVisible(state.spots, state.category, state.query, spotId)
        mutableUiState.update { current ->
            current.copy(
                category = nextFilter.category,
                query = nextFilter.query,
                selectedSpotId = spotId,
            )
        }
        emitMoveCamera(spot)
    }

    fun onFitBoundsClicked() {
        val visible = mutableUiState.value.visibleSpots
        val bounds = boundsOfUdfPoints(visible.map { it.position })
        if (bounds == null) {
            emitEffect(UdfUiEffect.ShowMessage("表示中のスポットがありません"))
        } else {
            emitEffect(UdfUiEffect.FitBounds(bounds = bounds, paddingPx = UDF_FIT_PADDING_PX))
        }
    }

    fun onProviderSelected(provider: MapProvider) {
        if (mutableUiState.value.provider == provider) return
        mutableUiState.update { it.copy(provider = provider) }
        emitEffect(UdfUiEffect.ShowMessage("${provider.label} に切り替えました"))
    }

    // 画面からの上向き通知（onCameraMoveEnd）。ログは UiState に載せるので回転後も残る。
    fun onCameraIdle(latitude: Double, longitude: Double, zoom: Double) {
        val entry = formatUdfCameraLog(latitude, longitude, zoom)
        mutableUiState.update { state ->
            state.copy(cameraLog = (state.cameraLog + entry).takeLast(UDF_CAMERA_LOG_LIMIT))
        }
    }

    // 地図タップは吹き出しを閉じるだけ。カメラ移動などの Effect を返さない。
    fun onMapClicked() {
        mutableUiState.update { it.copy(selectedSpotId = null) }
    }

    fun onClearSelection() {
        mutableUiState.update { it.copy(selectedSpotId = null) }
    }

    private fun UdfUiState.clearedSelectionIfHidden(): UdfUiState {
        val id = selectedSpotId ?: return this
        return if (visibleSpots.any { it.id == id }) this else copy(selectedSpotId = null)
    }

    private fun emitMoveCamera(spot: UdfSpot) {
        emitEffect(
            UdfUiEffect.MoveCamera(
                position = spot.position,
                zoom = UDF_FOCUS_ZOOM,
                durationMillis = UDF_CAMERA_ANIMATION_MS,
            ),
        )
    }

    private fun emitEffect(effect: UdfUiEffect) {
        viewModelScope.launch { mutableEffects.emit(effect) }
    }
}
