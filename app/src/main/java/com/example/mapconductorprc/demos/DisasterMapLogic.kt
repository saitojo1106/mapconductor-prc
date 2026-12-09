package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.features.GeoRectBounds
import java.util.Locale
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// 防災マップ画面の純粋ロジック。Compose / Android API に依存させず JVM テストで検証する。
// データは東京都の避難所・広域避難場所などの公開情報を模した「オープンデータ風」デモデータセット。
// 実運用では assets/tokyo_disaster_spots.json と同じ形式の GeoJSON を差し替えて使う想定。

internal const val DISASTER_EARTH_RADIUS_METERS = 6_371_008.8

// 徒歩速度の仮定。80 m/分 = 4.8 km/h（やや速めの通常歩行）。
internal const val DISASTER_WALKING_SPEED_METERS_PER_MINUTE = 80.0

internal enum class DisasterCategory(
    val label: String,
    val shortLabel: String,
    val jsonKey: String,
) {
    SHELTER("避難所", "避", "shelter"),
    WIDE_AREA("広域避難場所", "広", "wide_area"),
    AED("AED", "AED", "aed"),
    STATION("駅", "駅", "station"),
    ;
}

// JSON の category 値（"shelter" 等）からカテゴリへ。不明なキーは null。
internal fun disasterCategoryFromKey(key: String): DisasterCategory? {
    val normalized = key.trim().lowercase()
    return DisasterCategory.entries.firstOrNull { it.jsonKey == normalized }
}

internal data class DisasterSpot(
    val id: String,
    val name: String,
    val category: DisasterCategory,
    val position: GeoPoint,
    val description: String,
    val address: String,
)

// 最寄り探索の対象。指定避難所と広域避難場所の両方を「逃げ込み先」として扱う。
internal val DISASTER_EVACUATION_CATEGORIES: Set<DisasterCategory> = setOf(
    DisasterCategory.SHELTER,
    DisasterCategory.WIDE_AREA,
)

// 基準地点のプリセット。GPS が使えないデモでも「現在地」を切り替えて最寄り探索を試せるようにする。
internal enum class DisasterOriginPreset(
    val label: String,
    val latitude: Double,
    val longitude: Double,
) {
    TOKYO_STATION("東京駅", 35.6812, 139.7671),
    IMPERIAL_PALACE_EAST("皇居東御苑", 35.6863, 139.7592),
    HIBIYA_PARK_SOUTH("日比谷公園南口", 35.6715, 139.7560),
    ;

    val position: GeoPoint
        get() = GeoPoint(latitude, longitude)
}

// 東京駅〜皇居周辺のデモデータセット 17件（避難所5・広域避難場所4・AED4・駅4）。
// assets/tokyo_disaster_spots.json と内容を揃えてある（ユニットテストで id のズレを検出する）。
internal val DISASTER_SPOTS: List<DisasterSpot> = listOf(
    DisasterSpot(
        id = "shelter-nihonbashi-es",
        name = "日本橋小学校",
        category = DisasterCategory.SHELTER,
        position = GeoPoint(35.6868, 139.7728),
        description = "指定避難所（小学校）。発災時は施設の案内に従う",
        address = "中央区日本橋本石町周辺",
    ),
    DisasterSpot(
        id = "shelter-marunouchi-es",
        name = "丸の内小学校",
        category = DisasterCategory.SHELTER,
        position = GeoPoint(35.6798, 139.7628),
        description = "指定避難所（小学校）。東京駅丸の内口から近い",
        address = "千代田区丸の内周辺",
    ),
    DisasterSpot(
        id = "shelter-kanda-es",
        name = "神田小学校",
        category = DisasterCategory.SHELTER,
        position = GeoPoint(35.6932, 139.7688),
        description = "指定避難所（小学校）。神田駅南側の落ち着いた立地",
        address = "千代田区神田周辺",
    ),
    DisasterSpot(
        id = "shelter-ginza-es",
        name = "銀座小学校",
        category = DisasterCategory.SHELTER,
        position = GeoPoint(35.6728, 139.7688),
        description = "指定避難所（小学校）。銀座エリアの避難拠点",
        address = "中央区銀座周辺",
    ),
    DisasterSpot(
        id = "shelter-bancho-es",
        name = "番町小学校",
        category = DisasterCategory.SHELTER,
        position = GeoPoint(35.6862, 139.7408),
        description = "指定避難所（小学校）。皇居の西側、半蔵門方面の拠点",
        address = "千代田区番町周辺",
    ),
    DisasterSpot(
        id = "wide-hibiya-park",
        name = "日比谷公園",
        category = DisasterCategory.WIDE_AREA,
        position = GeoPoint(35.6738, 139.7548),
        description = "広域避難場所に指定された都立公園。広い芝生広場がある",
        address = "千代田区日比谷公園1-2",
    ),
    DisasterSpot(
        id = "wide-imperial-gaien",
        name = "皇居外苑",
        category = DisasterCategory.WIDE_AREA,
        position = GeoPoint(35.6852, 139.7572),
        description = "広域避難場所。和田倉門前から東御苑方面へ続く広場",
        address = "千代田区皇居外苑",
    ),
    DisasterSpot(
        id = "wide-kitanomaru",
        name = "北の丸公園",
        category = DisasterCategory.WIDE_AREA,
        position = GeoPoint(35.6912, 139.7518),
        description = "広域避難場所。皇居北側の公園で武道館がある",
        address = "千代田区北の丸公園",
    ),
    DisasterSpot(
        id = "wide-ueno-park",
        name = "上野恩賜公園",
        category = DisasterCategory.WIDE_AREA,
        position = GeoPoint(35.7156, 139.7745),
        description = "広域避難場所。上野エリアの大規模な避難スペース",
        address = "台東区上野公園",
    ),
    DisasterSpot(
        id = "aed-tokyo-station",
        name = "東京駅（丸の内口）AED",
        category = DisasterCategory.AED,
        position = GeoPoint(35.6816, 139.7646),
        description = "東京駅構内のAED設置想定地点（デモデータ）",
        address = "千代田区丸の内1丁目",
    ),
    DisasterSpot(
        id = "aed-imperial-east",
        name = "皇居東御苑入口 AED",
        category = DisasterCategory.AED,
        position = GeoPoint(35.6855, 139.7560),
        description = "東御苑入口付近のAED設置想定地点（デモデータ）",
        address = "千代田区千代田1丁目",
    ),
    DisasterSpot(
        id = "aed-hibiya-park",
        name = "日比谷公園管理事務所 AED",
        category = DisasterCategory.AED,
        position = GeoPoint(35.6742, 139.7565),
        description = "日比谷公園の管理施設側AED想定地点（デモデータ）",
        address = "千代田区日比谷公園",
    ),
    DisasterSpot(
        id = "aed-nihonbashi-station",
        name = "日本橋駅コンコース AED",
        category = DisasterCategory.AED,
        position = GeoPoint(35.6836, 139.7742),
        description = "日本橋駅構内のAED設置想定地点（デモデータ）",
        address = "中央区日本橋周辺",
    ),
    DisasterSpot(
        id = "station-tokyo",
        name = "東京駅",
        category = DisasterCategory.STATION,
        position = GeoPoint(35.6812, 139.7671),
        description = "山手線・中央線・東海道新幹線の接続駅",
        address = "千代田区丸の内1丁目",
    ),
    DisasterSpot(
        id = "station-yurakucho",
        name = "有楽町駅",
        category = DisasterCategory.STATION,
        position = GeoPoint(35.6752, 139.7633),
        description = "山手線・京浜東北線の駅",
        address = "千代田区有楽町2丁目",
    ),
    DisasterSpot(
        id = "station-otemachi",
        name = "大手町駅",
        category = DisasterCategory.STATION,
        position = GeoPoint(35.6876, 139.7657),
        description = "丸ノ内線・東西線などの駅",
        address = "千代田区大手町1丁目",
    ),
    DisasterSpot(
        id = "station-kanda",
        name = "神田駅",
        category = DisasterCategory.STATION,
        position = GeoPoint(35.6918, 139.7709),
        description = "山手線・中央総武線の駅",
        address = "千代田区鍛冶町周辺",
    ),
)

// 2点間の球面距離（ハバーサイン公式）。地球は半径 6,371,008.8m の球とみなす。
internal fun disasterDistanceMeters(
    from: GeoPointInterface,
    to: GeoPointInterface,
): Double {
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * DISASTER_EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

// 直線距離から徒歩目安（分）を切り上げで見積もる。負の距離は 0 分として扱う。
internal fun disasterWalkingMinutes(
    distanceMeters: Double,
    speedMetersPerMinute: Double = DISASTER_WALKING_SPEED_METERS_PER_MINUTE,
): Int {
    if (distanceMeters <= 0.0 || speedMetersPerMinute <= 0.0) {
        return 0
    }
    return ceil(distanceMeters / speedMetersPerMinute).toInt()
}

internal data class NearestShelterResult(
    val origin: GeoPoint,
    val spot: DisasterSpot,
    val distanceMeters: Double,
) {
    val walkingMinutes: Int
        get() = disasterWalkingMinutes(distanceMeters)

    // 誘導線は基準地点→目的地の直線 2 点。道路沿いのルートではなく距離の目安として扱う。
    val routePoints: List<GeoPoint>
        get() = listOf(origin, spot.position)
}

// 対象カテゴリの中から基準地点に最も近いスポットを返す。候補が無ければ null。
// 同距離の場合はリストで先に現れた方を優先する（minByOrNull の安定性）。
internal fun findNearestShelter(
    origin: GeoPointInterface,
    spots: List<DisasterSpot>,
    categories: Set<DisasterCategory> = DISASTER_EVACUATION_CATEGORIES,
): NearestShelterResult? {
    val candidates = spots.filter { it.category in categories }
    if (candidates.isEmpty()) {
        return null
    }
    val nearest = candidates.minByOrNull { disasterDistanceMeters(origin, it.position) }
        ?: return null
    return NearestShelterResult(
        origin = GeoPoint(origin.latitude, origin.longitude),
        spot = nearest,
        distanceMeters = disasterDistanceMeters(origin, nearest.position),
    )
}

// 近い順ランキング。limit 件まで（limit <= 0 なら空リスト）。
internal fun rankNearestShelters(
    origin: GeoPointInterface,
    spots: List<DisasterSpot>,
    categories: Set<DisasterCategory> = DISASTER_EVACUATION_CATEGORIES,
    limit: Int = 3,
): List<NearestShelterResult> {
    if (limit <= 0) {
        return emptyList()
    }
    return spots
        .filter { it.category in categories }
        .map { spot ->
            NearestShelterResult(
                origin = GeoPoint(origin.latitude, origin.longitude),
                spot = spot,
                distanceMeters = disasterDistanceMeters(origin, spot.position),
            )
        }
        .sortedBy { it.distanceMeters }
        .take(limit)
}

// カテゴリ集合で絞り込む。空集合なら何も表示しない（画面側は初期値に全カテゴリを入れる）。
internal fun filterDisasterSpots(
    spots: List<DisasterSpot>,
    selectedCategories: Set<DisasterCategory>,
): List<DisasterSpot> =
    spots.filter { it.category in selectedCategories }

// 画面の FilterChip 件数表示用。カテゴリが欠けていても 0 件で全キーを持つ。
internal fun disasterCategoryCounts(
    spots: List<DisasterSpot>,
): Map<DisasterCategory, Int> =
    DisasterCategory.entries.associateWith { category -> spots.count { it.category == category } }

// 点列すべてを含む矩形。空リストなら null（呼び出し側で全体表示を無効化する）。
internal fun disasterBounds(points: List<GeoPointInterface>): GeoRectBounds? {
    if (points.isEmpty()) {
        return null
    }
    val bounds = GeoRectBounds()
    points.forEach { bounds.extend(it) }
    return bounds
}

internal fun formatDisasterDistance(meters: Double): String =
    if (meters >= 1000.0) {
        String.format(Locale.US, "%.2f km", meters / 1000.0)
    } else {
        String.format(Locale.US, "%.0f m", meters)
    }

internal fun formatDisasterWalkingTime(walkingMinutes: Int): String =
    when {
        walkingMinutes <= 0 -> "現在地付近"
        walkingMinutes == 1 -> "徒歩約1分"
        else -> "徒歩約${walkingMinutes}分"
    }

// 下部パネルと吹き出しで共用する 1 行サマリー。
internal fun disasterRouteSummary(result: NearestShelterResult): String =
    "${result.spot.name}（${result.spot.category.label}）まで " +
        "${formatDisasterDistance(result.distanceMeters)} / " +
        formatDisasterWalkingTime(result.walkingMinutes)
