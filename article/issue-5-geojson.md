<!--
タイトル: 【Android】MapConductor 1.3.1 の GeoJSON レイヤーを試す（Point / LineString / Polygon を一括描画）
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, GeoJSON
-->

# はじめに

前の記事では、MapConductor でマーカーを個別に置いたり、アイコンを差し替えたりしてきました。今回は一歩進めて、**GeoJSON の FeatureCollection をそのまま地図に載せる**方法を試します。

MapConductor 1.3.1 の BOM には GeoJSON 専用のモジュール `com.mapconductor:geojson` が含まれていて、これを使うと `FeatureCollection` の中身（Point / LineString / Polygon）をレイヤーとして一括描画できます。`Marker` や `Polyline` などの Composable をフィーチャーごとに並べるのではなく、**パース済みのデータ一覧をレイヤーに渡すだけ**で済むのがポイントです。

本記事では東京駅周辺のサンプルデータ（駅の Point、路線の LineString、エリアの Polygon を含む13フィーチャー）を `assets` に置き、`GeoJsonScreen.kt` で次のことを実装しました。

- `GeoJSONParser.parseStream()` で FeatureCollection をストリームパースして描画
- ジオメトリ種別・フィーチャー id ごとのカスタムスタイル（`GeoJSONStyleProviderInterface`）
- 点 / 線 / 面の表示切替、線幅・点半径・透明度のスライダー、レイヤー表示切替
- `GeoJSONLayerState.processClick()` によるタップ判定とプロパティ表示
- MapLibre ↔ Open Mobile Maps の切り替え＋カメラ引き継ぎ

<!-- スクリーンショット: 代表カットは screenshots/demo-geojson.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->

# 結論：使った API 一覧

| 対象 | API | 役割 |
|---|---|---|
| 依存 | `com.mapconductor:geojson`（BOM 1.3.1） | GeoJSON レイヤーモジュール |
| パース | `GeoJSONParser.parseStream(input)` | FeatureCollection を `List<GeoJSONFeature>` に変換（ストリーム処理） |
| データモデル | `GeoJSONFeature` / `GeoJSONGeometry` / `LonLat` | 軽量な静的フィーチャーとジオメトリ（Point〜MultiPolygonまで） |
| レイヤー | `MapViewScope.GeoJSONLayer(state, features)` | ラスタタイル経由でフィーチャーを描画する Composable |
| レイヤー状態 | `GeoJSONLayerState` | `opacity` / `strokeWidth` / `pointRadius` / `visible` 等のミュータブル状態とタップコールバック |
| スタイル拡張 | `GeoJSONStyleProviderInterface` / `GeoJSONTileRenderer.LayerStyle` | フィーチャーごとに色・線幅・点半径を差し替える |
| タップ判定 | `GeoJSONLayerState.processClick(geoPoint, pixelTolerance, zoom)` | 描画中フィーチャーとのヒットテスト |

描画方式は、レイヤー内部でフィーチャーをタイル画像（ラスタ）に描いて `RasterLayer` として載せる形です。そのため大量のフィーチャーでも、フィーチャーごとに Compose のステートオブジェクトを作らずに済みます。一方で、ベクタレイヤーのようなネイティブのフィーチャークエリは使えず、タップ判定は `processClick()` で自前で行う必要があります（後述）。

# 依存関係：`geojson` は BOM 1.3.1 に含まれます

まず「使いたいモジュールが 1.3.1 の BOM に入っているか」を確認しました。`com.mapconductor:mapconductor-bom:1.3.1` の POM の `dependencyManagement` に `com.mapconductor:geojson:1.3.1` が含まれていて、バージョンを個別に書かずに済みます。同梱一覧には `heatmap`、`kml`、`marker-clustering` などもあり、座標は `com.mapconductor:geojson`（アーティファクト名は `geojson`）です。

```toml:gradle/libs.versions.toml
[libraries]
mapconductor-bom = { group = "com.mapconductor", name = "mapconductor-bom", version.ref = "mapconductorBom" }
mapconductor-core = { group = "com.mapconductor", name = "core" }
mapconductor-compose = { group = "com.mapconductor", name = "compose" }
mapconductor-geojson = { group = "com.mapconductor", name = "geojson" }
# プロバイダ側（for-maplibre / for-openmobilemaps）は既存のまま
```

```kotlin:app/build.gradle.kts
dependencies {
    implementation(platform(libs.mapconductor.bom))
    implementation(libs.mapconductor.core)
    implementation(libs.mapconductor.compose)
    implementation(libs.mapconductor.geojson)
    implementation(libs.mapconductor.maplibre)
    // …
}
```

解決後の確認コマンドでも、BOM の制約（constraint）で 1.3.1 にそろっています。

```bash
./gradlew :app:dependencyInsight --dependency com.mapconductor:geojson --configuration debugRuntimeClasspath
# com.mapconductor:geojson:1.3.1 (by constraint)
```

# サンプルデータ

東京駅周辺を題材に、Point 7件・LineString 3件・Polygon 3件の計13フィーチャーを `app/src/main/assets/tokyo_station.geojson` に置きました。座標は GeoJSON 標準どおり `[経度, 緯度]` の順です。

```json:app/src/main/assets/tokyo_station.geojson（要点のみ）
{
  "type": "FeatureCollection",
  "features": [
    {
      "type": "Feature",
      "id": "tokyo-station",
      "geometry": { "type": "Point", "coordinates": [139.7671, 35.6812] },
      "properties": { "name": "東京駅", "kind": "station", "description": "山手線・中央線・東海道新幹線の接続駅" }
    },
    {
      "type": "Feature",
      "id": "yamanote-line",
      "geometry": { "type": "LineString", "coordinates": [[139.7633, 35.6752], [139.7671, 35.6812], [139.7709, 35.6918], [139.7731, 35.6984]] },
      "properties": { "name": "山手線（有楽町〜秋葉原）", "kind": "line", "description": "東京駅周辺を南北に結ぶ区間" }
    },
    {
      "type": "Feature",
      "id": "marunouchi-area",
      "geometry": { "type": "Polygon", "coordinates": [[[139.76, 35.685], [139.77, 35.6855], [139.771, 35.678], [139.764, 35.6765], [139.7595, 35.68], [139.76, 35.685]]] },
      "properties": { "name": "丸の内ビジネスエリア", "kind": "area", "description": "東京駅西側のオフィス街エリア" }
    }
    // …以下、Point が計7件、路線 LineString が計3件、エリア Polygon が計3件
  ]
}
```

各フィーチャーにはトップレベルの `id` と、`properties` に `name` / `kind` / `description` を持たせています。パーサーは `id` を `GeoJSONFeature.id` に、`properties` をそのまま `Map<String, Any?>` に格納します。この `id` は後述のスタイル振り分けと、選択中フィーチャーの同一性チェックに使います。

# 読み込みとパース：`GeoJSONParser.parseStream()`

読み込みは `assets` から `InputStream` を開き、`Dispatchers.IO` で `GeoJSONParser.parseStream()` を呼びます。

```kotlin:GeoJsonScreen.kt（要点のみ）
val context = LocalContext.current

LaunchedEffect(Unit) {
    try {
        features = withContext(Dispatchers.IO) {
            context.assets.open(GEOJSON_ASSET).use { input ->
                GeoJSONParser.parseStream(input)
            }
        }
    } catch (e: Exception) {
        loadError = e.message ?: e.javaClass.simpleName
    }
}
```

`parseStream()` は Android の `JsonReader` で FeatureCollection をストリーム処理し、ファイルを丸ごとメモリに載せないのが売りです。大きなファイル（10MB級）でもフィーチャー1件ずつ処理されます。

注意点として、`parseStream()` が受け付けるのはトップレベルが `FeatureCollection` の形式だけです。単体の `Feature` やベアなジオメトリを渡したい場合は `GeoJSONParser.parse(json: String)`（戻り値は `List<GeoJSONFeatureState>`）を使う側になります。今回は assets の FeatureCollection なので `parseStream` で十分でした。

戻り値の `GeoJSONFeature` は Compose のステートを持たない軽量データクラスで、`geometry` と `properties` に加えて、フィーチャー単位の `strokeColor` / `fillColor` / `strokeWidth` / `pointRadius` / `visible` の上書きフィールドを持ちます。ただし `parseStream()` はこれらのスタイルフィールドを自動では設定しません（全部 `null` / デフォルト）。色の振り分けは次節のスタイルプロバイダで行います。

# 描画：`GeoJSONLayer()`

レイヤーの追加は、MapView のコンテンツスコープ内で1行です。

```kotlin:GeoJsonScreen.kt（要点のみ）
val mapContent: @Composable MapViewScope.() -> Unit = {
    GeoJSONLayer(state = layerState, features = visibleFeatures)
}
```

`features` に渡すリストが変わると、レイヤー内部で再描画され、タイル URL のキャッシュバスターが更新されて新しいタイルが要求されます。この性質を利用して、点 / 線 / 面の表示切替は「リストを絞り込む」だけで実装しました。

```kotlin:GeoJsonScreen.kt（要点のみ）
val visibleFeatures = remember(features, showPoints, showLines, showPolygons) {
    features.filter { feature ->
        feature.isPointKind() && showPoints ||
            feature.isLineKind() && showLines ||
            feature.isPolygonKind() && showPolygons ||
            (!feature.isPointKind() && !feature.isLineKind() && !feature.isPolygonKind())
    }
}
```

ここで `isPointKind()` 等は `feature.geometry` の型（`GeoJSONGeometry.Point` 等）を見ています。なお、`GeoJSONLayer` にはもう一つ、`GeoJSONFeatureState` を子 Composable（`GeoJSONFeature(state)` / `GeoJSONFeatures(states)`）としてぶら下げるリアクティブな使い方もありますが、フィーチャーが多い静的なデータでは `features` 引数に軽量な `GeoJSONFeature` を渡す方が、フィーチャーごとに Compose の snapshot state を作らずに済むため推奨されます。今回は assets の静的データなのでこちらを選びました。

# スタイル：レイヤー既定値と `GeoJSONStyleProviderInterface`

`GeoJSONLayerState` はレイヤー全体の既定スタイルを持ちます。

```kotlin
val layerState = remember {
    GeoJSONLayerState(
        opacity = 1f,
        strokeWidth = 2.5f,
        pointRadius = 9f,
        styleProvider = TokyoGeoJsonStyleProvider,
        onClick = { feature, position -> /* 選択中フィーチャーを更新 */ },
    )
}
```

各プロパティは Compose の `mutableStateOf` で保持されているため、`layerState.strokeWidth = it` のように直接書き換えると再描画されます。画面下部のスライダーはこの書き換えで実装しています。

```kotlin:GeoJsonScreen.kt（要点のみ）
Text("線幅: ${layerState.strokeWidth}")
Slider(
    value = layerState.strokeWidth,
    onValueChange = { layerState.strokeWidth = it },
    valueRange = 1f..6f,
)
```

色をジオメトリ種別ごとに変えるには、`GeoJSONStyleProviderInterface`（`fun interface`）を実装して `styleProvider` に渡します。引数は対象フィーチャーと、レイヤー既定値から組み立てられた `GeoJSONTileRenderer.LayerStyle`（`strokeColor` / `fillColor` は Android の `Int` 色、`strokeWidth` / `pointRadius` は `Float`）です。

```kotlin:GeoJsonScreen.kt（要点のみ）
private val TokyoGeoJsonStyleProvider = GeoJSONStyleProviderInterface { feature, defaultStyle ->
    when (feature.geometry) {
        is GeoJSONGeometry.Point, is GeoJSONGeometry.MultiPoint -> {
            GeoJSONTileRenderer.LayerStyle(
                strokeColor = android.graphics.Color.argb(255, 255, 255, 255),
                fillColor = android.graphics.Color.argb(255, 230, 0, 18), // 駅ピンは赤
                strokeWidth = defaultStyle.strokeWidth,
                pointRadius = defaultStyle.pointRadius,
            )
        }
        is GeoJSONGeometry.LineString, is GeoJSONGeometry.MultiLineString -> {
            val lineColor = when (feature.id) {
                "yamanote-line" -> android.graphics.Color.argb(255, 128, 194, 65)
                "marunouchi-line" -> android.graphics.Color.argb(255, 200, 30, 60)
                "keiyo-line" -> android.graphics.Color.argb(255, 30, 90, 200)
                else -> defaultStyle.strokeColor
            }
            GeoJSONTileRenderer.LayerStyle(
                strokeColor = lineColor,
                fillColor = lineColor,
                strokeWidth = defaultStyle.strokeWidth * 1.6f, // 線は太めに
                pointRadius = defaultStyle.pointRadius,
            )
        }
        is GeoJSONGeometry.Polygon, is GeoJSONGeometry.MultiPolygon -> {
            // id に応じて緑（皇居）・紫（丸の内）・青緑（日本橋）を使い分ける
            // …
        }
        else -> defaultStyle
    }
}
```

ライブラリ同梱の既定プロバイダ `DefaultGeoJSONStyleProvider` は「フィーチャー側のスタイルが設定されていればそれを、なければレイヤー既定値を使う」という解決をします。今回はパース結果にスタイルが入っていないので、カスタムプロバイダで種別ごとに色を割り当て、線幅・点半径だけレイヤー設定を引き継ぐ形にしました。これにより、スライダーで線幅を変えると線・面の縁・点の縁の太さがまとめて動き、点半径は駅ピンの大きさだけに効きます。

色は `android.graphics.Color.argb()` の `Int` で渡す点に注意してください。Compose の `Color` 型ではありません。

# タップ判定：`processClick()` を Map のクリックに転送する

GeoJSON レイヤーにクリックリスナーの自動登録はありません。MapConductor の MapView はクリックリスナーのスロットが1つしかないため、地図クリックを `GeoJSONLayerState.processClick()` に手動で転送します。

```kotlin:GeoJsonScreen.kt（要点のみ）
fun handleMapClick(point: GeoPoint) {
    val zoom = if (useOpenMobileMaps) {
        openMobileMapsState.cameraPosition.zoom
    } else {
        mapLibreState.cameraPosition.zoom
    }
    val consumed = layerState.processClick(
        geoPoint = point,
        pixelTolerance = 24.0,
        zoom = zoom,
    )
    if (!consumed) {
        selectedFeature = null
        selectedPosition = null
    }
}

// MapView 側
MapLibreMapView(
    state = mapLibreState,
    onMapClick = { point -> handleMapClick(point) },
    content = mapContent,
)
```

`processClick()` は、渡した地点に重なる描画中フィーチャーがあれば `true` を返し、状態生成時に登録した `onClick` コールバック（フィーチャーとヒット位置）を呼びます。ヒットしなければ `false` を返します。

引数の `pixelTolerance` と `zoom` を渡すと、許容距離がピクセル基準で解釈されます（内部でワールド座標の許容距離に換算されます。点は線の2倍の許容距離になります）。ズームが変わっても当たり判定の感覚が一定になるので、こちらがおすすめです。省略するとワールド座標基準の既定許容距離になります。今回は24.0ピクセルで、指でタップしやすい大きさにしています。

選択中フィーチャーは画面上部のパネルに「名前（ジオメトリ種別）」「description」「クリックした緯度経度」を表示するだけにしています。`InfoBubble` は `MarkerState` を前提とするため、GeoJSON フィーチャー単体ではそのまま使えません。吹き出しを出したい場合は、ヒット位置で `MarkerState` を作って `InfoBubble(marker = …)` に渡すのが現実解になります。

種別の表示をオフにしたフィーチャーは描画リストから外れるため、当たり判定の対象からも外れます。選択中にその種別をオフにすると選択状態も解除しています。

# プロバイダ切り替え＋カメラ引き継ぎ

地図の出し方とプロバイダ切り替えは、`HelloMapScreen.kt` と同じ方式です。GeoJSON レイヤーはラスタタイル経由で描画されるため、`RasterLayer` としてどちらのプロバイダでも同じコンテンツを渡せます。

```kotlin:GeoJsonScreen.kt（要点のみ）
var useOpenMobileMaps by remember { mutableStateOf(false) }

val mapLibreState = rememberMapLibreMapViewState(
    cameraPosition = INITIAL_CAMERA,
    mapDesign = MapLibreDesign.OsmBrightJa,
)
val openMobileMapsState = rememberOpenMobileMapsMapViewState(
    cameraPosition = INITIAL_CAMERA,
    mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
)

val mapContent: @Composable MapViewScope.() -> Unit = {
    GeoJSONLayer(state = layerState, features = visibleFeatures)
}

// 切り替え先に、いま見ていたカメラ位置を引き継ぐ
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

切り替え時のカメラ引き継ぎは既存画面のコピーで、ここでも変えていません。

# スクショ

<!-- スクリーンショット: 代表カットは screenshots/demo-geojson.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![GeoJSON レイヤー全体（MapLibre・エミュレータ撮影）](screenshots/demo-geojson.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: GeoJSON レイヤー全体（Open Mobile Maps） （予定ファイル: `screenshots/issue5-geojson-openmobilemaps.png`）

> 📷 未撮影（実機撮影待ち）: 駅（Point）をタップしてフィーチャー情報を表示 （予定ファイル: `screenshots/issue5-geojson-selected-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 点 / 線 / 面を切り替えた状態 （予定ファイル: `screenshots/issue5-geojson-filtered-maplibre.png`）

:::note info
Open Mobile Maps のスクショは、前記事のとおり OpenGL ES 3.2 対応端末（実機）で撮る必要があります。Mac のエミュレータでは地図も真っ白になりますが、GeoJSON のタップ判定だけは動いてしまうので、表示の確認は実機で行ってください。
:::

# ハマりどころ・注意

- **`parseStream()` は FeatureCollection 専用です。** トップレベルが `Feature` やベアなジオメトリの文字列では使えません。その場合は `GeoJSONParser.parse(json)`（`List<GeoJSONFeatureState>` を返すリアクティブ版）か `parseFeature()` を使います。
- **パース結果にスタイルは入りません。** `parseStream()` が作る `GeoJSONFeature` のスタイル系フィールドはすべて未設定なので、`DefaultGeoJSONStyleProvider` のままではレイヤー既定色で一律に描かれます。色分けしたいときは、フィーチャーを `copy()` してスタイルを設定するか、カスタム `GeoJSONStyleProviderInterface` で解決します。今回は後者を取りました。
- **色は Android の `Int`（ARGB）です。** Compose の `Color` ではありません。`android.graphics.Color.argb(...)` で作ります。
- **タップ判定は手動転送が必要です。** レイヤーにクリックの自動登録はなく、MapView の唯一のクリックスロットから `processClick()` を呼ぶのが前提です。`processClick()` は描画中（＝現在 `features` に入っている）フィーチャーに対してのみ効きます。
- **レイヤーはラスタタイル描画です。** ネイティブのベクタレイヤーのようにフィーチャークエリはできません。また、タイル描画なので大量フィーチャーでも軽い反面、スタイルや `features` を変えるたびにタイル URL のキャッシュバスターが回ります。スライダーをドラッグし続けるとその都度再描画される点は、実機スクショで滲み方と併せて確認したいところです。
- **大きなデータでは `parseStream()`＋`GeoJSONFeature` 一択です。** 読み込みは `Dispatchers.IO` で行い、静的な一覧は `features` 引数に渡します。`GeoJSONFeatureState` をフィーチャーごとに作るリアクティブ版は「個別に更新したい少量のフィーチャー」向けです。
- **GeoJSON Text Sequences もサポートされています。** RFC 8142 のレコード区切りで流れてくるデータは `GeoJSONSeqParser.parse(file)` / `streamParse` が使えます。今回は対象外でしたが、ストリーミングで受け取るデータにはこちらが合います。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `geojson`）。カタログ一覧から開けます。

# プロバイダ間で見比べるポイント

スクショを撮ったら、次の観点で MapLibre と Open Mobile Maps を比べます。

| 観点 | 見方 |
|---|---|
| タイルの滲み | ラスタ描画のため、ズーム時に線・面の縁がにじむか。両プロバイダでタイル取得・キャッシュの扱いが違うか |
| 色の見え方 | 駅ピンの赤、路線の色分け、エリアの半透明塗りが両方で同じ色調か |
| タップ判定の感覚 | 同じピクセル許容距離でも、座標系の差で当たり具合が変わらないか |
| カメラ引き継ぎ | 切り替え時に中心・ズームがずれないか |
| 表示切替 | 点 / 線 / 面をオフ→オンにしたとき、再描画が両プロバイダで効くか |

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加した依存：`com.mapconductor:geojson`（BOM 1.3.1 の制約で解決、バージョン直書きなし）
- 追加したファイル：`GeoJsonScreen.kt`、`assets/tokyo_station.geojson`、本記事ドラフト
- 編集していないファイル：`MainActivity.kt`、`HelloMapScreen.kt`、`CatalogScreen.kt`

# まとめ

- 1.3.1 では、`com.mapconductor:geojson` を依存に追加するだけで、GeoJSON の FeatureCollection をそのまま地図に載せられました。パース（`parseStream`）、描画（`GeoJSONLayer`）、スタイル（レイヤー状態＋スタイルプロバイダ）、タップ判定（`processClick`）がモジュール内に揃っています。
- フィーチャーごとに Composable を並べる必要がなく、データ一覧の差し替えだけで表示切替や再描画ができる点が、大量データや外部データ表示との相性が良さそうです。
- 一方で、レイヤーはラスタタイル描画で、タップ判定は手動転送が前提です。「載せるだけ」なら簡単ですが、インタラクションを足すときは `processClick` の転送を忘れないようにしてください。

# 参考リンク

- [MapConductor/android-geojson-layer（GitHub）](https://github.com/MapConductor/android-geojson-layer)
- [MapConductor: GeoJSON Layer](https://docs-android.mapconductor.com/experimental/geojson-layer)
- [com.mapconductor:geojson:1.3.1（Maven Central）](https://central.sonatype.com/artifact/com.mapconductor/geojson/1.3.1)
- [com.mapconductor:mapconductor-bom:1.3.1（Maven Central）](https://central.sonatype.com/artifact/com.mapconductor/mapconductor-bom/1.3.1)
