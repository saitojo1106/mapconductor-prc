<!--
タイトル: 【Android】MapConductor で距離・面積計測ツールを作る ― ハバーサインと球面過剰で「東京ドーム何個分」まで
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, 地理計算
-->

# はじめに

地図アプリで定番の機能が「距離を測る」「面積を測る」です。ただし作ってみると、地図側の実装より**数値の出し方**で悩みます。

- タップで置いた頂点を `Polyline` / `Polygon` として描き、Undo・クリアができる
- 距離は「区間ごと」と「合計」の両方がほしい。単位は m / km
- 面積は m² だけではピンとこないので ha と「東京ドーム何個分」も出したい
- どの方式で計算しているのか（球面か平面近似か）を画面で確認したい
- MapLibre と Open Mobile Maps を切り替えても計測状態とカメラを維持したい

本記事では MapConductor 1.3.1 の `PolylineState` / `PolygonState` / `MarkerState` と、自前の球面計算を組み合わせて、1画面の計測ツール `MeasureToolScreen.kt` を作った記録をまとめます。計算部分は Composable から切り離した純粋関数にして、JVM のユニットテストで検証しています。

<!-- スクリーンショット: 代表カットは screenshots/demo-measure-tool.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![距離計測モードの初期表示（エミュレータ撮影）](screenshots/demo-measure-tool.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: 面積計測モード（球面面積・ha・東京ドーム換算・外周長） （予定ファイル: `screenshots/issue-22-measure-tool-area.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/MeasureToolScreen.kt`
純粋ロジック: `app/src/main/java/com/example/mapconductorprc/demos/MeasureToolLogic.kt`
テスト: `app/src/test/java/com/example/mapconductorprc/demos/MeasureToolLogicTest.kt`

:::note info
代表スクリーンショットはヘッドレスエミュレータで撮影済みです（面積計測と OMM の実機カットは未撮影）。`:app:testDebugUnitTest`（計測ロジックの10ケースを含む）と `:app:assembleDebug` の成功は確認していますが、実機でのタップ操作・Open Mobile Maps 側の描画は未確認です。
:::

# できあがったもの

| 項目 | 実装 |
|---|---|
| モード切替 | 「距離計測」「面積計測」の2モード。頂点列は共通で、切り替えると `Polyline` / `Polygon` の描き方が変わる |
| 頂点追加 | 地図タップで `GeoPoint` を末尾に追加。頂点は `MarkerState`（先頭だけ赤、他は青） |
| Undo / クリア | 「1つ戻す」で末尾を削除、「クリア」で全消去。どちらも即座に線・面積へ反映 |
| 距離表示 | 総距離（m / km）と区間ごとの距離リスト。3頂点以上なら「閉合した場合の距離」も表示 |
| 面積表示 | 球面過剰による面積（m² / ha）、東京ドーム換算、外周長、投影近似との差（%） |
| プリセット | 皇居外周・東京ドームシティ・日比谷公園の3つ。読み込み時に `fitBounds` で全体表示 |
| 全体表示 | 現在の頂点列のバウンディングボックスへ `fitBounds` |
| プロバイダ切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ、頂点はそのまま再描画 |
| テスト | 距離・外周・面積・日付変更線・整形・プリセットの10ケース |

# 状態設計：頂点列が唯一の真実

この画面が持つ状態は `vertices: List<GeoPoint>` と `mode` だけです。距離も面積も**導出値**として毎回計算します。

```kotlin:MeasureToolScreen.kt
var mode by remember { mutableStateOf(MeasureMode.DISTANCE) }
var vertices by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }

val segmentsMeters = measureSegmentsMeters(vertices)
val pathMeters = segmentsMeters.sum()
val perimeterMeters = measurePerimeterMeters(vertices)
val sphericalArea = measureSphericalAreaSquareMeters(vertices)
val projectedArea = measureProjectedAreaSquareMeters(vertices)
```

頂点が数十個程度なら毎フレーム計算しても問題ありません。状態を二重に持たないので、「Undo したのに面積が古い」「線は消えたのにマーカーが残る」といった不整合が原理的に起きません。派生値は `remember(vertices)` で包んでもよいですが、この規模なら素直に計算するほうが読みやすいです。

# 距離：ハバーサイン公式

2点間の距離は球面距離（大円距離）で計算します。緯度経度をそのままユークリッド距離にすると、東京付近では経度1度の実距離が緯度1度の約0.81倍になるため、斜めの線で数%の誤差が出ます。

```kotlin:MeasureToolLogic.kt
internal fun measureDistanceMeters(
    from: GeoPointInterface,
    to: GeoPointInterface,
): Double {
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * MEASURE_EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
}
```

地球は半径 6,371,008.8m の球とみなします（WGS84 の平均半径）。`h` を `0..1` に丸めているのは、浮動小数点誤差で `sqrt(1 - h)` が負になるのを防ぐためです。

距離計測モードでは**最後の頂点と最初の頂点を結びません**。線を引きながら「いま何メートルか」を見たいので、閉合はユーザーの明示操作にしたいからです。ただし3頂点以上あるときは参考値として閉合時の距離も出しています。

```kotlin
val closing = measureDistanceMeters(points.last(), points.first())
val perimeter = measurePathMeters(points) + closing
```

# 面積：球面過剰（Chamberlain & Duquette）

面積は球面上の多角形として計算します。平面の靴紐公式を緯度経度にそのまま適用すると、東京付近でも高緯度ほど大きくずれます。ここでは Chamberlain & Duquette の球面過剰近似を使います。

```kotlin:MeasureToolLogic.kt
internal fun measureSphericalAreaSquareMeters(ring: List<GeoPointInterface>): Double {
    if (ring.size < 3) return 0.0
    var sum = 0.0
    for (i in ring.indices) {
        val from = ring[i]
        val to = ring[(i + 1) % ring.size]
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        var dLon = Math.toRadians(to.longitude) - Math.toRadians(from.longitude)
        while (dLon > Math.PI) dLon -= 2 * Math.PI
        while (dLon < -Math.PI) dLon += 2 * Math.PI
        sum += dLon * (2 + sin(lat1) + sin(lat2))
    }
    return abs(sum) * MEASURE_EARTH_RADIUS_METERS * MEASURE_EARTH_RADIUS_METERS / 2.0
}
```

ポイントは `dLon` を `[-π, π]` に丸めていることです。これがないと、日付変更線をまたぐリングで経度差が 359.8 度になり、面積が桁違いになります。東京のデモでは出番がありませんが、地図アプリとしては入れておきたい保険です。

検証には解析解を使いました。緯度0〜1度・経度0〜1度の「1度セル」の球面面積は `R² · Δλ · (sin φ₂ − sin φ₁)` で求まります。

```kotlin
val expected = R * R * Math.toRadians(1.0) * Math.sin(Math.toRadians(1.0))
assertEquals(expected, measureSphericalAreaSquareMeters(cell), expected * 0.001)
// 約 12,363,718,145 m²
```

## 投影近似も並べて出す

「球面計算がどれくらい効いているのか」を見せるため、平均緯度での正距円筒投影＋靴紐公式による近似値も計算し、差を画面に出しています。

```kotlin:MeasureToolLogic.kt
val meanLat = Math.toRadians(ring.sumOf { it.latitude } / ring.size)
val metersPerDegree = MEASURE_EARTH_RADIUS_METERS * Math.PI / 180.0
val scaledLon = metersPerDegree * cos(meanLat)
// x = lon * scaledLon, y = lat * metersPerDegree で靴紐公式
```

東京付近の数百メートル四方なら球面との差は 0.1% 未満です。皇居外周のような数km規模でも 1% 未満に収まりますが、プリセットを読み込むと「投影近似: 284.1 ha / 球面との差 +0.00%」のように実測値で確認できます。北海道や離島まで拡大すると差が増えるのが見えて面白いところです。

# 表示：m² だけでは伝わらないので換算する

面積の生値は大きすぎて実感が湧きません。そこで3段階で出します。

```kotlin
internal const val TOKYO_DOME_AREA_SQUARE_METERS = 46_755.0

"面積: ${formatHectares(sphericalArea)}（${formatSquareMeters(sphericalArea)}）"
"東京ドーム ${formatTokyoDomeRatio(sphericalArea)}（1個 = 46,755 m²）"
```

皇居外周プリセットなら `284.1 ha（2,841,166 m²）`、`東京ドーム 60.8 個分` になります。東京ドームシティのプリセットは実測 `2.32 個分` で、ほぼ「東京ドームシティ＝東京ドーム2個分強」という直感と合います。

距離の整形は 1km 未満を m、以上を km に切り替えます。

```kotlin
internal fun formatMeasureDistance(meters: Double): String =
    if (meters >= 1000.0) {
        String.format(Locale.US, "%.2f km", meters / 1000.0)
    } else {
        String.format(Locale.US, "%.0f m", meters)
    }
```

`Locale.US` を明示しているのは、端末のロケールによって小数点がカンマになり、テストが落ちるのを避けるためです。

# UI：地図は全画面、操作は上下のカードに集約

画面構成は既存デモと同じ「全画面の地図＋上下に浮かぶ `Surface`」です。地図を隠さないよう、上はモードとプロバイダ切替だけ、下に数値と操作をまとめました。

```kotlin:MeasureToolScreen.kt
val mapContent: @Composable MapViewScope.() -> Unit = {
    if (mode == MeasureMode.AREA && canMeasureArea) {
        Polygon(polygonState)
    }
    if (vertices.size >= 2) {
        Polyline(polylineState)
    }
    markerStates.forEach { state -> Marker(state) }
    if (focusedMarker != null) {
        InfoBubble(marker = focusedMarker) { /* 頂点番号と座標 */ }
    }
}
```

`PolylineState` / `PolygonState` は `remember(vertices, mode)` で作り直しています。MapConductor の `State` は `fingerPrint` 経由で差分を地図側へ流すので、`points` を差し替えた新しい State を渡せば追加・削除が反映されます。Undo は `vertices.dropLast(1)` だけで、線もマーカーも自動で追随します。面積モードでも頂点が2つの間は `Polyline` で辺をプレビューし、3つ以上になったら `Polygon` の塗りを重ねます。

タップは `onMapClick` で受けます。マーカーやポリラインの上でタップした場合はオーバーレイ側がイベントを吸収するため、頂点が意図せず増えることはありません。

```kotlin
MapLibreMapView(
    modifier = Modifier.fillMaxSize(),
    state = mapLibreState,
    onMapClick = { point -> addVertex(point) },
    content = mapContent,
)
```

頂点マーカーをタップすると `InfoBubble` で「頂点3 / 35.68120, 139.76710 / 412 m 手前から」を出します。番号をマーカー上に描くにはアイコン生成が必要ですが、吹き出しなら追加の描画コードなしで確認できます。

# プリセットと全体表示

毎回タップで頂点を置くのは記事用のスクショでも手間なので、プリセットを用意しました。読み込み時は `GeoRectBounds` を作って `fitBounds` します。

```kotlin
internal fun measureBounds(points: List<GeoPointInterface>): GeoRectBounds? {
    if (points.isEmpty()) return null
    val bounds = GeoRectBounds()
    points.forEach { bounds.extend(it) }
    return bounds
}

fun applyPreset(preset: MeasurePreset) {
    vertices = preset.points.toList()
    val bounds = measureBounds(preset.points) ?: return
    activeState.fitBounds(bounds, MEASURE_FIT_PADDING_PX)
}
```

| プリセット | 頂点数 | 距離（閉合なし / 閉合時） | 面積 |
|---|---|---|---|
| 皇居外周 | 10 | 5.63 km / 6.14 km | 284.1 ha（東京ドーム 60.8 個分） |
| 東京ドームシティ | 4 | 1.02 km / 1.32 km | 10.8 ha（2.32 個分） |
| 日比谷公園 | 4 | 0.89 km / 1.14 km | 8.09 ha（1.73 個分） |

数値はユニットテストで固定しています。プリセットの座標をいじったらテストが落ちるので、記事の表と実装がずれません。

# MapLibre と Open Mobile Maps の切り替え

地図の実装差を吸収するのが MapConductor の `MapViewStateInterface` です。この画面では `activeState` を1つだけ持ち、`fitBounds` をどちらのプロバイダにも同じコードで呼びます。

```kotlin
val activeState: MapViewStateInterface<*> =
    if (useOpenMobileMaps) openMobileMapsState else mapLibreState
```

切り替え時は、いま見ていたカメラ位置を移動先へコピーします。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

`vertices` はプロバイダに依存しないので、切り替えても計測結果はそのままです。`mapContent` も共通のラムダを両方の `MapView` に渡しています。

# テスト：数値計算は画面から切り離す

`MeasureToolLogic.kt` は Android / Compose に依存していないため、通常の JVM テストで検証できます。主なケースは次の通りです。

| テスト | 確認内容 |
|---|---|
| `haversineMatchesKnownDistances` | 東京駅→新宿が約6.08km、緯度1度が約111.2km、同一地点が0m |
| `pathSumsSegmentsAndPerimeterClosesRing` | 区間の合計＝総距離、外周長＝総距離＋閉合区間 |
| `sphericalAreaMatchesAnalyticLatLonCell` | 1度セルの解析解と0.1%以内で一致 |
| `sphericalAreaNormalizesAntimeridianCrossing` | 日付変更線をまたぐリングが同じ形のリングと一致 |
| `projectedAreaApproximatesSphericalForSmallPolygons` | 東京の約100m四方で球面と投影近似が0.5%以内 |
| `areaIgnoresClosingVertexAndDegenerateRings` | 閉合頂点の重複、2頂点、同一点3つで0 |
| `boundsContainEveryVertex` | バウンディングボックスが全頂点を含む／空は null |
| `distanceAndAreaFormatting` | m / km / m² / ha / 東京ドーム換算の文字列 |
| `areaDifferencePercentHandlesZeroProjection` | 投影近似0のとき0除算しない |
| `presetsAreUsableForBothModes` | プリセットの頂点数・距離・面積・一意なID |

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

# ハマったところ：パッケージ内の private 定数の重複

この機能とは直接関係ありませんが、作業時点の `main` でビルドが通らない状態になっていました。原因は、同じ `demos` パッケージの複数ファイルが `private const val EARTH_RADIUS_METERS` と `internal fun distanceMetersBetween(...)` をそれぞれ定義していたことです。Kotlin 2.4 では同一パッケージのトップレベル宣言名が衝突し、`Conflicting declarations` になります。

今回は計算用の定数・関数を `MEASURE_...` / `measure...` と画面ごとに一意な名前にし、既存側も `CURRENT_LOCATION_EARTH_RADIUS_METERS`、`PROJECTION_EARTH_RADIUS_METERS`、`CIRCLE_GEOFENCE_EARTH_RADIUS_METERS`、`DRAG_TRACK_EARTH_RADIUS_METERS` へリネームして解消しました。**同じパッケージにデモ画面を増やすときは、トップレベルの定数名・関数名まで含めて一意にする**のが教訓です。

# まとめ

- 頂点列1つを状態にすれば、`Polyline` / `Polygon` / `Marker` の同期は State の再生成で済む
- 距離はハバーサイン、面積は球面過剰。どちらも数十行の純粋関数で、JVM テストで解析解と突き合わせられる
- 面積は ha と東京ドーム換算まで出すと、数字の大きさが伝わる
- 投影近似を並べて出すと、球面計算のありがたみが画面で説明できる
- `MapViewStateInterface` を1つ持てば、プロバイダ切替後もカメラと計測状態を維持できる

次の発展としては、測地線に沿った辺の中間点表示、GeoJSON エクスポート、標高を加味した3D距離などが考えられます。
