<!--
タイトル: 【Android】MapConductor 1.3.1 の HeatmapOverlay を試す ― 東京駅〜新宿・渋谷の疑似データで描く
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

前回までの記事では、MapConductor でマーカーを描き、MapLibre と Open Mobile Maps を実行時に切り替えるところまで試しました。今回は「点の集まりを、密度として見たい」という場面です。店舗の来客密度、配送需要、センサーの反応のようなデータは、ピン1つずつよりもヒートマップのほうが読みやすくなります。

MapConductor 1.3.1 では、ヒートマップは別モジュール `com.mapconductor:heatmap`（出典リポジトリは [MapConductor/android-heatmap](https://github.com/MapConductor/android-heatmap)）として提供されています。本記事では、BOM 1.3.1 の確認から、東京駅〜銀座〜新宿・渋谷周辺の疑似データでヒートマップを描くサンプル画面 `HeatmapScreen.kt` の作成、半径・不透明度・グラデーションの切り替え、そしてプロバイダ間での挙動差の確認ポイントまでを整理します。

<!-- スクリーンショット: 代表カットは screenshots/demo-heatmap.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->

# 結論：いまの実装で言えること

| 項目 | 内容 |
|---|---|
| 追加する依存 | `com.mapconductor:heatmap`（バージョンは BOM 1.3.1 の制約で解決） |
| 地図に載せるもの | `HeatmapOverlay(state = heatmapState) { HeatmapPoints(pointStates) }` の2行だけ |
| 点データ | 東京駅・銀座・新宿・原宿・渋谷の5クラスタ、計330点の疑似データ（固定シード） |
| UI から切り替えられるもの | 半径（12 / 20 / 35 / 50px）、不透明度（0.4 / 0.7 / 1.0）、グラデーション（既定 / 青→赤 / 暖色）＋凡例バー |
| プロバイダ切り替え | MapLibre ↔ Open Mobile Maps、カメラ位置を引き継ぎ（前回までの画面と同じ方式） |
| 実機での最終確認 | 代表スクショは撮影済み（ヘッドレスエミュレータ）。下記「プロバイダ間で見比べるポイント」と OMM の実機確認は TODO |

描画の仕組みは、MapLibre のネイティブなヒートマップレイヤーでも Open Mobile Maps の同等機能でもありません。**PNG タイルをローカルで生成し、`RasterLayer` として両プロバイダに渡す**方式です。この点がプロバイダ差を考えるうえで重要になります（後述）。

# 依存関係：`heatmap` は BOM 1.3.1 に含まれます

まず「使いたいモジュールが 1.3.1 の BOM に入っているか」を確認しました。`com.mapconductor:mapconductor-bom:1.3.1` の POM の `dependencyManagement` に `com.mapconductor:heatmap:1.3.1` が含まれていました。Maven Central の `com.mapconductor:heatmap:1.3.1` の POM には出典リポジトリ `https://github.com/MapConductor/android-heatmap` が明記されていて、同リポジトリにもタグ `1.3.1` があります。

```toml:gradle/libs.versions.toml
[libraries]
mapconductor-bom = { group = "com.mapconductor", name = "mapconductor-bom", version.ref = "mapconductorBom" }
# …既存の core / compose / icons / for-maplibre / for-openmobilemaps はそのまま
mapconductor-heatmap = { group = "com.mapconductor", name = "heatmap" }
```

```kotlin:app/build.gradle.kts
dependencies {
    implementation(platform(libs.mapconductor.bom))
    // …
    implementation(libs.mapconductor.openmobilemaps)
    implementation(libs.mapconductor.heatmap)
}
```

解決後の確認コマンドでも、ヒートマップは BOM の制約（constraint）で 1.3.1 にそろっています。

```bash
./gradlew :app:dependencyInsight --dependency com.mapconductor:heatmap --configuration debugRuntimeClasspath
# com.mapconductor:heatmap:1.3.1 (by constraint)
```

# 仕組み：点 → PNG タイル → RasterLayer

1.3.1 のソース（Maven Central の sources jar と android-heatmap のタグ `1.3.1` で確認）での流れは次のとおりです。

1. `HeatmapOverlay` の内側で `HeatmapPoint` / `HeatmapPoints` が呼ばれると、`HeatmapPointState` が専用のコレクタ（`LocalHeatmapPointCollector`）に集められます。
2. 重みが正の点だけを取り出し（NaN や 0 以下は除外）、`Dispatchers.Default` 上で `HeatmapTileRenderer` がタイルごとに描画します。ぼかしはガウシアンカーネルの縦横2回の1次元畳み込みで、ゼロでないセルだけを走査します。
3. 描画結果は PNG タイル（既定サイズ 512px）になり、`TileServerRegistry` のローカルタイルサーバー（`http://127.0.0.1:<port>/tiles/<groupId>/<tileSize>/{z}/{x}/{y}.png`）で配信されます。
4. `HeatmapOverlay` はそれを `RasterLayerState`（`RasterLayerSource.UrlTemplate`、XYZ 方式、最大ズーム 22）に包んで `RasterLayer` として地図に載せます。

つまり「ヒートマップ描画そのもの」はプロバイダ非依存の共通コード（Kotlin）で、プロバイダ側に必要なのは **URL テンプレート式のラスターレイヤーを表示できること** だけです。1.3.1 の各プロバイダ AAR を確認したところ、MapLibre 側にも Open Mobile Maps 側にも `RasterLayerController` / `RasterLayerOverlayRenderer` 系のクラスがありました。ただし、ループバック HTTP のタイル取得や 512px タイルのズーム扱いはプロバイダの実装次第なので、実機スクショでの確認が残ります。

# API 解説

## `HeatmapOverlay`：2つの書き方

直接パラメータで渡す書き方と、`HeatmapOverlayState` を経由する書き方があります。画面上でパラメータを切り替えるなら State 版が素直です。

```kotlin
// 直接パラメータ（既定値: radiusPx=20, opacity=0.7, gradient=DEFAULT, maxIntensity=null）
HeatmapOverlay(radiusPx = 20, opacity = 0.7) {
    HeatmapPoint(position = GeoPoint(35.6812, 139.7671), weight = 2.5)
}

// State 版：プロパティを変えるだけで再描画される
val heatmapState = remember {
    HeatmapOverlayState(radiusPx = 20, opacity = 0.7, gradient = HeatmapGradient.DEFAULT)
}
heatmapState.radiusPx = 35      // タイルの再描画が走る
heatmapState.opacity = 0.4      // レイヤーの不透明度だけ変わる

HeatmapOverlay(state = heatmapState) {
    HeatmapPoints(pointStates)
}
```

| パラメータ | 型 | 既定値 | 備考 |
|---|---|---|---|
| `radiusPx` | `Int` | 20 | 1点あたりのぼかし半径（px）。変更すると再描画 |
| `opacity` | `Double` | 0.7 | 0.0〜1.0。変更は `RasterLayerState.opacity` への反映のみで、タイルは作り直しません |
| `gradient` | `HeatmapGradient` | `HeatmapGradient.DEFAULT` | 変更すると再描画 |
| `maxIntensity` | `Double?` | null | 色の上限の正規化。null のときはデータとズームから自動計算 |
| `weightProvider` | `(HeatmapPointState) -> Double` | `{ it.weight }` | 点の重みを取り出す関数を差し替えられます（State 版のみ） |

なお直接パラメータ版には `tileSize`（既定 512）、`trackPointUpdates`、`disableTileServerCache` という追加パラメータもあります。`trackPointUpdates` は既定で `false` で、点そのものを後から書き換えて追随させたい場合は注意が必要です（「ハマりどころ」参照）。

## 点を渡す：`HeatmapPoint` / `HeatmapPoints` / `HeatmapPointState`

```kotlin
// 1点ずつ
HeatmapPoint(position = GeoPoint(35.6812, 139.7671), weight = 2.5)

// バルク：一覧をまとめて1回の更新で渡す（件数が多いときに）
val pointStates: List<HeatmapPointState> = remember { /* … */ }
HeatmapPoints(pointStates)

// State を作って持つ形
val state = HeatmapPointState(
    position = GeoPoint(35.6812, 139.7671),
    weight = 3.0,
    id = "heat-0",       // 省略時は位置などのハッシュから作られる
    extra = 0,           // 任意の Serializable
)
```

`HeatmapPoint` は必ず `HeatmapOverlay` の内側で呼ぶ必要があります。外にあると、コレクタを供給する `LocalHeatmapPointCollector` が見つからずに実行時エラーになります（前回の `Markers` と似た構造です）。`HeatmapPoints(states)` は `LaunchedEffect(states)` でコレクタへ一覧を差し替える形なので、数百点規模でもこちらが素直です。

## グラデーション：`HeatmapGradient` と `HeatmapGradientStop`

```kotlin
val gradient = HeatmapGradient(
    listOf(
        HeatmapGradientStop(position = 0.0, color = Color.argb(0, 0, 0, 255)), // 透明な青から立ち上げ
        HeatmapGradientStop(position = 0.25, color = Color.rgb(0, 0, 255)),
        HeatmapGradientStop(position = 0.5, color = Color.rgb(0, 255, 255)),
        HeatmapGradientStop(position = 1.0, color = Color.rgb(255, 0, 0)),
    ),
)
```

- 色は **Android の `android.graphics.Color` の Int 値**（`Color.rgb(...)` / `Color.argb(...)`）で渡します。Compose の `Color` ではありません。
- 停止点は位置の昇順にソートされ、空でなかったり位置が 0.0〜1.0 の範囲外だったりすると例外になります。
- 既定の `HeatmapGradient.DEFAULT` は「位置 0.2 で緑 `#66E100` → 位置 1.0 で赤」の2点だけです。最初の停止点が 0 でない場合、その手前は「透明 → 最初の色」へ立ち上がる区間として補われます。
- 補間は RGB ではなく **HSV 空間**で行われ、強度→色の変換表（1,000段）にあらかじめ展開されます。青→赤のような組み合わせでも中間が灰色に濁りにくい理由はここにあります。

## `maxIntensity` とズーム

ヒートマップは「何をもって最濃とするか」で見え方が決まります。`maxIntensity = null`（自動）の場合、ライブラリはズームごとに上限を計算します（1.3.1 の内部実装ではズーム 5〜10 を実測し、外側は端の値で埋める方式）。そのため「引きすぎると真っ赤、寄りすぎると全部薄い」という単純な崩れ方は避けられますが、**ズームが変わると色の意味も変わります**。

ズームをまたいで同じ基準で比べたい場合は `maxIntensity` を明示します。このサンプルでは自動計算のままにしています。

# サンプル画面：`HeatmapScreen.kt`

## 疑似データ：東京駅〜新宿・渋谷の5クラスタ

実データではなく、描画とパラメータ切り替えの確認用の疑似データです。クラスタごとに「中心・点数・最大重み・広がり」を持ち、固定シード `Random(42)` で三角分布に散らします。3つの一様乱数の平均を取ることで、中心ほど密度が高くなります。

```kotlin
private val HOTSPOTS = listOf(
    HeatmapHotspot(GeoPoint(35.6812, 139.7671), count = 80, maxWeight = 2.5, /* 東京駅 */),
    HeatmapHotspot(GeoPoint(35.6717, 139.7649), count = 50, maxWeight = 1.8, /* 銀座 */),
    HeatmapHotspot(GeoPoint(35.6938, 139.7035), count = 90, maxWeight = 3.0, /* 新宿 */),
    HeatmapHotspot(GeoPoint(35.6730, 139.7070), count = 40, maxWeight = 1.5, /* 原宿 */),
    HeatmapHotspot(GeoPoint(35.6580, 139.7016), count = 70, maxWeight = 2.8, /* 渋谷 */),
)

private fun generateHeatmapPointStates(): List<HeatmapPointState> {
    val random = Random(42)
    var index = 0
    return HOTSPOTS.flatMap { hotspot ->
        List(hotspot.count) {
            fun triangular(): Double =
                (random.nextDouble() + random.nextDouble() + random.nextDouble()) / 3.0 * 2.0 - 1.0
            val pointIndex = index++
            HeatmapPointState(
                position = GeoPoint(
                    hotspot.center.latitude + triangular() * hotspot.spreadLatitude,
                    hotspot.center.longitude + triangular() * hotspot.spreadLongitude,
                ),
                weight = hotspot.maxWeight * (0.4 + 0.6 * random.nextDouble()),
                id = "heat-$pointIndex",
                extra = pointIndex,
            )
        }
    }
}
```

初期カメラは東京駅から渋谷までが画面に入るよう、中心 `(35.6760, 139.7340)`・ズーム 11.5 です。330点ぶんの `HeatmapPointState` は `remember` で一度だけ作ります。

## 地図に載せるもの

プロバイダによらず `mapContent` に一度だけ書きます。

```kotlin
val heatmapState = remember {
    HeatmapOverlayState(radiusPx = 20, opacity = 0.7, gradient = HeatmapGradientMode.Default.gradient)
}
val pointStates = remember { generateHeatmapPointStates() }

val mapContent: @Composable MapViewScope.() -> Unit = {
    HeatmapOverlay(state = heatmapState) {
        HeatmapPoints(pointStates)
    }
}
```

## UI：半径・不透明度・グラデーションの切り替え

上部パネルには現在の状態（点数・半径・不透明度・グラデーション名・プロバイダ名）とプロバイダ切り替えボタン、下部パネルには3つのパラメータのボタン群と凡例バーを置きます。凡例バーは選択中のグラデーションの停止点の色をそのまま `Brush.horizontalGradient` で並べたものです。

```kotlin
// 半径
RADIUS_OPTIONS.forEach { radius ->
    Button(
        onClick = { heatmapState.radiusPx = radius },   // State のプロパティを変えるだけ
        colors = selectionButtonColors(heatmapState.radiusPx == radius),
    ) { Text("${radius}px") }
}

// グラデーション
HeatmapGradientMode.entries.forEach { mode ->
    Button(
        onClick = {
            gradientMode = mode
            heatmapState.gradient = mode.gradient
        },
        colors = selectionButtonColors(gradientMode == mode),
    ) { Text(mode.label) }
}
```

グラデーションは3種類を用意しました。

| 名前 | 停止点 | 狙い |
|---|---|---|
| 既定 | 0.2 緑 → 1.0 赤（`HeatmapGradient.DEFAULT`） | ライブラリ既定の見え方 |
| 青→赤 | 0.0 透明な青 → 0.25 青 → 0.5 シアン → 0.68 緑 → 0.84 黄 → 1.0 赤 | 強弱の段階が読みやすい定番構成。HSV 補間の効きも分かる |
| 暖色 | 0.0 透明な橙 → 0.4 橙 → 0.75 朱 → 1.0 暗赤 | 単色系で「薄い→濃い」だけを見たいとき |

<!-- スクリーンショット: 代表カットは screenshots/demo-heatmap.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![ヒートマップ画面（既定パラメータ・エミュレータ撮影）](screenshots/demo-heatmap.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

## プロバイダ切り替えとカメラ引き継ぎ

前回までの画面と同じ方式です。`LaunchedEffect(useOpenMobileMaps)` で、切り替え先の State へ `moveCameraTo()` で直前のカメラ位置を引き継ぎます。ヒートマップ側は `mapContent` がそのまま再利用されますが、内部ではプロバイダごとに新しい `HeatmapOverlay`（コレクタ・レンダラー・タイルサーバー登録）が作られます。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

# プロバイダ間で見比べるポイント

<!-- TODO: 実機で撮ったスクショでこの表を埋める -->

| 観点 | 見方 |
|---|---|
| ループバックタイル取得 | ヒートマップの実体は `http://127.0.0.1:<port>` の PNG タイルです。両プロバイダのラスター実装がローカル HTTP をそのまま取得できるか（クリアテキスト制限に当たらないか）を、まずここで確認します |
| 初回表示までの間 | 1.3.1 の実装は、タイルサーバー登録完了かつ初回レンダリングが終わるまで `RasterLayer` 自体を出さない作りです（空タイルのキャッシュ汚染回避）。真っ白な地図が一瞬見えるか、どのくらいで色が付くかを比べます |
| 512px タイルとズーム | タイル既定サイズは 512px、最大ズームは 22 です。ズームインしたときにタイルを引き伸ばして滲むか、再描画の追いつき方が遅れないかを見ます |
| 半径の効き方 | `radiusPx` は画面上のピクセル基準のはずですが、両プロバイダで同じ見え方になるか（特に高密度ディスプレイでの扱い）を比べます |
| 不透明度の反映 | 不透明度変更はタイルを作り直さずレイヤー側で効く仕組みです。切り替え直後の追随の速さを比べます |
| カメラ引き継ぎ後の色 | 切り替え直後に色の濃淡が変わって見えないか。ズーム基準の正規化（自動計算時）がプロバイダをまたいでも同じはずです |
| パン・ズーム中の追随 | カメラコントローラ経由でズームがレンダラーに通知されます。連続ズーム時にタイルがカクつかないかを見ます |

:::note info
Open Mobile Maps のスクショは、前記事のとおり OpenGL ES 3.2 対応端末（実機）で撮る必要があります。Mac のエミュレータでは地図が真っ白になるため、ヒートマップの見え方の確認も実機で行ってください。
:::

# スクショ差し込みリスト


- [x] `screenshots/demo-heatmap.png` — 既定パラメータ（半径20px / 不透明度0.7 / 既定グラデーション、MapLibre）（エミュレータ撮影済み）
- [ ] `screenshots/issue-4-heatmap-default-openmobilemaps.png` — 同じ条件・同じカメラ位置（Open Mobile Maps）
- [ ] `screenshots/issue-4-heatmap-radius50-traffic-maplibre.png` — 半径50px・青→赤（半径が効く様子）
- [ ] `screenshots/issue-4-heatmap-opacity04-warm-maplibre.png` — 不透明度0.4・暖色（薄い側の見え方と凡例）
- [ ] `screenshots/issue-4-heatmap-zoomed-maplibre.png` — ズームインした状態（512pxタイルの滲み・再描画の追いつき）

> 📷 未撮影（実機撮影待ち）: 既定パラメータ（MapLibre） （予定ファイル: `screenshots/issue-4-heatmap-default-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 同一条件（Open Mobile Maps） （予定ファイル: `screenshots/issue-4-heatmap-default-openmobilemaps.png`）

# ハマりどころ・注意

- **`HeatmapPoint` は必ず `HeatmapOverlay` の内側で呼びます。** 外で呼ぶと `LocalHeatmapPointCollector` が見つからず実行時エラーになります。点データは `remember` した `List<HeatmapPointState>` を `HeatmapPoints(...)` で渡すのが基本形です。
- **重みが 0 以下や NaN の点は描画されません。** 1.3.1 の実装で除外されるため、「点が消えた」場合は重みの生成式（0除算や範囲外）から疑うのが近道です。
- **点のその場更新は既定では追随しません。** 直接パラメータ版の `trackPointUpdates` は既定 `false` で、このとき点コレクタの更新ハンドラは登録されません。`HeatmapPointState.weight` を後から変えて追随させたい場合は、(1) 新しい `pointStates` リストを作って渡し直す、(2) `trackPointUpdates = true` にする、のどちらかが必要です。このサンプルでは点は固定データなので触れていません。
- **グラデーションの色は Android `Color` の Int です。** Compose の `Color` を渡すと型が合いません。停止点は自動でソートされますが、位置は 0.0〜1.0 の範囲必須で、空のリストは例外になります。
- **不透明度だけ変えるのは軽く、半径とグラデーションは重いです。** 不透明度は `RasterLayerState.opacity` の更新だけで済みますが、半径・グラデーション・`maxIntensity` が変わると `Dispatchers.Default` でタイルの再描画が走ります。スライダーで連続的に変えると連発するので、ボタンで離散的に切り替える形にしています。
- **自動正規化ではズームで色の意味が変わります。** ズームをまたいで濃淡を厳密に比べたい場合は `maxIntensity` を固定してください。
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `heatmap`）。カタログ一覧から開けます。

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加した依存：`com.mapconductor:heatmap`（BOM 1.3.1 の制約で解決、バージョン直書きなし）
- 追加したファイル：`HeatmapScreen.kt`、本記事ドラフト
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 未確認：OMM の実機スクショと上記プロバイダ比較表（TODO）。代表カットは `screenshots/demo-heatmap.png` で撮影済み

# まとめ

- 1.3.1 では、ヒートマップは `com.mapconductor:heatmap` として BOM に含まれ、使い方は `HeatmapOverlay` の内側に `HeatmapPoints` を置くだけです。半径・不透明度・グラデーションは `HeatmapOverlayState` のプロパティ変更で切り替えられます。
- 実体は「ローカルタイルサーバー → PNG タイル → RasterLayer」というプロバイダ非依存の仕組みでした。だからこそ、画面コードはプロバイダをまたいでも共通化でき、差が出るとしたらラスタータイルの取得とズーム扱いという下流側だけです。ここは実機スクショで詰める価値があります。
- グラデーションは HSV 補間＋変換表で、青→赤のような強い色の組み合わせでも意図した色相の変化が保たれます。自前の凡例バーも停止点からそのまま作れます。

# 参考リンク

- [MapConductor/android-heatmap](https://github.com/MapConductor/android-heatmap)
- [MapConductor: HeatmapOverlay ドキュメント](https://docs-android.mapconductor.com/)
- [com.mapconductor:heatmap:1.3.1（Maven Central）](https://central.sonatype.com/artifact/com.mapconductor/heatmap/1.3.1)
- [com.mapconductor:mapconductor-bom:1.3.1（Maven Central）](https://central.sonatype.com/artifact/com.mapconductor/mapconductor-bom/1.3.1)
