<!--
タイトル: 【Android】MapConductor で防災マップミニアプリを作る ― オープンデータ風JSON・カテゴリ絞り込み・最寄り避難所検索
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, 防災, オープンデータ
-->

# はじめに

災害時、スマホで真っ先に知りたいのは「いま一番近い避難所はどこか」「AED はどれだけ離れているか」です。ただ、自治体の防災マップは施設一覧が表形式で並んでいるだけで、`今いる場所 → 最寄りの避難先` を即座に教えてくれるものは意外と少ないです。

本記事では、東京駅〜皇居周辺を題材に、避難所・広域避難場所・AED・駅の4カテゴリをオープンデータ風の JSON（GeoJSON 風 FeatureCollection）で同梱し、地図上で絞り込みながら「基準地点から最寄りの避難先まで何メートル / 徒歩何分」を出す防災マップミニアプリ画面 `DisasterMapScreen.kt` を作った記録をまとめます。

- 4 カテゴリを色分けマーカーで表示し、`FilterChip` で複数選択絞り込みできる
- 地図タップ（または基準地点プリセット）から最寄りの避難先を自動計算し、`Polyline` で誘導線を引く
- 距離だけでなく **徒歩目安時間** まで出す（80 m/分で切り上げ換算）
- MapLibre と Open Mobile Maps を切り替えても、基準地点・絞り込み・カメラ位置を引き継ぐ
- 計算とデータ検証は画面から切り離した純粋ロジックに寄せ、JVM ユニットテスト 14 ケースで固定する

<!-- スクリーンショット: 代表カットは screenshots/demo-disaster-map.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![防災マップ全景（4カテゴリ色分けマーカーと誘導線・エミュレータ撮影）](screenshots/demo-disaster-map.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: カテゴリ絞り込み（避難所とAEDだけを表示） （予定ファイル: `screenshots/issue-23-disaster-map-filter.png`）

> 📷 未撮影（実機撮影待ち）: 最寄り避難先パネル（距離・徒歩目安・近くの避難先 上位3件） （予定ファイル: `screenshots/issue-23-disaster-map-nearest.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/DisasterMapScreen.kt`
純粋ロジック: `app/src/main/java/com/example/mapconductorprc/demos/DisasterMapLogic.kt`
データ: `app/src/main/assets/tokyo_disaster_spots.json`
テスト: `app/src/test/java/com/example/mapconductorprc/demos/DisasterMapLogicTest.kt`

:::note info
代表スクリーンショットはヘッドレスエミュレータで撮影済みです（絞り込み・最寄りパネル・OMM の実機カットは未撮影）。`:app:testDebugUnitTest`（防災ロジックの14ケースを含む）と `:app:assembleDebug` の成功は確認していますが、実機でのタップ操作・Open Mobile Maps 側の描画・assets JSON の実機読み込みは未確認です。本画面は `CatalogScreen` に登録済みです（デモ ID: `disaster-map`）。
:::

:::warning
同梱データは **デモ用のオープンデータ風データセット** です。避難所・広域避難場所は公開情報の名称を参考に座標を近似して置いています（メートル単位の正確な施設位置ではありません）。AED は設置想定地点として置いた仮想データです。実際に避難が必要な場合は、自治体や施設の公式案内を確認してください。
:::

# できあがったもの

| 項目 | 実装 |
|---|---|
| データセット | `assets/tokyo_disaster_spots.json`（GeoJSON 風 FeatureCollection、17件）。同内容を `DisasterMapLogic.kt` の同梱リスト `DISASTER_SPOTS` としても持ち、JSON 読み込み失敗時はそちらへフォールバック |
| カテゴリ | 避難所（赤）・広域避難場所（橙）・AED（紫）・駅（青）の4カテゴリ。マーカー色とラベル（避／広／AED／駅）で色分け |
| 絞り込み | `FilterChip` の複数選択。「すべて」チップで全選択へ戻せる。絞り込みで選択中スポットが隠れたら吹き出しも閉じる |
| 基準地点 | 地図タップで任意地点へ移動できるほか、東京駅／皇居東御苑／日比谷公園南口のプリセットを用意 |
| 最寄り避難先 | 基準地点から避難所・広域避難場所の中だけで最小距離を探索し、`Polyline` の誘導線を引く。距離（m / km）と徒歩目安時間（分）を表示し、近い順 上位3件も一覧化 |
| 詳細表示 | マーカーをタップすると `InfoBubble` で名称・住所目安・説明・基準地点からの距離を表示 |
| プロバイダ切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ、データ・マーカー・誘導線は共通のまま再描画 |
| テスト | データ整合・ハバーサイン・カテゴリ変換/絞り込み・最寄り探索・ランキング・徒歩換算・整形・バウンドの14ケース |

# データ構造：GeoJSON 風 JSON をそのままモデルに寄せる

データは「自治体が公開するオープンデータをダウンロードして同梱する」運用を想定し、GeoJSON の FeatureCollection 形式に寄せました。

```json:tokyo_disaster_spots.json
{
  "type": "Feature",
  "id": "shelter-marunouchi-es",
  "geometry": { "type": "Point", "coordinates": [139.7628, 35.6798] },
  "properties": {
    "name": "丸の内小学校",
    "category": "shelter",
    "description": "指定避難所（小学校）。東京駅丸の内口から近い",
    "address": "千代田区丸の内周辺"
  }
}
```

ポイントは、アプリ側モデルのフィールドと JSON のキーを 1 対 1 で対応させることです。

```kotlin:DisasterMapLogic.kt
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

internal data class DisasterSpot(
    val id: String,
    val name: String,
    val category: DisasterCategory,
    val position: GeoPoint,
    val description: String,
    val address: String,
)
```

`category` は文字列のまま保持せず enum へ変換します。これにより JSON の `"shelter"` のようなキーをアプリ側で定数として扱え、タイポは `disasterCategoryFromKey` が `null` を返す形で検出できます（画面版パーサは `null` ならそのフィーチャーを捨てます）。

17 件の内訳は、避難所 5 件（日本橋・丸の内・神田・銀座・番町小学校）、広域避難場所 4 件（日比谷公園・皇居外苑・北の丸公園・上野恩賜公園）、AED 設置想定 4 件、駅 4 件（東京・有楽町・大手町・神田）です。

## assets JSON の読み込みとフォールバック

画面は起動時に assets から JSON を読み、IO スレッドでパースして `spots` を差し替えます。読み込みに失敗しても同梱リストが初期値として残るため、地図が空になることはありません。

```kotlin:DisasterMapScreen.kt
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
```

パーサは Android 標準の `org.json` で書き、**壊れたフィーチャーを全体の失敗にしない**方針にしました。ID・座標・カテゴリ・名称のいずれかが欠けるフィーチャーは捨て、残りだけで描画します。逆に「施設数が 0 件になったら差し替えない」ことで、壊れた JSON を配信しても空の地図にはなりません。

# 最寄り避難所探索：フィルタとは独立に、避難先だけを対象にする

この画面で一番大事なのは **何を「最寄り」の候補にするか** です。AED や駅が最寄り距離を取ってしまうと「最寄りの避難所」という要件からずれます。そこで探索対象をカテゴリで固定しました。

```kotlin:DisasterMapLogic.kt
// 最寄り探索の対象。指定避難所と広域避難場所の両方を「逃げ込み先」として扱う。
internal val DISASTER_EVACUATION_CATEGORIES: Set<DisasterCategory> = setOf(
    DisasterCategory.SHELTER,
    DisasterCategory.WIDE_AREA,
)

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
```

大規模火災時は指定避難所より広域避難場所へ、というケースがあるため、両方を候補に含めています。見つかった種別は結果表示にそのまま出すので、「丸の内小学校（避難所）まで 418 m」のように区別がつきます。

距離はハバーサイン公式の球面距離です（計測ツール編と同じ方式。緯度経度をそのままユークリッド距離にすると東京付近でも斜め方向で数%ずれます）。`minByOrNull` は同距離の場合に **リストで先に現れた方** を返すため、同点時の挙動もテストで固定しています。

## 徒歩時間の換算は「仮定を画面に書く」

距離だけでは「近い」が実感できませんが、徒歩時間は速度の仮定次第で大きく変わります。そこで換算式をロジック側の定数に寄せ、画面にも仮定を明記しました。

```kotlin:DisasterMapLogic.kt
// 徒歩速度の仮定。80 m/分 = 4.8 km/h（やや速めの通常歩行）。
internal const val DISASTER_WALKING_SPEED_METERS_PER_MINUTE = 80.0

internal fun disasterWalkingMinutes(
    distanceMeters: Double,
    speedMetersPerMinute: Double = DISASTER_WALKING_SPEED_METERS_PER_MINUTE,
): Int {
    if (distanceMeters <= 0.0 || speedMetersPerMinute <= 0.0) {
        return 0
    }
    return ceil(distanceMeters / speedMetersPerMinute).toInt()
}
```

端数は切り上げ（`ceil`）です。418 m なら 5.2 分 → 「徒歩約6分」。80 m ちょうどは 1 分、81 m から 2 分、という境界もテストで固定しています。0 分は「現在地付近」と表示し、候補そのものが基準地点にあるケースを潰します。

基準地点プリセットごとの最寄り結果は次の通りで、プリセットを切り替えるだけで「避難所が最寄り／広域避難場所が最寄り」の両ケースを確認できます。

| 基準地点 | 最寄りの避難先 | 直線距離 | 徒歩目安 |
|---|---|---|---|
| 東京駅 | 丸の内小学校（避難所） | 418 m | 約6分 |
| 皇居東御苑 | 皇居外苑（広域避難場所） | 218 m | 約3分 |
| 日比谷公園南口 | 日比谷公園（広域避難場所） | 278 m | 約4分 |

:::warning
誘導線と距離・時間は **直線距離ベースの目安** です。道路沿いのルート案内ではありません。実際の避難経路は現地の通行可否や誘導員の指示に従ってください（道路ルートが必要なら OSRM ルーティングのデモと組み合わせます）。
:::

# UI/UX 設計：地図を主役にし、操作は上下カードへ集約

画面構成は既存デモと同じ「全画面の地図＋上下に浮かぶ `Surface`」です。上カードはタイトル・プロバイダ切替・全体表示だけにし、下カードに絞り込み・基準地点・最寄り結果をまとめました。

## カテゴリ絞り込みは FilterChip の複数選択

「避難所と AED だけ見たい」というニーズがあるため、単一選択ではなく複数選択にしました。

```kotlin:DisasterMapScreen.kt
LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    item {
        FilterChip(
            selected = selectedCategories == DisasterCategory.entries.toSet(),
            onClick = { selectedCategories = DisasterCategory.entries.toSet() },
            label = { Text("すべて ${spots.size}") },
        )
    }
    items(DisasterCategory.entries, key = { it.name }) { category ->
        FilterChip(
            selected = category in selectedCategories,
            onClick = { toggleCategory(category) },
            label = { Text("${category.label} ${counts[category] ?: 0}") },
        )
    }
}
```

フィルタ関数は純粋に保ちます。「空集合＝絞り込みなし」という曖昧な約束にせず、**渡した集合に入っているカテゴリだけを表示**という決定的な意味にしました（画面側は初期値として全カテゴリを入れておきます）。

```kotlin:DisasterMapLogic.kt
internal fun filterDisasterSpots(
    spots: List<DisasterSpot>,
    selectedCategories: Set<DisasterCategory>,
): List<DisasterSpot> =
    spots.filter { it.category in selectedCategories }
```

なお最寄り探索は **カテゴリフィルタに依らず** 全データから行います。避難所レイヤーを隠しても誘導線と最寄り結果は残るため、「隠したはずの避難所へ案内される」ことには注意が必要です。デモではこの挙動をコメントとテストで明文化しています。

## 地図タップ＝基準地点の移動

`onMapClick` で受けた点をそのまま基準地点にし、導出値（最寄り結果・ランキング・誘導線）はすべて再計算として扱います。

```kotlin:DisasterMapScreen.kt
var origin by remember { mutableStateOf(DisasterOriginPreset.TOKYO_STATION.position) }
val nearestResult = remember(origin, spots) { findNearestShelter(origin, spots) }
val ranking = remember(origin, spots) { rankNearestShelters(origin, spots, limit = 3) }
```

距離も時間も状態として持たず、基準地点とデータから毎回導出します。「タップしたら古い結果が残る」不整合が起きません。

マーカー側も導出です。最寄りのスポットだけ枠線を太くし、zIndex を上げて目立たせます。

```kotlin:DisasterMapScreen.kt
val isNearest = spot.id == nearestResult?.spot?.id
MarkerState(
    position = spot.position,
    id = spot.id,
    icon = ColorDefaultIcon(
        fillColor = disasterCategoryColor(spot.category),
        strokeColor = Color.White,
        strokeWidth = if (isNearest) 3.5.dp else 2.dp,
        label = spot.category.shortLabel,
        // ...
    ),
    zIndex = if (isNearest) 5 else 1,
    onClick = { clicked -> selectedSpotId = clicked.id },
)
```

基準地点のマーカーは黒地に「現在地」ラベルで固定表示します（クリック不可。タップは地図側で基準地点移動として処理するため）。誘導線は `PolylineState` に直線 2 点（基準地点→最寄り）を渡すだけです。

## MapLibre と Open Mobile Maps の切り替え

既存デモと同じく `activeState` を 1 つだけ持ち、カメラ引き継ぎは次の一手で済みます。

```kotlin:DisasterMapScreen.kt
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

`spots` / `origin` / `selectedCategories` はプロバイダに依存しないため、切り替えても絞り込みと最寄り結果はそのままです。`mapContent` も共通のラムダを両方の `MapView` に渡しています。「全体を表示」は表示中スポットと基準地点を含む `GeoRectBounds` を作って `fitBounds` します。

# テスト：データのズレをテストで止める

`DisasterMapLogic.kt` は Android / Compose に依存していないため、通常の JVM テストで検証できます。特に効いているのは **同梱 JSON と同梱リストの二重管理をテストで縛る** ケースです。JSON だけ編集して Kotlin 側を忘れると、ID・名称・カテゴリ件数の不一致で落ちます。

```kotlin:DisasterMapLogicTest.kt
@Test
fun assetJsonMirrorsBuiltinDataset() {
    val asset = File("src/main/assets/tokyo_disaster_spots.json")
    assertTrue("asset must exist: ${asset.absolutePath}", asset.isFile)
    val text = asset.readText()
    assertEquals(17, text.split("\"id\":").size - 1)
    DISASTER_SPOTS.forEach { spot ->
        assertTrue("asset must contain id ${spot.id}", text.contains("\"${spot.id}\""))
    }
    // カテゴリごとの件数も素材と一致させる
}
```

| テスト | 確認内容 |
|---|---|
| `demoDataHasSeventeenUniqueSpotsAcrossFourCategories` | 17件・ID一意・4カテゴリ網羅・件数（5/4/4/4） |
| `allSpotsAreInsideTokyoStationImperialPalaceArea` | 全座標が東京駅〜皇居周辺の範囲内 |
| `assetJsonMirrorsBuiltinDataset` | assets JSON と同梱リストの ID・名称・カテゴリ件数が一致 |
| `haversineMatchesKnownDistances` | 東京駅→新宿 約6.08km、緯度1度 約111.2km、同一地点 0m |
| `categoryFromKeyAcceptsJsonKeysCaseInsensitively` | `"shelter"` 等の変換、大文字・空白許容、不明キーは null |
| `categoryFilterKeepsOnlySelectedCategories` | 単一/複数選択、空集合は 0 件、全選択は全件、件数集計 |
| `nearestFromTokyoStationIsMarunouchiShelter` | 東京駅からの最寄りは丸の内小学校（約418m）、誘導線2点 |
| `nearestSearchIncludesWideAreaEvacuationSites` | 日比谷公園南口からは広域避難場所が最寄り。駅カテゴリ指定時は東京駅自体・距離0 |
| `nearestReturnsNullWhenNoCandidateExists` | 空リスト・空カテゴリ・AEDのみでは null |
| `rankingIsSortedLimitedAndStartsWithNearest` | 上位3件が距離順、先頭は最寄り探索結果と一致、limit 0 / 超過 |
| `nearestBreaksTiesByListOrder` | 同距離ならリスト先頭を優先 |
| `walkingMinutesCeilAndFormatting` | 80m=1分・81m=2分・負値は0分、整形、サマリー文字列 |
| `boundsContainEverySpotAndOriginPreset` | バウンドが全スポットとプリセットを含み、空は null |
| `originPresetsAreDistinctPointsInsideTheArea` | プリセット3件が別地点で範囲内 |

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

# ハマりどころ：同距離タイブレークと「空集合」の意味

2 つ、意図を明文化しておく必要があった点があります。

1 つ目は **同距離時の優先順位** です。`minByOrNull` は同値の場合に最初に現れた要素を返す仕様ですが、「近さが同じならどちらでもよい」と丸投げせず、リスト順＝データセット側の優先順位としてテストで固定しました。将来「大人数収容可能な避難所を優先」といった重み付けを入れる場合は、このテストが壊れることで気付けるようにしています。

2 つ目は **フィルタの空集合の意味** です。「空なら全部表示」という慣習も広く使われますが、この画面では「空＝何も表示しない」と決め、初期状態に全カテゴリを入れることで表現しました。約束が 1 つだけなので、テストも `emptySet() → 0件` と素直に書けます。

# まとめ

- データは GeoJSON 風 JSON で同梱し、enum 変換と「壊れたフィーチャーは捨てる」パーサで運用の形にした
- 同梱 JSON と Kotlin 同梱リストの二重管理は、文字列一致テストでズレを検出する
- 最寄り探索はカテゴリ固定（避難所＋広域避難場所）で、フィルタとは独立に定義する
- 距離はハバーサイン、徒歩時間は 80 m/分・切り上げ。仮定を定数と画面文言の両方に書く
- 基準地点 1 つを状態にすれば、最寄り・ランキング・誘導線・マーカー強調はすべて再計算で済む

発展としては、OSRM での道路ルート化、収容人数や開設状況（避難所の開設/混雑 API）の表示、GPS 現在地との連携が考えられます。実データに差し替える際は、座標と施設情報が最新であることの確認を忘れずに。
