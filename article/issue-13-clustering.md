<!--
タイトル: 【Android】MapConductor のマーカークラスタリングを自作してみる ― グリッド方式でズーム連動の集約・展開
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

マーカーが増えると、地図はピンの森になります。関東のスポットを200件置いただけでも、ズームアウト時には重なったピンが何を指すのか分からなくなります。そこで今回は「ズームレベルに応じて近接マーカーを集約（クラスタ化）し、ズームインすると個別マーカーに展開する」処理を、MapConductor 上で自作してみました。

まず結論から言うと、**MapConductor 1.3.1 には標準のクラスタリング機能があります**。ただし公式ドキュメントでは `experimental`（実験的機能）として案内されている別モジュール `com.mapconductor:marker-clustering` で、今回はその仕組みを理解するために、ピクセルグリッド方式のシンプルな自作版を `MarkerClusteringScreen.kt` に実装しました。自作版といってもロジックは100行ほどで、ズーム連動の核がよく分かります。一方で、境界問題やアニメーションなど「本番で必要になる要素」が標準実装には揃っていることも確認できました。両者を対比して整理します。

<!-- スクリーンショット: 代表カットは screenshots/demo-marker-clustering.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![クラスタリング画面全体（MapLibre、ズーム12.5・エミュレータ撮影）](screenshots/demo-marker-clustering.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/MarkerClusteringScreen.kt`

:::note info
このドラフトの時点で、実機でのスクショとタップ挙動の実測は未取得です。「ソース（1.3.1）で確認できたこと」「ユニットテストで集計した数値」と「実機で確かめること」を分けて書いています。
:::

# 結論：いまの実装で言えること

| 項目 | 内容 |
|---|---|
| 標準機能の有無 | **あり**。`com.mapconductor:marker-clustering`（BOM 1.3.1 に含まれる）が実験的機能として提供。既定は半径90px・最小3件で集約 |
| 本記事の自作版 | 追加依存なし。Web Mercator ピクセル座標を64pxセルで区切り、2件以上入ったセルをクラスタにするグリッド方式 |
| ズーム連動 | カメラの `zoom` を0.5刻みに丸め、そのズームで再投影してセル割り当て直す。ズームを上げるほどセルあたりの度幅が狭まり、クラスタが自然に展開する |
| クラスタ表示 | 件数をラベルに入れた `ColorDefaultIcon`（件数帯で色・スケールが変わる）。`CircleIcon` にはラベル指定が無いため不使用（後述） |
| クラスタタップ | クラスタの広がりに合わせてズーム先を計算し（現在値+1〜+3の範囲）、その中心へアニメーション移動 |
| UI | クラスタリング ON/OFF（Switch）、現在ズーム・グリッド幅・描画件数オーバーレイ、全体表示、プロバイダ切替（カメラ引き継ぎ付き） |
| データ | 東京駅55件・渋谷50件・新宿50件・浅草45件の計200件（固定シードの疑似データ） |
| 実機での最終確認 | 代表スクショは撮影済み（ヘッドレスエミュレータ）。実機タップ配送と OMM の実測は TODO |

# 調査結果：標準のクラスタリング機能（marker-clustering）

## 1.3.1 の BOM に含まれます

`com.mapconductor:mapconductor-bom:1.3.1` の POM（`dependencyManagement`）には `heatmap` や `geojson` と並んで `com.mapconductor:marker-clustering:1.3.1` が含まれていました。出典リポジトリは [MapConductor/android-marker-clustering](https://github.com/MapConductor/android-marker-clustering)（タグ `1.3.1` あり）で、公式ドキュメントにも専用ページ（`docs/src/content/docs/ja/experimental/marker-clustering.mdx`）があります。ただし配置場所が `experimental` 配下である点は、利用時に意識しておきたいところです（API が変わる可能性を織り込んでください）。

## 標準 API の形

使い方は、地図コンテンツの中でマーカー一覧を `MarkerClusterGroup` で包むだけです。

```kotlin
dependencies {
    implementation(platform("com.mapconductor:mapconductor-bom:1.3.1"))
    implementation("com.mapconductor:core")
    implementation("com.mapconductor:marker-clustering")   // ← 標準クラスタリング
    implementation("com.mapconductor:for-maplibre")        // プロバイダは別途
}

val clusterState = remember {
    MarkerClusterGroupState(
        clusterRadiusPx = 90.0,
        minClusterSize = 3,
        onClusterClick = { cluster -> /* クラスタタップ時の処理 */ },
    )
}

MapLibreMapView(state = state) {
    MarkerClusterGroup(
        state = clusterState,
        markers = markerStates,
    )
}
```

`MarkerClusterGroupState` の既定値（タグ `1.3.1` の `MarkerClusterStrategy` companion object で確認）:

| プロパティ | 既定値 | 備考 |
|---|---|---|
| `clusterRadiusPx` | 90.0 | クラスタ化するピクセル半径 |
| `minClusterSize` | 3 | クラスタを形成する最小件数 |
| `expandMargin` | 0.2 | 展開時のヒステリシス（ちらつき防止） |
| `tileSize` | 256.0 | 投影のタイルサイズ |
| `cameraIdleDebounceMillis` | 100 | カメラ停止後の再クラスタまで待つ時間 |
| `zoomAnimationDurationMillis` | 300 | ズームアニメーション時間 |
| `clusterIconProvider` | `ColorDefaultIcon(label = count.toString())` | 既定アイコンも「件数ラベル付きピン」 |

このほか `enableZoomAnimation` / `enablePanAnimation`（ズーム・パン時のマーカー移動アニメーション）、`prepareExpand`（展開直前のフック）、`debugHullPolygons`（クラスタの凸包デバッグ表示）、そして `spiderfyMinZoom`（同じ場所に重なったマーカーを扇状に開く spiderfy 的な展開）など、本番向けの機能が揃っています。

## 標準実装の中身（何が難しいのか）

タグ `1.3.1` のソースを見ると、`MarkerClusterStrategy` 自体は「段取り」担当で、実務は部品に分かれています。

| 部品 | 担当 |
|---|---|
| `ClusterRenderScheduler` | いつ再クラスタするか（デバウンス・古い結果の打ち切り） |
| `ClusterPlanner` | 何をどこにまとめるか（前回結果の再利用） |
| `ClusterBuilder` | 近い候補の併合と中心の選び方 |
| `ClusterGeometry` | 投影・境界・平均・凸包 |
| `ClusterMarkerRenderer` | 計画と現状の差を描画へ反映 |
| `ClusterMarkerAnimator` | クラスタとメンバーの間の移動アニメーション |
| `SpiderfyController` | クリックでメンバーを扇状に開く |

また、グルーピングの基盤には core の `HexGeocell`（六角形セル）が使われており、再計算は `Dispatchers.Default` 上でセマフォ制御付きで行われます。**「ズームに応じて再計算する」だけなら簡単ですが、ピンチ中のちらつき防止・アニメーション・数千件規模の性能・同一点マーカーの扱いまで含めると、標準実装の作り込み具合が見えてきます。** 本記事の自作版はこのうち「再計算のコア」だけを取り出したもの、と捉えてください。

# 自作アルゴリズム：ピクセルグリッド方式

## 考え方

1. 現在のカメラズームを **0.5刻みに丸める**（ピンチ中に毎フレーム再計算しないため）。
2. そのズームで各スポットを Web Mercator のピクセル座標に投影する（タイル256px換算）。
3. 座標を **64px セル**で区切り（`floor(x / 64), floor(y / 64)`）、同じセルに入ったスポットをまとめる。
4. セル内が2件以上ならクラスタ（中心はメンバーの平均座標）、1件だけなら個別マーカーとして描く。

セル幅はピクセル基準なので、ズームインするほど「1セル＝何度か」が狭くなります（ズーム+1で半分）。同じ2点でも、低いズームでは同じセル、低くないズームでは別セルに入る——これがズーム連動の実体です。表示用の「グリッド幅（度）」も同じ式で出せます。

```kotlin
internal const val CLUSTER_CELL_PX = 64.0
internal const val MIN_CLUSTER_SIZE = 2

internal fun zoomBucket(zoom: Double): Double =
    floor(zoom / 0.5) * 0.5

// 1セル分の経度幅（度）。ズームが1上がるごとに半分になる。
internal fun cellSizeDegrees(zoom: Double): Double {
    val worldSizePx = 256.0 * 2.0.pow(zoomBucket(zoom))
    return CLUSTER_CELL_PX * 360.0 / worldSizePx
}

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
        val (x, y) = pixelCoordinates(spot.position, bucketZoom)  // Web Mercator 投影
        GridCellKey(floor(x / CLUSTER_CELL_PX).toLong(), floor(y / CLUSTER_CELL_PX).toLong())
    }
    // 2件以上入ったセル → クラスタ（中心は平均座標）、1件だけ → 個別スポット
    // …
}
```

投影はスリッピー・マップの標準式です（緯度は ±85.05112878 でクランプ）。

```kotlin
private fun pixelCoordinates(point: GeoPoint, bucketZoom: Double): Pair<Double, Double> {
    val worldSizePx = 256.0 * 2.0.pow(bucketZoom)
    val x = (point.longitude + 180.0) / 360.0 * worldSizePx
    val latitudeRad = Math.toRadians(point.latitude.coerceIn(-85.05112878, 85.05112878))
    val y = (1.0 - ln(tan(latitudeRad) + 1.0 / cos(latitudeRad)) / PI) / 2.0 * worldSizePx
    return x to y
}
```

ロジックは Compose に依存しない純粋関数にしたので、`MarkerClusteringTest`（12テスト）で検証しています。近い2点が低ズームで1クラスタになり高ズームで分離すること、OFF時はすべて個別になること、`cellSizeDegrees` がズーム+1で半分になること、生成データ200件が4拠点に分かれること、などです。

## 実測：生成データ200件での描画件数

`computeClustering` に生成データ（200件）を渡してズームごとに集計した結果です。

| ズーム | 描画件数 | クラスタ数 | 個別数 | 最大クラスタ | グリッド幅（度） |
|---:|---:|---:|---:|---:|---:|
| 10.0 | 4 | 3 | 1 | 99 | 0.08789 |
| 11.5 | 9 | 9 | 0 | 39 | 0.03107 |
| 12.5（初期表示） | 15 | 14 | 1 | 37 | 0.01554 |
| 14.0 | 36 | 25 | 11 | 19 | 0.00549 |
| 15.0 | 85 | 49 | 36 | 7 | 0.00275 |
| 16.0 | 149 | 40 | 109 | 4 | 0.00137 |
| 17.0 | 186 | 13 | 173 | 3 | 0.00069 |
| 18.0 | 198 | 2 | 196 | 2 | 0.00034 |

ズーム12.5の初期表示では200件が15個のマーカーに集約され、ズームするにつれて個別マーカーへ展開していく様子がオーバーレイの件数で追えます。なお件数は「画面に見えている数」ではなく「地図上に描画中のマーカー数（画面外のスポットも集計対象）」です。画面内だけに絞りたい場合は、カメラの表示範囲との交差判定を前段に足すことになります。

# 使った API（1.3.1）

## カメラズームの読み取り：`MapViewStateInterface.cameraPosition`

前回のカメライベント記事（Issue #7）と同方式です。`cameraPosition` は Compose の `MutableState` 裏付けなので、コンポジションで読むだけでカメラ移動のたびに再コンポジションされます。本画面では読んだ `zoom` を0.5刻みに丸めてクラスタ計算のキーにしているため、ピンチ中であっても計算はバケットが切り替わったときだけ走ります。

```kotlin
val activeState: MapViewStateInterface<*> =
    if (useOpenMobileMaps) openMobileMapsState else mapLibreState

val currentZoom = activeState.cameraPosition.zoom
val clustering = remember(spots, zoomBucket(currentZoom), clusteringEnabled) {
    computeClustering(spots, zoom = zoomBucket(currentZoom), enabled = clusteringEnabled)
}
```

## マーカーの描画：バルク `Markers` と個別 `Marker` の併用

個別スポットは `Markers(states = …)` でまとめて、クラスタだけ `Marker(state)` で個別に載せています。クラスタには `zIndex = 10` を付け、個別マーカーの上に描きます。

```kotlin
val mapContent: @Composable MapViewScope.() -> Unit = {
    if (singleMarkerStates.isNotEmpty()) {
        Markers(states = singleMarkerStates)
    }
    clusterMarkerStates.forEach { state -> Marker(state) }
    // 選択中スポットの InfoBubble …
}
```

`MarkerState` の主な引数は `position` / `id` / `extra` / `icon` / `zIndex` / `onClick` です。個別スポットの `id` はスポットIDそのもの（例: `spot-tokyo-0`）で固定し、クラスタの `id` は `cluster-<bucketZoom>-<cellX>-<cellY>` としてバケットとセルから決定的に作ります。ズームバケットが変われば作り直しになりますが、同じバケットの中ではIDが安定します。

## クラスタアイコン：件数バッジは `ColorDefaultIcon` の `label`

当初の想定は「`CircleIcon` に件数を入れる」でしたが、1.3.1 の `CircleIcon`（icons モジュール）をバイトコードで確認したところ、パラメータは `fillColor` / `strokeColor` / `strokeWidth` / `iconSize` / `scale` 系のみで、**テキスト（ラベル）指定がありません**。件数をバッジとして見せるにはラベルを持つアイコンが必要です。

そこで `ColorDefaultIcon` の `label` を使います。標準モジュールの既定アイコン提供関数も実はこれで、`ColorDefaultIcon(label = count.toString())` が既定です。ピン型アイコンの上に件数数字が乗る形になります。本画面では件数帯で色とスケールを変えています。

| 件数 | 色 | スケール |
|---|---|---|
| 2〜9 | 青 `#1976D2` | 1.05 |
| 10〜49 | 橙 `#EF6C00` | 1.20 |
| 50以上 | 赤 `#D32F2F` | 1.35 |

```kotlin
private fun clusterIcon(count: Int): ColorDefaultIcon = ColorDefaultIcon(
    fillColor = if (count >= 50) Color(0xFFD32F2F) else if (count >= 10) Color(0xFFEF6C00) else Color(0xFF1976D2),
    strokeColor = Color.White,
    strokeWidth = 2.dp,
    scale = /* 件数帯で 1.05f / 1.20f / 1.35f */,
    label = formatClusterCount(count),   // 1000以上は "1k+" など省略形
    labelTextColor = Color.White,
    labelTextSize = if (count >= 100) 12.sp else 14.sp,
    labelStrokeColor = Color.Black,
)
```

個別スポットは拠点ごとの色の小さいピン（ラベルなし、`scale = 0.65f`）です。拠点色は東京駅=赤、渋谷=青、新宿=橙、浅草=緑です。

## クラスタタップ：ズーム先の計算と `moveCameraTo`

タップしたクラスタへ「どうズームインするか」も自作ロジックです。クラスタの緯度・経度の広がり（経度は画面上の見え方に合わせて `cos(緯度)` で補正）から、その広がりが画面幅≒1タイル幅に収まるズームを逆算します。ただし現在ズームからの変化は **+1〜+3 の範囲にクランプ**します。低ズームの大きなクラスタを1タップで一気に個別表示まで飛ばさず、段階的に展開させるためです（同一点ばかりのクラスタは「+2」固定）。

```kotlin
internal fun suggestedZoomForCluster(spots: List<ClusteringSpot>, currentZoom: Double): Double {
    if (spots.isEmpty() || currentZoom >= MAX_CLUSTER_ZOOM) return currentZoom
    val latitudeSpan = spots.maxOf { it.position.latitude } - spots.minOf { it.position.latitude }
    val effectiveLongitudeSpan =
        (spots.maxOf { it.position.longitude } - spots.minOf { it.position.longitude }) *
            cos(Math.toRadians(spots.sumOf { it.position.latitude } / spots.size))
    val span = max(latitudeSpan, effectiveLongitudeSpan)
    if (span <= 1e-9) return minOf(currentZoom + 2.0, MAX_CLUSTER_ZOOM)
    val fitZoom = log2(360.0 / span)
    return fitZoom.coerceIn(
        minimumValue = minOf(currentZoom + 1.0, MAX_CLUSTER_ZOOM),
        maximumValue = minOf(currentZoom + 3.0, MAX_CLUSTER_ZOOM),
    )
}
```

移動自体は `activeState.moveCameraTo(MapCameraPosition(position = cluster.center, zoom = targetZoom), durationMillis = 800)` です。「全体表示」ボタンでは既存の `fitBounds(bounds, padding)` を使っています（`GeoRectBounds` に全スポットを `extend` する方式）。

## ON/OFF 切替・オーバーレイ・プロバイダ切替

- ON/OFF: 下部パネルの `Switch`。OFF時は `computeClustering` が全件を singles として返し、200個の個別マーカー（バルク `Markers`）がそのまま描かれます。
- オーバーレイ: 現在のズーム（小数2位）、グリッド幅（度）、表示中件数と内訳（クラスタ/個別）、ON/OFF、プロバイダ名、直前のクラスタタップ結果を表示します。
- プロバイダ切替: 前回までの画面と同じく `LaunchedEffect(useOpenMobileMaps)` で `moveCameraTo` によりカメラを引き継ぎます。クラスタマーカーの `onClick` は表示中の `activeState` を捕まえるため、`remember` のキーに `useOpenMobileMaps` を含め、切替後に古い State へ命令を送らないようにしています。

# サンプル画面：`MarkerClusteringScreen.kt`

## 疑似データ：4拠点・計200件

初期カメラの中心（35.6840, 139.7550）・ズーム12.5から渋谷〜浅草を見渡せる位置に、4拠点へ三角分布で散らした200件を置きます（固定シード `Random(13)`）。

```kotlin
private val SPOT_HUBS = listOf(
    SpotHub("東京駅", "tokyo", GeoPoint(35.6812, 139.7671), count = 55, spreadLatitude = 0.008, spreadLongitude = 0.010),
    SpotHub("渋谷駅", "shibuya", GeoPoint(35.6580, 139.7016), count = 50, spreadLatitude = 0.007, spreadLongitude = 0.009),
    SpotHub("新宿駅", "shinjuku", GeoPoint(35.6895, 139.6917), count = 50, spreadLatitude = 0.009, spreadLongitude = 0.011),
    SpotHub("浅草駅", "asakusa", GeoPoint(35.7101, 139.8107), count = 45, spreadLatitude = 0.007, spreadLongitude = 0.009),
)
```

「全体を表示」ボタンは全200件の `GeoRectBounds` を `fitBounds` します。「初期位置へ」は東京駅（ズーム12.5）へ戻ります。

## 画面の動き（設計上の振る舞い）

1. 起動時（ズーム12.5）: 200件が14クラスタ＋1個別＝15マーカーに集約されて表示される。
2. ズームアウト: クラスタが減って大きくなり、ズーム10では4マーカー（最大99件のクラスタ）になる。
3. ズームイン: クラスタが分割され、ズーム16で149件、ズーム17で186件が個別マーカーとして見える。
4. クラスタタップ: 中心へアニメーション移動し、ズームが最大+3上がる。画面上部のメッセージに件数と移動先ズームが表示される。
5. 個別マーカーをタップ: スポット名・拠点・座標の `InfoBubble` が出る。ただしそのスポットが再クラスタでクラスタに飲まれると、吹き出しも消える（選択状態は現在の singles から引く形で解決）。
6. OFFにすると全200件が個別マーカーになり、ONに戻すと現在のズームに応じた集約に戻る。

# 自作版と標準版の対比

| 観点 | 自作版（本記事） | 標準版（marker-clustering 1.3.1） |
|---|---|---|
| 依存 | なし（core / compose / icons / プロバイダのみ） | `com.mapconductor:marker-clustering` を追加 |
| グルーピング | 正方グリッド（64pxセル）、2件以上でクラスタ | HexGeocell＋半径90pxの近接併合（既定・最小3件） |
| ズーム追随の安定化 | ズームを0.5刻みに丸めるだけ | デバウンス100ms、展開マージン0.2、前回計画の再利用 |
| アニメーション | カメラ移動のみ（マーカーは即時切り替え） | ズーム/パン時のマーカー移動アニメーション |
| 同一点のマーカー | 同じセルに入るだけ（重なったまま） | spiderfy で扇状に開く |
| 計算スレッド | コンポジション内（メインスレッド） | `Dispatchers.Default`＋スケジューラ |
| デバッグ | オーバーレイの件数表示 | 凸包ポリゴンのデバッグ表示 |

読み替えると、自作版で省いたものは「ちらつき対策」「アニメーション」「大規模データ対策」の3点に集約されます。200件規模のデモや小規模な本番用途なら自作版でも足りますが、件数が数千を超える・ピンチ中の見た目を整えたい・同一点に複数あるデータ（店舗の同一ビル複数テナント等）がある場合は、標準モジュールに寄せるのが近道です。

# ハマりどころ・注意

- **グリッド境界の問題**。グリッド方式の宿命として、画面上は数pxしか離れていない2点でも、セル境界をまたぐと別クラスタになります（逆にセル内の離れた点同士はまとまります）。標準版が六角形セル＋半径併合にしているのはこの対策でもあります。本画面では意図的に単純化しています。
- **「64pxセル」は端末ピクセル基準**。タイル256px換算のワールド座標なので、デバイス密度が高い端末では dp 換算の見た目の閾値が変わります。本番で見た目を揃えたい場合は、セルサイズを dp で定義し密度で換算するか、`LocalDensity` でピクセルへ変換してください。
- **クラスタ中心はメンバーの単純平均**。ズームバケットが変わる瞬間に中心が跳ぶことがあります。標準版の `expandMargin` やアニメーションはこの跳びを目立たなくする仕組みです。
- **再計算はメインスレッド側**。200件なら問題ありませんが、件数が増えるとコンポジション内の `remember` 計算が重くなります。その場合は計算を `Dispatchers.Default` へ逃がし、結果を State 経由で渡す形にしてください（標準版のスケジューラがまさにこれ）。
- **件数バッジに `CircleIcon` は使えません（1.3.1）**。ラベル引数が無いため、`ColorDefaultIcon(label = …)` で代用しました。標準モジュールの既定アイコンも同じ方式です。
- **クラスタのタップ先ズームは現在値基準でクランプ**。`suggestedZoomForCluster` は現在ズーム+1〜+3に収めるため、大きなクラスタでも一気に全部展開することはありません。1タップで全部見たい場合は `fitBounds` への差し替えが簡単です。
- **選択中スポットの追随**。スポット選択はIDで持ち、吹き出しは「現在の singles の中から引く」ことで、再クラスタ時に自動的に消えます。IDで引けない実装にすると、消えたはずのマーカーの吹き出しが残ります。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `marker-clustering`）。カタログ一覧から開けます。
- **Open Mobile Maps のスクショは実機で撮る必要があります。** Mac のエミュレータでは OpenGL ES 3.2 の要件で真っ白になります。

# スクショ差し込みリスト

- [x] `screenshots/demo-marker-clustering.png` — 初期表示（ズーム12.5、15マーカーに集約、MapLibre）（エミュレータ撮影済み）
- [ ] `screenshots/issue-13-clustering-off.png` — クラスタリングOFF（200件すべて個別マーカー）
- [ ] `screenshots/issue-13-clustering-zoom10.png` — ズームアウト時（大きなクラスタ、最大99件）
- [ ] `screenshots/issue-13-clustering-zoomed.png` — クラスタタップ後のズームイン画面（展開途中のクラスタと個別マーカーが混在）
- [ ] `screenshots/issue-13-clustering-openmobilemaps.png` — 同一条件・同一カメラ位置（Open Mobile Maps）
- [ ] `screenshots/issue-13-clustering-info.png` — 個別スポットの InfoBubble 表示

> 📷 未撮影（実機撮影待ち）: 初期表示（MapLibre） （予定ファイル: `screenshots/issue-13-clustering-maplibre.png`）

# 実機での記録表（未計測）

条件：実機（Open Mobile Maps はエミュレータでは描画されない）。各行を両プロバイダで実施し、表示件数と挙動を転記する。

| 操作 | プロバイダ | 期待される挙動 | 実測 | 備考 |
|---|---|---|---|---|
| 起動直後（ズーム12.5） | MapLibre | 15マーカー（クラスタ14＋個別1）に集約 | TODO | オーバーレイの件数と一致するか |
| 起動直後（ズーム12.5） | Open Mobile Maps | 同上 | TODO | カメラ引き継ぎ後の表示 |
| ズームアウト→10付近 | 両方 | 4マーカー程度に再集約、最大99件クラスタ | TODO | 再集約の追随速度 |
| クラスタをタップ | 両方 | 中心へアニメーション移動しズーム+1〜+3、メッセージ表示 | TODO | 移動先ズームの実測値 |
| ズームイン→17付近 | 両方 | 186件表示、ほぼ個別マーカー | TODO | ピンチ中のカクつき |
| 個別マーカーをタップ | 両方 | InfoBubbleにスポット名・拠点・座標 | TODO | クラスタ内スポットは選べないこと |
| ON/OFF切替 | 両方 | OFFで200件個別、ONで現在ズームの集約に戻る | TODO |  |
| 全体表示ボタン | 両方 | 全拠点が画面に収まる | TODO | fitBounds のパディング |
| プロバイダ切替 | 両方 | カメラ位置・ズーム・集約状態を維持 | TODO | クラスタタップが新側で効くか |

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# MarkerClusteringTest 12 tests / PolygonHolesClassifyTest 8 tests BUILD SUCCESSFUL
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`app/src/main/java/com/example/mapconductorprc/demos/MarkerClusteringScreen.kt`、`app/src/test/java/com/example/mapconductorprc/demos/MarkerClusteringTest.kt`、本記事ドラフト
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 追加した依存：なし（既存の `core` / `compose` / `icons` / `for-maplibre` / `for-openmobilemaps` のみ。標準モジュール `marker-clustering` は意図的に入れていません）
- 未確認：OMM の実機スクショと上記記録表（TODO）。代表カットは `screenshots/demo-marker-clustering.png` で撮影済み。ビルド環境の Android SDK は作業中に再インストールしたものを `/Users/saitoujou/Library/Android/sdk` で使用

# まとめ

- MapConductor 1.3.1 には標準クラスタリング（`com.mapconductor:marker-clustering`、実験的機能として案内）があり、`MarkerClusterGroup` で包むだけで半径90px・最小3件の集約、展開アニメーション、spiderfy まで使えます。
- 一方で自作するなら、核は「ズームで投影し直してセルに割り当てる」だけです。Web Mercator ピクセル座標＋64pxグリッド＋2件以上でクラスタ、という数十行の純粋関数で、ズーム連動の集約・展開（ズーム12.5で15件 → ズーム17で186件）が実現できました。
- 省いた要素（デバウンスとヒステリシス、アニメーション、バックグラウンド計算、同一点展開）は標準実装の部品構成からも読み取れます。小規模なら自作、大規模や見た目の作り込みが必要なら標準モジュール、という切り分けがしやすくなります。
- 件数バッジは `CircleIcon`（ラベルなし）の代わりに `ColorDefaultIcon(label = …)` を使い、件数帯で色とスケールを変えるのが素直でした。標準モジュールの既定アイコンも同じ方式です。

# 参考リンク

- [MapConductor/android-marker-clustering](https://github.com/MapConductor/android-marker-clustering)
- [MapConductor: マーカークラスタリング（実験的機能）ドキュメント](https://docs-android.mapconductor.com/)（`docs/src/content/docs/ja/experimental/marker-clustering.mdx`）
- [com.mapconductor:marker-clustering:1.3.1（Maven Central）](https://central.sonatype.com/artifact/com.mapconductor/marker-clustering/1.3.1)
- [com.mapconductor:mapconductor-bom:1.3.1（Maven Central）](https://central.sonatype.com/artifact/com.mapconductor/mapconductor-bom/1.3.1)
