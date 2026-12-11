<!--
タイトル: 【Android】MapConductor 1.3.1 のダークモード連動とカスタムマップスタイル切り替え（MapLibre / Open Mobile Maps）
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

地図系の画面で「OS をダークモードにしたら地図も暗くしたい」という要望はよくあります。MapConductor 1.3.1 には `MapLibreDesign` / `OpenMobileMapsDesign` というスタイル定義があり、`state.mapDesignType` に代入すれば差し替えられます。

ところが 1.3.1 のプリセットを全件調べると、**どちらもダーク系のプリセットが存在しません**（後述の一覧参照）。ライト系9件＋地形図ラスター＋モノクロ系はありますが、ダークはカスタム定義で補うことになります。

今回はサンプル画面 `MapStyleDarkModeScreen.kt` で次の4つを1画面にまとめました。

- 両プロバイダのプリセット全件（MapLibre 9件 / Open Mobile Maps 3件）を UI から切り替えられるようにする
- ダーク系は公開スタイル／公開タイル URL を渡すカスタム定義で追加する
- テーマモード「システム連動／ライト固定／ダーク固定」で OS のダーク設定に追従させ、オーバーレイ（Marker / Polyline / Polygon）の色も明暗で切り替える
- MapLibre ↔ Open Mobile Maps の切り替え（カメラ引き継ぎ付き）

<!-- スクリーンショット: 代表カットは screenshots/demo-map-style-dark-mode.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![ライト系スタイル（MapLibre / OsmBrightJa）画面全体（エミュレータ撮影）](screenshots/demo-map-style-dark-mode.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/MapStyleDarkModeScreen.kt`

:::note info
このドラフトの時点で、実機でのスクショとダーク切り替え時の見た目は未取得です。「1.3.1 のソース／AAR で確認できたこと」と「実機で確かめること」を分けて書いています。後者は本記事末尾の記録表を埋めてから結論を書き直してください。
:::

# 利用可能な Design 一覧（1.3.1 で確認したもの）

## MapLibreDesign（9プリセット＋カスタム1件）

`MapLibreDesign` はデータクラスで、プロパティは `id` / `styleJsonURL` / `attributionRules`（既定は空リスト）です。プリセットはコンパニオンオブジェクトのプロパティで、その実体はすべて `style.json` の URL です。

| プロパティ | id | styleJsonURL | 分類 |
|---|---|---|---|
| `OsmBrightJa` | `osm-bright-ja` | `https://tile.openstreetmap.jp/styles/osm-bright-ja/style.json` | ライト（既定） |
| `OsmBright` | `osm-bright` | `https://tile.openstreetmap.jp/styles/osm-bright/style.json` | ライト |
| `OsmBrightEn` | `osm-bright-en` | `https://tile.openstreetmap.jp/styles/osm-bright-en/style.json` | ライト |
| `MapTilerBasicJa` | `maptiler-basic-ja` | `https://tile.openstreetmap.jp/styles/maptiler-basic-ja/style.json` | ライト |
| `MapTilerBasicEn` | `maptiler-basic-en` | `https://tile.openstreetmap.jp/styles/maptiler-basic-en/style.json` | ライト |
| `MapTilerTonerJa` | `maptiler-toner-ja` | `https://tile.openstreetmap.jp/styles/maptiler-toner-ja/style.json` | モノクロ |
| `MapTilerTonerEn` | `maptiler-toner-en` | `https://tile.openstreetmap.jp/styles/maptiler-toner-en/style.json` | モノクロ |
| `OpenMapTiles` | `openmaptiles` | `https://tile.openstreetmap.jp/styles/openmaptiles/style.json` | ライト |
| `DemoTiles` | `demo` | `https://demotiles.maplibre.org/style.json` | ライト |
| （カスタム）`custom-carto-dark-matter` | `custom-carto-dark-matter` | `https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json` | ダーク |

## OpenMobileMapsDesign（3プリセット＋カスタム1件）

こちらはラスタータイル用で、プロパティは `id` / `tileUrlTemplate` / `tileSize`（既定 256）/ `attributionRules` です。スタイル JSON の概念はありません。

| プロパティ | id | tileUrlTemplate | 分類 |
|---|---|---|---|
| `OpenStreetMapJapan` | `osm-japan` | `https://tile.openstreetmap.jp/{z}/{x}/{y}.png` | ライト（既定） |
| `OpenStreetMap` | `osm` | `https://tile.openstreetmap.org/{z}/{x}/{y}.png` | ライト |
| `OpenTopoMap` | `opentopomap` | `https://a.tile.opentopomap.org/{z}/{x}/{y}.png` | ライト（地形図） |
| （カスタム）`custom-carto-dark-all` | `custom-carto-dark-all` | `https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png` | ダーク |

結論として、ダーク系は表のカスタム行のように自前で定義する必要があります。サンプル画面では「ダーク」フィルタを選ぶとカスタム1件だけが残るようになっています。

# カスタムスタイルの渡し方

## MapLibre：`styleJsonURL` に GL スタイル JSON の URL を渡す

内部では `MapLibreMap.setStyle(styleJsonURL)` がそのまま呼ばれます（1.3.1 の `MapLibreViewController` で確認）。つまりラスタータイル URL ではなく、glyphs / sprite / sources を含んだスタイル JSON の URL を渡す定義になります。

```kotlin
// 公開スタイル URL を渡すカスタム（ダーク）
val darkDesign = MapLibreDesign(
    id = "custom-carto-dark-matter",
    styleJsonURL = "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json",
    attributionRules = listOf(
        AttributionRule(attribution = "© OpenStreetMap contributors © CARTO"),
    ),
)

// ローカル JSON（assets 配置）を渡す形の例。本画面では未検証なので要実機確認
val localDesign = MapLibreDesign(
    id = "custom-local-dark",
    styleJsonURL = "asset://styles/dark.json",
)
```

ローカル JSON を使う場合は、既存の公開スタイル JSON を土台にレイヤー色だけを暗めに書き換えたものを assets 等に置くのが現実解です。ただし `setStyle(String)` が `asset://` を解決するかどうかは本画面では未検証です（公開 URL 方式のみ動作確認済みの範囲）。採用前に実機で読み込み可否を確認してください。

スタイル URL の選び方としては、API キー不要で CORS が開いている公開スタイルが手軽です。CARTO の `dark-matter-gl-style` は GL スタイル（下記参考リンク参照）で、スタイル内のソースも同一ドメインのタイルを参照するため、追加の署名や設定なしにそのまま読み込めます。一方で公開スタイルは提供側の都合で URL や内容が変わりうるため、本番利用では利用規約と帰属表示（`attributionRules` とスタイル内表記の両方）を確認してください。

## Open Mobile Maps：`tileUrlTemplate` にラスタータイルのテンプレートを渡す

内部の `WebMercatorTileLayerConfig` はテンプレート中の `{z}` / `{x}` / `{y}` だけを置換します。`{s}`（サブドメイン）などのプレースホルダ置換は無いため、カスタム定義ではサブドメインを固定値にしておく必要があります。

```kotlin
// {s} は使えないので a 固定にする
val darkTiles = OpenMobileMapsDesign(
    id = "custom-carto-dark-all",
    tileUrlTemplate = "https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
    tileSize = 256,
    attributionRules = listOf(
        AttributionRule(attribution = "© OpenStreetMap contributors © CARTO"),
    ),
)
```

CARTO のダーク系ラスターは通常 `{s}.basemaps.cartocdn.com` 形式で案内されることが多いため、ここがハマりどころです。`{s}` のまま渡すと置換されずに全タイルが 404 になります。

# ダークモード対応の工夫

## テーマモードはアプリ側で持ち、実効テーマを1か所で決める

ライブラリ側に「OS に連動してスタイルを変える」機能は無いので、アプリ側で次の3モードを持ちます。

- `SYSTEM`（システム連動）: `isSystemInDarkTheme()` の結果にそのまま追従する
- `LIGHT` / `DARK`（固定）: OS の設定によらず固定する

```kotlin
internal enum class MapStyleThemeMode(val label: String) {
    SYSTEM("システム連動"), LIGHT("ライト"), DARK("ダーク"),
}

internal fun resolveEffectiveDark(mode: MapStyleThemeMode, systemInDarkTheme: Boolean): Boolean =
    when (mode) {
        MapStyleThemeMode.SYSTEM -> systemInDarkTheme
        MapStyleThemeMode.LIGHT -> false
        MapStyleThemeMode.DARK -> true
    }
```

`isSystemInDarkTheme()`（`androidx.compose.foundation`）は `Configuration.uiMode` を見るため、OS のダーク設定が切り替わると再コンポジションされ、`effectiveDark` が連動して変わります。

## システム連動時は両プロバイダのスタイルを追従させる

画面には MapLibre と Open Mobile Maps の両方の `MapViewState` が常時存在し、表示は一方ずつです。連動先を切り替えたときに「相手側のスタイルだけライトのまま」という状態を避けるため、テーマ適用時は両方の既定スタイルをセットします。暗いときはカスタムのダーク定義、明るいときは既定のライト定義（`OsmBrightJa` / `OpenStreetMapJapan`）です。

```kotlin
// システム連動中は OS の変更に追従させる
LaunchedEffect(themeMode, systemInDarkTheme) {
    if (themeMode == MapStyleThemeMode.SYSTEM) {
        val dark = resolveEffectiveDark(themeMode, systemInDarkTheme)
        mapLibreState.mapDesignType = mapLibreEntryForTheme(dark).design
        openMobileMapsState.mapDesignType = openMobileMapsEntryForTheme(dark).design
    }
}
```

スタイルを手で選ぶと、選んだスタイルの明暗に合わせてモードが `LIGHT` / `DARK` 固定に移ります（カスタムのダークを選べば `DARK`、ライト系を選べば `LIGHT`）。システム連動に戻したいときは「システム連動」ボタンを押す、という単純なモデルにしています。

## オーバーレイの視認性を明暗で切り替える

背景が暗くなると、ライト前提の赤いマーカーや赤い線は沈みます。そこで実効テーマに合わせてパレットを切り替え、`MarkerState.icon`、`PolylineState.strokeColor`、`PolygonState.fillColor/strokeColor` を書き換えます。これらはいずれもライブラリ側で再描画されるプロパティなので、State を作り直す必要はありません。

| 対象 | ライト背景用 | ダーク背景用 |
|---|---|---|
| マーカー（`ColorDefaultIcon`） | 赤フィル＋白縁＋白ラベル | 琥珀フィル＋黒縁＋黒ラベル |
| ポリライン | 濃赤 `#C62828` / 6dp | 水色 `#00E5FF` / 7dp |
| ポリゴン | マゼンタ（α0.35）＋濃いピンク縁 | 水色（α0.35）＋水色縁 |
| 吹き出し枠 | 白背景＋濃色テキスト | 濃灰背景＋白テキスト |

```kotlin
LaunchedEffect(effectiveDark) {
    val next = overlayPalette(dark = effectiveDark)
    polylineState.strokeColor = next.polyline
    polygonState.fillColor = next.polygonFill
    polygonState.strokeColor = next.polygonStroke
    markers.forEach { marker ->
        marker.icon = stationIcon(next, stationOf(marker))
    }
}
```

なおパネル類（Surface）の色は `MaterialTheme.colorScheme` 任せです。`MainActivity` で既定の `MaterialTheme` を使っている場合は OS 設定に追従しますが、アプリ側でライト固定のカラースキームを渡していると、地図が暗くてもパネルは明るいままになります。地図の明暗と UI の明暗を揃いたい場合は、アプリ全体のテーマ定義側も合わせて連動させる必要があります。

## プロバイダ切り替えとカメラ引き継ぎ

既存デモと同じ定型です。切り替え先に現在カメラを `moveCameraTo` し、選択中のスタイル・マーカー・テーマは Compose 側の状態なのでそのまま引き継がれます。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

# ハマりどころ

- **1.3.1 のプリセットにダーク系はありません。** MapLibre 9件はライト／モノクロ、Open Mobile Maps 3件は全てライト系ラスターです。ダークにする場合はカスタム定義が必須で、その場合もプロバイダごとに定義の形が違います（GL スタイル JSON の URL / ラスタータイルテンプレート）
- **Open Mobile Maps のテンプレート置換は `{z}` `{x}` `{y}` のみです。** `{s}` や `{r}` を含めたまま渡すとそのままリクエストされ全タイルが失敗します。サブドメインは `a` のように固定してください
- **MapLibre のカスタムはタイル URL ではなくスタイル JSON の URL です。** glyphs や sprite を含む完全なスタイル JSON が必要で、ラスタータイルの URL を渡しても表示されません。逆に言えば、既存の公開スタイル JSON をそのまま流用でき、ダーク系も公開スタイルから選べます
- **ローカル JSON（`asset://`）での読み込みは未検証です。** 本画面で確認できているのは公開 HTTPS URL 方式のみです。ローカル JSON を使う場合は実機で読み込み可否と、相対パス（glyphs 等の参照）の解決方法を確認してください
- **スタイル切り替え中は一瞬空白が挟まります。** MapLibre 側は `setStyle` の非同期読み込みになるため、切り替え直後はタイルがそろうまで空表示になります。実機での待ち時間は記録表で確認してください
- **手でスタイルを選ぶとシステム連動が外れます。** 選んだスタイルの明暗に合わせてモードが固定側へ移る仕様にしています。OS の設定を変えても追従させたい場合は「システム連動」ボタンを押し直します
- **公開スタイル／公開タイルの利用条件は別確認が必要です。** CARTO の公開スタイル・タイルは帰属表示が前提です。本画面では `attributionRules` に「© CARTO」を追加していますが、本番利用可否は提供側の利用規約で確認してください
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `map-style-dark-mode`）。カタログ一覧から開けます。
- **Open Mobile Maps のスクショは実機で撮る必要があります。** Mac のエミュレータでは OpenGL ES 3.2 の要件で真っ白になります

# スクショ差し込みリスト

- [x] `screenshots/demo-map-style-dark-mode.png` — ライト系スタイル（MapLibre / OsmBrightJa）画面全体。赤系マーカー・線・面、下部パネルの分類フィルタとスタイル行（エミュレータ撮影済み）
- [ ] `screenshots/issue-15-map-style-dark.png` — ダーク固定／カスタム（CARTO Dark Matter）。琥珀マーカーと水色ポリラインの視認性
- [ ] `screenshots/issue-15-map-style-system.png` — システム連動モードの表示（OS: ダーク → 実効ダークのステータス行）
- [ ] `screenshots/issue-15-map-style-mono.png` — モノクロ系（MapLibre / MapTilerTonerJa）でオーバーレイだけが色を持つ見え方
- [ ] `screenshots/issue-15-map-style-openmobilemaps.png` — 同一カメラ位置（Open Mobile Maps / OpenStreetMapJapan）
- [ ] `screenshots/issue-15-map-style-openmobilemaps-dark.png` — Open Mobile Maps のカスタムダーク（dark_all）でタイルが表示されること

# 実機での記録表（未計測）

条件：実機（Open Mobile Maps はエミュレータでは描画されない）。OS のダーク設定を切り替える項目は、端末の「ダークテーマ」を切り替えて実施する。

| 操作 | プロバイダ | 期待される結果 | 実測 | 備考 |
|---|---|---|---|---|
| 起動（OS ライト / システム連動） | MapLibre | `OsmBrightJa` 表示、赤系オーバーレイ | TODO | |
| 起動（OS ライト / システム連動） | Open Mobile Maps | `OpenStreetMapJapan` 表示、赤系オーバーレイ | TODO | |
| OS をダークに切替（システム連動） | 両方 | カスタムダークへ自動切替、オーバーレイがダーク用パレットへ変化 | TODO | カメラ位置が維持されるかも確認 |
| 「ライト」固定で OS ダーク | 両方 | ライト系スタイル＋赤系オーバーレイのまま（追従しない） | TODO | |
| 「ダーク」固定で OS ライト | 両方 | カスタムダーク＋琥珀／水色オーバーレイ | TODO | |
| 分類フィルタ「モノクロ」 | MapLibre | Toner 系2件のみに絞られる | TODO | |
| 分類フィルタ「ダーク」 | 両方 | カスタムダーク1件のみに絞られる | TODO | |
| スタイルを手動選択（ダーク→ライト系） | 両方 | そのスタイルに切替わり、モード表示が「ライト」固定になる | TODO | |
| プロバイダ切替 | 両方 | カメラ位置・選択スタイル・テーマモードを維持 | TODO | |
| マーカーをタップ（ライト／ダーク） | 両方 | 吹き出し枠とテキストが実効テーマに合う | TODO | 枠色が登録時固定で古い色のままにならないかも確認 |
| スタイル切替直後の表示 | MapLibre | `setStyle` 完了後にタイルがそろう（空白時間も記録） | TODO | |
| カスタムダークのタイル取得 | Open Mobile Maps | 404 にならずダークタイルが表示される | TODO | `{s}` を含めないこと |

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# MapStyleDarkModeTest 8 tests BUILD SUCCESSFUL
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`app/src/main/java/com/example/mapconductorprc/demos/MapStyleDarkModeScreen.kt`、`app/src/test/java/com/example/mapconductorprc/demos/MapStyleDarkModeTest.kt`、本記事ドラフト
- 編集したファイル：なし
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 追加した依存：なし（既存の `core` / `compose` / `for-maplibre` / `for-openmobilemaps` のみ。テストは既存の junit を使用）

# まとめ

- 1.3.1 のプリセットは MapLibre 9件（全て `style.json` URL）と Open Mobile Maps 3件（ラスタータイル）で、**ダーク系はどちらにも無い**ため、カスタム定義で補うのが前提です
- カスタムの渡し方はプロバイダで非対称です。MapLibre は GL スタイル JSON の URL、Open Mobile Maps は `{z}/{x}/{y}` のみ置換されるラスタータイルテンプレートで、サブドメインは固定値にする必要があります
- ダークモード連動はライブラリ機能ではなくアプリ側の責務で、`isSystemInDarkTheme()` で実効テーマを決め、両方の `MapViewState.mapDesignType` を追従させます。手動でスタイルを選んだ場合は連動が外れ固定モードへ移る、という単純なモデルにすると迷いません
- 背景が暗くなるとオーバーレイも沈むため、マーカー・線・面の色を実効テーマで切り替えます。State のプロパティ書き換えだけで再描画できるので、地図もオーバーレイも「プロバイダに依存しない共通コード」で扱えます

# 参考リンク

- [MapConductor: android-for-maplibre（MapLibreDesign.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/blob/1.3.1/src/main/java/com/mapconductor/maplibre/MapLibreDesign.kt)
- [MapConductor: android-for-openmobilemaps（OpenMobileMapsDesign.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/OpenMobileMapsDesign.kt)
- [MapConductor: android-for-openmobilemaps（WebMercatorTileLayerConfig.kt, tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/blob/1.3.1/src/main/java/com/mapconductor/openmobilemaps/tile/WebMercatorTileLayerConfig.kt)
- [CARTO basemaps（dark-matter-gl-style）](https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json)
- [Jetpack Compose: isSystemInDarkTheme](https://developer.android.com/reference/kotlin/androidx/compose/foundation/package-summary.html)
