<!--
タイトル: 【Android】MapConductor の RasterLayer で地理院タイルを、GroundImage で画像オーバーレイを重ねる
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, 国土地理院
-->

# はじめに

前の記事では、MapConductor の共通 Compose API でマーカーや図形を描き、MapLibre と Open Mobile Maps を実行時に切り替えました。今回は地図そのものと、その上に重ねる画像の話です。

- `RasterLayer`: URL テンプレートで指定した XYZ タイルをラスター画像として重ねる
- `GroundImage`: 1枚の画像を、指定した緯度経度の範囲（`GeoRectBounds`）に貼る

この2つを使って、国土地理院の公開タイル（標準地図・淡色地図・全国最新写真シームレス）を切り替え、不透明度を調整できる画面と、東京駅〜皇居エリアに自作の画像オーバーレイを重ねて表示／非表示と不透明度を切り替える画面を1つにまとめました。

この画面は `CatalogScreen` に登録済みです（デモ ID: `ground-raster`）。カタログ一覧から開けます。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/GroundRasterScreen.kt`

:::note info
このドラフトの時点で、ビルドは確認済みです。代表スクリーンショットはヘッドレスエミュレータで撮影済みですが、実機での表示確認は未実施です。特に Open Mobile Maps 側のラスター／GroundImage 表示は、公開前に実機（OpenGL ES 3.2 対応端末）で確認してください。
:::

# 結論：使った API（MapConductor 1.3.1 で確認したこと）

依存は既存の BOM 1.3.1 のままです。新しいモジュールは追加していません（`core` と `compose`、および両プロバイダ実装がすでに含まれます）。

```toml:gradle/libs.versions.toml
mapconductorBom = "1.3.1"
```

署名は 1.3.1 の AAR（`core` / `compose` の classes.jar）を `javap` で読み、実際にコンパイルして確かめました。代表的なものは次のとおりです。

## RasterLayer 側

```kotlin
// com.mapconductor.core.raster.RasterLayerState
RasterLayerState(
    source: RasterLayerSource,
    opacity: Float = 1f,
    visible: Boolean = true,
    zIndex: Int = 0,
    userAgent: String = "MapConductor/RasterLayerAgent(https://mapconductor.com)",
    debug: Boolean = false,
    id: String? = null,
    extraHeaders: Map<String, String>? = null,
)

// com.mapconductor.core.raster.RasterLayerSource.UrlTemplate
RasterLayerSource.UrlTemplate(
    template: String,                       // "{z}/{x}/{y}" 形式の URL テンプレート
    tileSize: Int = 512,
    minZoom: Int? = null,
    maxZoom: Int? = null,
    attributionRules: List<AttributionRule> = emptyList(),
    scheme: TileScheme = TileScheme.XYZ,   // XYZ / TMS
)
```

`RasterLayerSource` には他にも `TileJson(url)` と `ArcGisService(serviceUrl)` がありますが、この記事では一番素直な `UrlTemplate` を使います。

Compose 側は `MapViewScope` の中で呼ぶ形で、State を渡す版とパラメータを直接渡す版があります。

```kotlin
RasterLayer(state: RasterLayerState)
RasterLayer(source, opacity, visible, zIndex, userAgent, id, extraHeaders)
```

## GroundImage 側

```kotlin
// com.mapconductor.core.groundimage.GroundImageState
GroundImageState(
    bounds: GeoRectBounds,                  // southWest / northEast の2点で矩形を指定
    image: Drawable,
    opacity: Float = 1f,
    tileSize: Int = 512,
    clickable: Boolean = true,
    id: String? = null,
    extra: Serializable? = null,
    onClick: ((GroundImageEvent) -> Unit)? = null,
)
```

Compose 側も2つの形があります。

```kotlin
GroundImage(state: GroundImageState)
GroundImage(bounds, image, opacity, tileSize, id, extra, onClick)
```

注意点が2つあります。

- `GroundImageState` には `visible` プロパティがありません。表示／非表示は「`GroundImage(...)` を呼ぶか呼ばないか」で切り替えます（後述）。
- `GeoRectBounds.center` と `GroundImageEvent.clicked` は nullable です。そのまま `.latitude` 等に触るとコンパイルエラーになるので、このサンプルでは中心座標を直接書き、タップ位置は `?.let` で受けています。

# 地理院タイルを RasterLayer で重ねる

## タイル URL とズーム範囲

国土地理院の公開タイルは API キー不要で、`{z}/{x}/{y}` の XYZ 形式で取得できます。サンプルで切り替えられるようにしたのは次の3種類です（いずれも 256px タイル、ズーム 2〜18）。

| 画面の名前 | データ ID | URL テンプレート | 拡張子 |
|---|---|---|---|
| 標準地図 | `std` | `https://cyberjapandata.gsi.go.jp/xyz/std/{z}/{x}/{y}.png` | png |
| 淡色地図 | `pale` | `https://cyberjapandata.gsi.go.jp/xyz/pale/{z}/{x}/{y}.png` | png |
| 写真 | `seamlessphoto` | `https://cyberjapandata.gsi.go.jp/xyz/seamlessphoto/{z}/{x}/{y}.jpg` | jpg |

```kotlin:demos/GroundRasterScreen.kt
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

    fun template(): String =
        "https://cyberjapandata.gsi.go.jp/xyz/$tileId/{z}/{x}/{y}.$extension"

    fun source(): RasterLayerSource.UrlTemplate = RasterLayerSource.UrlTemplate(
        template = template(),
        tileSize = 256,      // 地理院タイルは 256px。既定値 512 のままでは合わないため明示する
        minZoom = minZoom,
        maxZoom = maxZoom,
        attributionRules = listOf(
            AttributionRule(attribution = "地理院タイル（国土地理院）"),
        ),
        scheme = TileScheme.XYZ,
    )
}
```

ポイントは `tileSize = 256` です。`UrlTemplate` の既定値は 512 なので、地理院タイルでは明示しないと解像度がずれます（1.3.1 の `javap` で既定値 512 を確認済み）。拡張子も地図は `.png`、写真は `.jpg` と違うので、種類ごとに持たせています。

## State を作ってプロパティを書き換える

`RasterLayerState` の `source` / `opacity` / `visible` 等は Compose の snapshot state で持たれます。画面側では State を一度だけ作り、ボタンやスライダーからプロパティを書き換えるだけで地図側に反映されます（1.3.1 の fingerprint には source と opacity のハッシュが含まれており、変更が検知される作りになっていました）。

```kotlin:demos/GroundRasterScreen.kt
val rasterLayerState = remember {
    RasterLayerState(
        source = GsiTileType.Standard.source(),
        opacity = 1.0f,
        visible = true,
        zIndex = 1,
        id = "gsi-raster",
    )
}

// ボタンで種類を切り替える
Button(onClick = {
    selectedTile = tile
    rasterLayerState.source = tile.source()
}) { Text(tile.toString()) }

// スライダーで不透明度を調整する
Slider(
    value = rasterLayerState.opacity,
    onValueChange = { rasterLayerState.opacity = it },
    valueRange = 0f..1f,
)
```

初期状態では不透明度 1.0 で、地理院タイルが画面いっぱいに表示されます。スライダーを下げると下のベースマップ（MapLibre は `OsmBrightJa`、Open Mobile Maps は `OpenStreetMapJapan`）が透けます。

ベースマップ側の設定は前回の `HelloMapScreen.kt` と同じで、プロバイダを替えても `mapContent` の中身は変わりません。

```kotlin:demos/GroundRasterScreen.kt
val mapContent: @Composable MapViewScope.() -> Unit = {
    RasterLayer(rasterLayerState)
    if (groundImageVisible) {
        GroundImage(groundImageState)
    }
    Marker(tokyoMarkerState)
    Marker(palaceMarkerState)
    // …
}
```

<!-- スクリーンショット: 代表カットは screenshots/demo-ground-raster.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![地理院タイル（標準地図・エミュレータ撮影）](screenshots/demo-ground-raster.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: 地理院タイル（淡色地図） （予定ファイル: `screenshots/issue-6-gsi-pale-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 地理院タイル（写真） （予定ファイル: `screenshots/issue-6-gsi-photo-maplibre.png`）

## 出典（クレジット）の注意点

地理院タイルを使うときは出典の明記が必要です。このサンプルでは2重にしています。

1. `RasterLayerSource.UrlTemplate` の `attributionRules` に `AttributionRule(attribution = "地理院タイル（国土地理院）")` を渡す
2. 画面下部のパネルに「出典: 地理院タイル（国土地理院）」というテキストを表示する

出典表記がライブラリ側の帰属表示（attribution overlay）にどう出るかは実機スクショで確認します（TODO）。いずれにしても、画面上に常に見える形で出典を出すのが安全です。

利用条件については、利用前に必ず最新の規約と各タイルの備考を確認してください。基本的な考え方は次のとおりです（2026年12月時点で確認した範囲）。

- 地理院タイルは国土地理院コンテンツ利用規約に従って利用できます。一覧は「地理院タイル一覧」（https://maps.gsi.go.jp/development/）にあります。
- 地理院サーバ上のタイルをリアルタイムに読み込んで表示するソフトウェアの場合、出典の明示のみで申請不要と案内されているケースがあります。出典は「国土地理院」または「地理院タイル」等と記載します。
- ただしタイルによっては追加の出所明示が必要な場合があります。全国最新写真（シームレス）も、データソースごとに撮影期間や出典が異なるため、一覧の備考を確認してください。
- 基本測量成果にあたるタイルなど、申請が必要になる場合もあります。商用利用や大量アクセス、加工して配布する場合は、規約だけでなく手続きの要否も含めて確認が必要です（https://maps.gsi.go.jp/help/use.html）。

「API キー不要＝自由に使える」ではなく、「出典明記が前提で、タイルごとに条件がある」と捉えるのが正しい使い方です。

## 通信の前提

RasterLayer はタイル画像をネットワークから取ります。Android では `AndroidManifest.xml` の `INTERNET` パーミッションが必要です（このサンプルアプリには既に入っています）。オフラインではタイルは表示されません。

また `RasterLayerState` の `userAgent` の既定値は `MapConductor/RasterLayerAgent(https://mapconductor.com)` です。アクセス集中を避ける観点からも、実運用では自分のアプリを識別できる User-Agent や適切なキャッシュ／スロットリングを検討してください（今回のサンプルでは既定値のままにしています）。

# GroundImage で画像オーバーレイを重ねる

## 範囲は GeoRectBounds で指定する

`GroundImageState` の第1引数は `GeoRectBounds(southWest, northEast)` です。サンプルでは東京駅〜皇居エリアを覆う範囲にしています。

```kotlin:demos/GroundRasterScreen.kt
private val GROUND_BOUNDS = GeoRectBounds(
    southWest = GeoPoint(35.6700, 139.7400),
    northEast = GeoPoint(35.6950, 139.7800),
)
```

画像はこの矩形いっぱいに引き伸ばされて貼られます。写真のようにアスペクト比を保ちたい場合は、画像側の縦横比と bounds の縦横比（経度方向は緯度で補正が要ります）を合わせておかないと歪みます。

## 画像は Bitmap から生成する

このサンプルではリソース画像を用意せず、アプリ内で `Bitmap` を描いて `BitmapDrawable` にしています。半透明の地色＋斜線＋円と十字＋ラベルを描くことで、「どの範囲に、どの向きで貼られたか」がスクショで読み取れるようにしました。

```kotlin:demos/GroundRasterScreen.kt
private fun createGroundImageDrawable(context: Context): Drawable {
    val size = 1024
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    // 半透明の地色
    canvas.drawRect(/* … */)
    // 斜線、中央の円と十字、枠、"DEMO" / "東京駅〜皇居" の文字
    return BitmapDrawable(context.resources, bitmap)
}

val groundImageState = remember(context) {
    GroundImageState(
        bounds = GROUND_BOUNDS,
        image = createGroundImageDrawable(context),
        opacity = 0.55f,
        tileSize = 512,
        clickable = true,
        id = "demo-ground-image",
        onClick = { event -> /* … */ },
    )
}
```

実務ではここを自社の画像リソースや、サーバから取得した画像の `Drawable` に置き換えるだけです。`image` の差し替えも State のプロパティとして可能です（fingerprint に image が含まれます）。

## 表示／非表示と不透明度

前述のとおり `GroundImageState` に `visible` はありません。そのため表示／非表示は呼び出し自体で切り替えます。

```kotlin:demos/GroundRasterScreen.kt
val mapContent: @Composable MapViewScope.() -> Unit = {
    RasterLayer(rasterLayerState)
    if (groundImageVisible) {
        GroundImage(groundImageState)
    }
    // …
}
```

不透明度は `RasterLayer` と同じく State のプロパティ書き換えで効きます。

```kotlin
Slider(
    value = groundImageState.opacity,
    onValueChange = { groundImageState.opacity = it },
    valueRange = 0f..1f,
    enabled = groundImageVisible,
)
```

## クリックイベント

`clickable = true` のとき、`onClick` に `GroundImageEvent` が返ります。`event.clicked` はタップされた緯度経度ですが nullable なので、`?.let` で受けます。サンプルではタップ座標を画面下部に表示します。

```kotlin
onClick = { event ->
    event.clicked?.let { clicked ->
        groundClickMessage.value = String.format(
            Locale.US,
            "GroundImage タップ: %.4f, %.4f",
            clicked.latitude,
            clicked.longitude,
        )
    }
},
```

<!-- TODO: GroundImage 表示／非表示と不透明度のスクショ -->
> 📷 未撮影（実機撮影待ち）: GroundImage 表示中（MapLibre） （予定ファイル: `screenshots/issue-6-ground-image-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: GroundImage 非表示（MapLibre） （予定ファイル: `screenshots/issue-6-ground-image-off-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: GroundImage 表示中（Open Mobile Maps） （予定ファイル: `screenshots/issue-6-ground-image-openmobilemaps.png`）

# プロバイダ切り替えとカメラ引き継ぎ

地図の出し方とプロバイダ切り替えは前回までの画面と同じ形です。`mapContent` を一度だけ書き、`MapLibreMapView` / `OpenMobileMapsMapView` に渡すだけです。切り替え時は `LaunchedEffect` で `moveCameraTo()` を呼び、直前のカメラ位置を引き継ぎます。

```kotlin:demos/GroundRasterScreen.kt
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

1.3.1 の AAR には、MapLibre 側（`for-maplibre`）にも Open Mobile Maps 側（`for-openmobilemaps`）にも `RasterLayer` / `GroundImage` のコントローラーとレンダラーが含まれていました（MapLibre: `MapLibreRasterLayerController` / `MapLibreGroundImageController`、Open Mobile Maps: `OpenMobileMapsRasterLayerController` / `OpenMobileMapsGroundImageController`）。ただし Open Mobile Maps の capability 宣言（`OpenMobileMapsCapabilities`）には RasterLayer / GroundImage の明示的な Supported 宣言はありませんでした。同じ UI のままでも、実機でタイルの読み込み・帰属表示・GroundImage の貼り方が両プロバイダでどう出るかは、スクショで確認する項目として残しています（TODO）。

<!-- TODO: 同一カメラ位置で両プロバイダ並べたスクショ -->
> 📷 未撮影（実機撮影待ち）: 同一カメラ位置（MapLibre） （予定ファイル: `screenshots/issue-6-same-camera-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 同一カメラ位置（Open Mobile Maps） （予定ファイル: `screenshots/issue-6-same-camera-openmobilemaps.png`）

:::note warn
Open Mobile Maps は OpenGL ES 3.2 対応端末（実機）で撮る必要があります。Mac のエミュレータでは地図が真っ白になるため、この画面のスクショも実機で撮る前提です。
:::

# スクショ差し込みリスト


- [x] `screenshots/demo-ground-raster.png` — 標準地図（不透明度 100%）（エミュレータ撮影済み）
- [ ] `screenshots/issue-6-gsi-pale-maplibre.png` — 淡色地図＋GroundImage
- [ ] `screenshots/issue-6-gsi-photo-maplibre.png` — 写真（シームレス）
- [ ] `screenshots/issue-6-ground-image-maplibre.png` — GroundImage 表示中
- [ ] `screenshots/issue-6-ground-image-off-maplibre.png` — GroundImage 非表示
- [ ] `screenshots/issue-6-ground-image-openmobilemaps.png` — GroundImage 表示中（Open Mobile Maps）
- [ ] `screenshots/issue-6-same-camera-maplibre.png` / `screenshots/issue-6-same-camera-openmobilemaps.png` — 同一カメラ位置の比較
- [ ] 帰属表示（出典）が画面に出ているかどうかの確認スクショ

<!-- TODO: 実機で撮影し、screenshots/ へ置いてから URL を raw.githubusercontent.com 形式に差し替える -->

# ハマりどころ

- **`tileSize` の既定値は 512 です。** `RasterLayerSource.UrlTemplate` も `GroundImageState` も既定が 512 で、地理院タイルは 256px です。RasterLayer では 256 を明示しないと解像度が合いません。
- **写真タイルは `.jpg`、地図タイルは `.png` です。** 拡張子を取り違えるとタイルが取得できません。
- **`GroundImageState` に `visible` はありません。** 表示／非表示は `GroundImage(...)` の呼び出し有無で切り替えます。`RasterLayerState` には `visible` があるので、ここは非対称です。
- **`GeoRectBounds.center` と `GroundImageEvent.clicked` は nullable です。** そのまま触るとコンパイルエラーになります（実際にビルドで止まりました）。
- **画像のアスペクト比は bounds と揃える必要があります。** GroundImage は矩形に引き伸ばされます。写真などを貼る場合は bounds の縦横比を画像に合わせてください。
- **出典明記が前提です。** `attributionRules` に渡すだけでなく、画面上に見える形で「地理院タイル（国土地理院）」と出すことを推奨します。タイルごとの条件は地理院タイル一覧で確認してください。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `ground-raster`）。カタログ一覧から開けます。

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`GroundRasterScreen.kt`、本記事ドラフト
- 追加した依存：なし（既存の MapConductor BOM 1.3.1 の `core` / `compose` / 両プロバイダ実装のみ）
- 編集していないファイル：`MainActivity.kt`、`CatalogScreen.kt`、`HelloMapScreen.kt`
- 未確認（TODO）：実機でのタイル表示・帰属表示・Open Mobile Maps 側の表示、スクショ撮影

# まとめ

- `RasterLayer` は `RasterLayerSource.UrlTemplate` に URL テンプレートと `tileSize` を渡すだけで、任意の XYZ タイルを地図に重ねられます。地理院タイルでは 256px の明示、拡張子の違い、出典明記が要点です。
- `GroundImage` は `GeoRectBounds` と `Drawable` だけで画像を地理座標に貼れます。表示／非表示は呼び出しで切り替え、不透明度は State のプロパティで調整します。
- どちらの State も snapshot state + fingerprint の仕組みでプロパティ書き換えが地図に反映されるため、スライダーやボタンからそのまま制御できます。
- プロバイダを替えても `mapContent` はそのままで、カメラ位置も引き継げます。ただし Open Mobile Maps 側の実際の表示は実機スクショで確認する項目として残しています。

# 参考リンク

- [MapConductor（GitHub）](https://github.com/MapConductor)
- [MapConductor 日本語ドキュメント](https://mapconductor.com/ja/get-started/)
- [地理院タイル一覧（国土地理院）](https://maps.gsi.go.jp/development/)
- [地理院地図ヘルプ／利用について](https://maps.gsi.go.jp/help/use.html)
- [国土地理院コンテンツ利用規約](https://www.gsi.go.jp/)
- [MapLibre Native](https://github.com/maplibre/maplibre-native)
- [Open Mobile Maps](https://github.com/openmobilemaps/maps-core)
