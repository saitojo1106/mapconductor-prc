<!--
タイトル: 【Android】MapConductor 1.3.1 全プロバイダ徹底比較 ― MapLibre / Google Maps / Mapbox / HERE / ArcGIS / Longdo の依存・認証・料金・移行コスト
タグ: Android, Kotlin, JetpackCompose, MapLibre, Mapbox, GoogleMaps, HERE, ArcGIS, MapConductor
-->

# はじめに

MapConductor 1.3.1 は「同じ `MapViewState` / `MarkerState` / `PolygonState` のコードで地図プロバイダを差し替えられる」ライブラリです。実際、このリポジトリの `HelloMapScreen.kt` は MapLibre と Open Mobile Maps を同じオーバーレイ定義で切り替えています。

では、MapLibre から Mapbox / Google Maps / HERE / ArcGIS / Longdo に乗り換えるとき、何が変わり、どこで詰まり、いくらかかるのか。この記事はそこだけを調べました。

- MapConductor 1.3.1 の BOM（POM）に載っている全アーティファクトと、各アダプタが引き込む SDK のバージョン
- プロバイダごとの認証キー、Manifest の書き方、初期化コードの挙動差
- 2026 年 12 月時点の公開料金（無料枠の単位が全社バラバラであること）
- MapLibre のコードを他プロバイダへ移すときの実差分（最小コード片を LCS で比較）
- その差分から工数を見積もる「移行シミュレータ」と、無料枠の課金計算

<!-- スクリーンショット未撮影。この画面は 3 プロバイダの AAR サイズと移行コードの比較ダッシュボードで、実機キャプチャは未取得。 -->
> 📷 未撮影（実機撮影待ち）: プロバイダ切り替えの比較画面 （予定ファイル: `screenshots/issue-32-other-providers.png`）

移行シミュレータ本体: `app/src/main/java/com/example/mapconductorprc/demos/OtherProvidersMigration.kt`
ユニットテスト: `app/src/test/java/com/example/mapconductorprc/demos/OtherProvidersMigrationTest.kt`

:::note info
この記事の数値は次の 3 種類に分かれています。混ぜると誤解するので、本文でも都度ラベルを付けます。

1. **実測**: Maven Central の POM / Gradle Module Metadata / sources jar / AAR サイズ、`./gradlew :app:assembleDebug` の結果
2. **一次情報**: 各社の料金ページ・公式 README（取得日を明記）
3. **モデル**: 移行シミュレータの出力（係数は記事内で明示。実測ではありません）
:::

# 先に結論

| プロバイダ | アダプタ | 認証 | 無料枠（2026-12 時点） | スタイル指定 | 移行モデル工数（1 画面） |
|---|---|---|---|---:|---:|
| MapLibre | `for-maplibre` | 不要 | SDK 無料（タイルは別途） | style JSON URL | 0 h（基準） |
| Open Mobile Maps | `for-openmobilemaps` | 不要 | SDK 無料（データは別途） | タイル URL | 0 h（基準） |
| Google Maps | `for-googlemaps` | API キー 1 個 | **Android Maps SDK は無制限無料** | `MAP_TYPE` 定数 | 4.4 h |
| Mapbox | `for-mapbox` | アクセストークン 1 個 | 25,000 MAU / 月 | style URI | 5.9 h |
| HERE | `for-here` | Key ID + Secret の 2 個 | Base Plan の月次トランザクション枠 | `MapScheme` enum | 8.4 h |
| ArcGIS | `for-arcgis` | API キー 1 個（OAuth も可） | ベースマップ 200 万タイル / 月 | `BasemapStyle` enum | 6.9 h |
| Longdo | `for-longdo` | API キー 1 個 + パッケージ登録 | 非商用の無料枠 | レイヤ名（WebView） | 9.9 h |

**コードの差分はどれも 6 行**です。にもかかわらず工数が 4.4〜9.9 時間まで開くのは、差分の外側（Gradle リポジトリ、認証、スタイルの作り直し）がプロバイダごとに違うからです。ここがこの記事の主旨です。

# 検証条件

## 実測したもの

- `com.mapconductor:mapconductor-bom:1.3.1` の POM（Maven Central）
- 各アダプタ POM / Gradle Module Metadata の依存と AAR サイズ
- `*-1.3.1-sources.jar` の中身（初期化関数、Manifest キー、`@Composable` シグネチャ）
- このリポジトリでの `./gradlew :app:assembleDebug` と `:app:testDebugUnitTest`

```text
$ ANDROID_HOME=$HOME/Library/Android/sdk ./gradlew :app:assembleDebug
BUILD SUCCESSFUL in 28s
36 actionable tasks: 36 executed
```

## 実測していないもの

- Mapbox / HERE / ArcGIS / Longdo / Google Maps の**実機描画**。このリポジトリの依存は MapLibre と Open Mobile Maps だけです
- 各社の本番キーでの API 呼び出し、課金ダッシュボードの実額
- HERE SDK の AAR サイズ（HERE の Artifactory は認証が必要で、POM にも SDK 依存が載っていません）

つまり「コードとメタデータから確定した事実」と「公開情報・モデル」を分けて読んでください。

# 1. BOM 1.3.1 に載っている全モジュール

`mapconductor-bom:1.3.1` の `<dependencyManagement>` は **17 個**のアーティファクトを固定しています。

| 種別 | アーティファクト | 1.3.1 の有無 |
|---|---|---|
| コア | `core`, `compose`, `icons` | ○ |
| データ | `geojson`, `heatmap`, `kml`, `marker-clustering` | ○ |
| プロバイダ | `for-maplibre`, `for-openmobilemaps`, `for-googlemaps`, `for-mapbox`, `for-here`, `for-arcgis`, `for-longdo`, `for-maptiler`, `for-mappls`, `for-tomtom` | ○（10 個） |

Maven Central のグループ一覧には、BOM に載っていないモジュールもあります。

| モジュール | 最新版（確認日 2026-12-10） | 補足 |
|---|---|---|
| `marker-strategy` | 1.1.0 | 1.3.1 系の BOM 対象外 |
| `marker-native-strategy` | 1.1.0 | 同上 |
| `pmtiles` | 1.5.0 | 同上 |
| `vectorstyle` | 1.5.0 | 同上 |

「BOM 1.3.1 を入れたのに pmtiles が解決できない」というときは、BOM が 1.3.1 で止まっているのが原因です。バージョンを明示してください。

# 2. 依存構成（アダプタが引き込む SDK）

各アダプタ POM の `compile` 依存をそのまま並べます。**バージョンは POM の宣言値**であり、アプリ側で上書きできます。

| アダプタ | 引き込む SDK | 宣言バージョン | 備考 |
|---|---|---|---|
| `for-maplibre` | `org.maplibre.gl:android-sdk` | 13.3.1 | `annotation-v9:3.0.2` も同梱。このアプリは 13.4.1 に上書き |
| `for-openmobilemaps` | `io.openmobilemaps:mapscore` | 4.0.0 | ネイティブ `.so` 同梱 |
| `for-googlemaps` | `com.google.android.gms:play-services-maps` | 20.0.0 | Google リポジトリ（`google()`）から解決 |
| `for-mapbox` | `com.mapbox.maps:android-ndk27` | 11.24.3 | Mapbox の Maven とダウンロードトークンが必要 |
| `for-here` | **なし（`compileOnly`）** | — | HERE SDK をアプリ側で追加する |
| `for-arcgis` | `com.esri:arcgis-maps-kotlin` | 300.1.0 | toolkit の geoview-compose / authentication も 300.1.0 |
| `for-longdo` | `com.longdo.map:sdk3` | 1.3.0 | WebView ベース。Longdo の Maven が必要 |
| `for-maptiler` | `com.maptiler:maptiler-sdk-kotlin` | 2.1.0 | MapTiler の Maven が必要 |
| `for-mappls` | `com.mappls.sdk:mappls-android-sdk` | 9.0.3 | Mapbox GL v9 系のフォーク |
| `for-tomtom` | `com.tomtom.sdk.maps:map-display-standard` | 2.4.1 | TomTom の Maven が必要 |

## HERE だけ依存が載っていない

`for-here:1.3.1` の POM には HERE SDK の依存がありません。公式 README いわく `compileOnly` で、アプリが自分で追加します。

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        maven {
            url = uri("https://repo.platform.here.com/artifactory/here-sdk-android")
            credentials {
                username = providers.gradleProperty("HERESDKArtifactoryUsername").get()
                password = providers.gradleProperty("HERESDKArtifactoryPassword").get()
            }
            content { includeGroup("com.here.here-sdk.java.bundles") }
        }
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.here.here-sdk.java.bundles:here-sdk-explore:4.28.2.0")
}
```

認証情報は `~/.gradle/gradle.properties` に置く形が案内されています。つまり HERE は「**Gradle の依存解決時点で個人アカウントが必要**」な唯一のプロバイダです。CI に組み込むなら、この 2 プロパティをシークレットとして注入する設計が要ります。

## アダプタ AAR 自体はどれも小さい

Gradle Module Metadata の `size` を読んだ値です。

| アダプタ | AAR サイズ |
|---|---:|
| `for-openmobilemaps` | 168,518 B |
| `for-longdo` | 191,934 B |
| `for-googlemaps` | 212,158 B |
| `for-tomtom` | 220,068 B |
| `for-maptiler` | 221,543 B |
| `for-here` | 238,916 B |
| `for-maplibre` | 250,360 B |
| `for-mappls` | 258,278 B |
| `for-mapbox` | 266,100 B |
| `for-arcgis` | 362,387 B |

**アダプタは 170〜360 KB**。APK サイズを決めるのは SDK 本体（ネイティブ `.so`）であって、MapConductor のラッパーではありません。Issue #25 で測ったとおり、MapLibre の `.so` は 4 ABI 合計 46.3 MiB、Open Mobile Maps は 30.8 MiB です。

:::note warn
BOM の各 POM は `androidx.compose:compose-bom:2025.02.00` を import しています。このアプリは 2026.09.00 を使っているため、アプリ側の BOM が優先されます。アダプタの POM にある Compose 1.7.8 系の宣言を額面で読むと、実際の解決結果とずれます。
:::

# 3. セットアップ手順の比較

## 共通形

どのプロバイダも「リポジトリ追加 → アダプタ依存 → Manifest のキー → 何もしない（初期化は MapView が呼ぶ）」です。初期化関数をアプリが呼ぶ必要はありません。

```kotlin
// app/build.gradle.kts（Mapbox の例）
dependencies {
    implementation(platform("com.mapconductor:mapconductor-bom:1.3.1"))
    implementation("com.mapconductor:compose")
    implementation("com.mapconductor:for-mapbox")
}
```

## Manifest のキー一覧

sources jar の `PackageManager.GET_META_DATA` 読み取り箇所から確定した値です。

| プロバイダ | `<meta-data android:name=...>` | 個数 |
|---|---|---:|
| MapLibre | なし | 0 |
| Open Mobile Maps | なし | 0 |
| Google Maps | `com.google.android.geo.API_KEY` | 1 |
| Mapbox | `MAPBOX_ACCESS_TOKEN` | 1 |
| HERE | `HERE_ACCESS_KEY_ID`, `HERE_ACCESS_KEY_SECRET` | 2 |
| ArcGIS | `ARCGIS_API_KEY`（OAuth 利用時は不要） | 1 |
| Longdo | `longdo.map.key` | 1 |

Mapbox / HERE / ArcGIS / Longdo / Google はすべて `secrets.properties` + Secrets Gradle Plugin で `android:value="${...}"` に注入する形が公式 README の推奨です。**Manifest に直書きしないでください。**

## キーが無いときの挙動が違う

これが移行時に一番ハマる差分です。sources jar を読む限り、挙動は 4 パターンに分かれます。

| プロバイダ | キー欠落時の挙動 | 症状 |
|---|---|---|
| Mapbox | `Exception` を throw | 最初のコンポジションでクラッシュ |
| HERE | `Exception` を throw | 同上 |
| ArcGIS | `defaultArcGISInitialize` が `false` を返してログ | クラッシュせず**地図が白いまま** |
| Longdo | `Log.w` のみで `false` を返す | 地図が読み込まれない（クラッシュしない） |
| Google Maps | アダプタ側では何もしない | Google SDK 側でタイル取得失敗 |

「移行したら無言で白地図」は ArcGIS / Longdo / Google で起きます。CI には「地図タイルの初回ロード完了」を検知するスモークテストを入れるのが安全です。

# 4. 機能・仕様の比較マトリクス

sources jar の `@Composable` シグネチャと enum 定義から読み取った事実です。

| 項目 | MapLibre | Google Maps | Mapbox | HERE | ArcGIS | Longdo |
|---|---|---|---|---|---|---|
| Compose 関数 | `MapLibreMapView` | `GoogleMapView` | `MapboxMapView` | `HereMapView` | `ArcGISMapView`（3D）/ `ArcGISMapView2D` | `LongdoMapView` |
| 状態生成 | `rememberMapLibreMapViewState` | `rememberGoogleMapViewState` | `rememberMapboxMapViewState` | `rememberHereMapViewState` | `rememberArcGISMapViewState` | `rememberLongdoMapViewState` |
| デザイン型 | `MapLibreDesign(styleJsonURL)` | `GoogleMapDesign(MAP_TYPE)` | `MapboxMapDesign(style URI)` | `HereMapDesign(MapScheme)` | `ArcGISDesign(BasemapStyle)` | `LongdoDesign(layerName)` |
| スタイル数 | 既定 9 種 + 任意 URL | 5 種（Normal/Satellite/Hybrid/Terrain/None） | 既定 10 種 + 任意 URI | 14 種 | 60 種 | 13 種 |
| 既定 projection | Mercator | — | Mercator | **Globe** | 3D Scene | — |
| `onMapLongClick` | ○ | ○ | ○ | ○ | ○ | **未使用**（`@Suppress`） |
| 独自初期化フック | `sdkInitialize` | `sdkInitialize` | `sdkInitialize` | `sdkInitialize` | `sdkInitialize` | なし |
| Capability 宣言 | なし（Unknown） | ClickPassthrough = Degraded | なし | なし | なし | ScreenProjectionSync = Degraded |
| 描画方式 | ネイティブ GL | ネイティブ | ネイティブ GL | ネイティブ GL | ネイティブ（3D） | WebView + JS API3 |

## Capability の「宣言なし」は未対応ではない

`MapCapability` の宣言はプロバイダの自己申告です。MapLibre / Mapbox / HERE / ArcGIS は宣言ゼロなので `Unknown` になりますが、マーカーやポリゴンが動かないという意味ではありません（Issue #25 で MapLibre が 0 件だったのと同じ理由）。実装を持っているかは `*Controller` の有無で判断してください。

## Longdo は設計思想が違う

`for-longdo` は WebView 上の Longdo Map JS API3 をラップしています。sources jar のコメントにも「WebView ブリッジ越しでカメライベントの往復が遅い」とあり、`optimisticCameraUpdate = true` で補正しています。また、`LongdoMapView` には `projection` 引数がなく、`onMapLongClick` は受け取っても未使用です。

「他プロバイダと同じ API だから同じ挙動」とは限らない、最も分かりやすい例です。

# 5. 料金比較（2026 年 12 月時点の公開情報）

単位が全社バラバラなので、先に「何を数えるか」を揃えます。

| プロバイダ | 課金単位 | 無料枠 | 超過後 | 出典 |
|---|---|---|---|---|
| MapLibre | タイル/自前 | SDK は無料 | タイル提供者次第 | OSS |
| Google Maps | 地図ロード | **Android の Maps SDK は無制限無料** | 他 API は SKU ごと | Google 料金表 |
| Mapbox | MAU（月間アクティブ） | 25,000 MAU | $4.00 / 1,000 MAU（初段） | Mapbox Pricing |
| HERE | トランザクション | Map Image 30,000 / 月、Routing 5,000 / 月 | 契約による | HERE Base Plan |
| ArcGIS | ベースマップタイル | 2,000,000 タイル / 月 | $0.15 / 1,000 タイル | ArcGIS Location Platform |
| ArcGIS | ベースマップセッション | 1,000 セッション / 月 | $4 / 1,000 セッション | 同上 |
| Longdo | API キー | 非商用の無料枠 | 商用は要相談 | Longdo |
| MapTiler | API リクエスト | 100,000 / 月 + 5,000 セッション | Flex $30/月〜 | MapTiler |
| TomTom | リクエスト | タイル 50,000 / 日、非タイル 2,500 / 日 | 従量 | TomTom |
| Mappls | 要問い合わせ | 無料トライアル | 要見積 | Mappls |

## Google の「$200 クレジット」はもう無い

2025 年 3 月に廃止され、**SKU ごとの月次無料コール**に変わりました（Essentials 10,000 / Pro 5,000 / Enterprise 1,000）。ただし **Android の Maps SDK は「Unlimited, Free」**です。ネイティブアプリで地図を出すだけなら、Google が最も安いという逆転が起きます。

:::note warn
Map ID（クラウドベースのスタイル）を使う構成では Dynamic Maps など別 SKU の課金対象になり得ます。「Maps SDK が無制限無料」は、あくまで Maps SDK の SKU に対する記載です。自社の構成がどの SKU に当たるかは Google の SKU 詳細で確認してください。
:::

## Mapbox は MAU、ArcGIS はタイル

- Mapbox: 10 万 MAU なら 75,000 MAU が課金対象 → **$300/月**
- ArcGIS: 300 万タイルなら 100 万タイルが課金対象 → **$150/月**
- Google: 10 億 MAU でも Maps SDK は **$0**（Routes / Places などは別）

「ユーザー数で課金される Mapbox」と「描画量で課金される ArcGIS」は、同じ 10 万ユーザーでも請求が変わります。DAU が高く 1 人あたりのセッションが短いアプリは Mapbox が不利、逆に少数ヘビーユーザーなら ArcGIS が不利になり得ます。

:::note warn
料金は改定されます。この表は 2026-12-10 時点の各社公開ページの値です。契約前に必ず一次情報を確認してください。特に HERE と Longdo は「無料枠内は $0、範囲外は要見積」であり、この記事では金額を出しません。
:::

# 6. MapLibre からのコード差分

## 変わらないもの

このリポジトリの `HelloMapScreen.kt` が実証しているとおり、**オーバーレイの定義はプロバイダ非依存**です。

```kotlin
val mapContent: @Composable MapViewScope.() -> Unit = {
    Circle(circleState)
    Polyline(polylineState)
    Polygon(polygonState)
    Marker(markerState)
}
```

`Circle` / `Polyline` / `Polygon` / `Marker` / `InfoBubble` と、`MarkerState` などの状態クラスは共通です。移行で書き換えるのは「状態の生成」「MapView 関数」「デザイン型」の 3 箇所だけです。

## 基準コード（MapLibre）

```kotlin
val state = rememberMapLibreMapViewState(
    mapDesign = MapLibreDesign.OsmBrightJa,
    cameraPosition = INITIAL_CAMERA,
)
MapLibreMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
```

## Mapbox

```kotlin
val state = rememberMapboxMapViewState(
    mapDesign = MapboxMapDesign.Streets,
    cameraPosition = INITIAL_CAMERA,
)
MapboxMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
```

追加で必要: Mapbox の Maven リポジトリ（ダウンロードトークン付き）、`MAPBOX_ACCESS_TOKEN`、`android-ndk27` の依存。スタイルは `mapbox://styles/mapbox/streets-v12` のような URI 文字列で、**MapLibre の style JSON URL はそのまま使えません**（Mapbox のスタイルは Mapbox アカウントに紐づく）。

## Google Maps

```kotlin
val state = rememberGoogleMapViewState(
    mapDesign = GoogleMapDesign.Normal,
    cameraPosition = INITIAL_CAMERA,
)
GoogleMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
```

追加で必要: `com.google.android.geo.API_KEY`。`GoogleMapDesign` は `MAP_TYPE_NORMAL` などの整数 5 種だけで、任意のスタイル JSON は指定できません。デザイン要件が強いアプリはここで詰まります。

## HERE

```kotlin
val state = rememberHereMapViewState(
    mapDesign = HereMapDesign.NormalDay,
    cameraPosition = INITIAL_CAMERA,
)
HereMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
```

追加で必要: HERE SDK 本体（`here-sdk-explore:4.28.2.0`）、Artifactory の認証情報 2 つ、`HERE_ACCESS_KEY_ID` / `HERE_ACCESS_KEY_SECRET`。**`HereMapView` の `projection` 既定値は `Globe`** で、他プロバイダの Mercator と異なります。2D 前提の画面なら明示的に `projection = MapProjection.Mercator` を渡してください。

## ArcGIS

```kotlin
val state = rememberArcGISMapViewState(
    mapDesign = ArcGISDesign.Streets,
    cameraPosition = INITIAL_CAMERA,
)
ArcGISMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
```

追加で必要: `ARCGIS_API_KEY`（または OAuth の Client ID / Secret）。`ArcGISMapView` は **3D の `SceneView`**、2D なら `ArcGISMapView2D` です。どちらを選ぶかで挙動が変わるので、移行時に必ず決めてください。OAuth を使う場合は `arcGISOAuthApplicationInitialize` / `arcGISOAuthUserInitialize` / `arcGISOAuthHybridInitialize` が用意されています。

## Longdo

```kotlin
val state = rememberLongdoMapViewState(
    mapDesign = LongdoDesign.Normal,
    cameraPosition = INITIAL_CAMERA,
)
LongdoMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
```

追加で必要: Longdo の Maven リポジトリ、`longdo.map.key`、**コンソールでのパッケージ名登録**。`LongdoDesign` は `longdo.Layers` のレイヤ名（`NORMAL` / `DARK` / `GRAY` など）で指定します。WebView ベースなので、ネイティブのジェスチャーやタイルキャッシュの挙動は他と揃いません。

## 差分の集計

上記 5 プロバイダの最小コード片を MapLibre と LCS 比較すると、**どれも 6 行**（追加 3・削除 3）です。

| 対象 | 追加行 | 削除行 | 変更行 | 変わらない行 |
|---|---:|---:|---:|---:|
| Mapbox | 3 | 3 | 6 | `cameraPosition` / `content` / 括弧類 |
| Google Maps | 3 | 3 | 6 | 同上 |
| HERE | 3 | 3 | 6 | 同上 |
| ArcGIS | 3 | 3 | 6 | 同上 |
| Longdo | 3 | 3 | 6 | 同上 |

この「6 行」が、移行シミュレータの入力になります。

# 7. 移行シミュレータ

## モデル

`OtherProvidersMigration.kt` は、実測値（アダプタ名・AAR サイズ・Manifest キー・ベンダーリポジトリの有無）と、上記のコード差分から工数を出します。

```kotlin
internal fun migrationReport(to: OtherMapProvider, screens: Int = 1): MigrationReport
```

工数モデルは次の 1 式だけです。

```text
hours = 1.0（Gradle 設定）
      + 0.5 × 追加依存数
      + 1.0（認証キーがある場合）
      + 4.0（SDK を手動導入する場合＝HERE）
      + screens × (変更行数 × 0.15 + スタイル作り直し時間)
```

係数は仮定です。`HOURS_PER_CHANGED_LINE = 0.15` などは定数として公開しているので、自分のチームに合わせて書き換えてください。**このモデルは「実測工数」ではありません。**

## 出力（1 画面 / 5 画面）

| プロバイダ | 追加依存 | 認証キー | 手動 SDK | スタイル再作 | 1 画面 | 5 画面 |
|---|---:|---:|---:|---:|---:|---:|
| Mapbox | 2 | 1 | — | 2.0 h | 5.9 h（0.74 日） | 17.5 h（2.19 日） |
| Google Maps | 2 | 1 | — | 0.5 h | 4.4 h（0.55 日） | 10.0 h（1.25 日） |
| HERE | 1 | 2 | ○ | 1.0 h | 8.4 h（1.05 日） | 16.0 h（2.00 日） |
| ArcGIS | 2 | 1 | — | 3.0 h | 6.9 h（0.86 日） | 22.5 h（2.81 日） |
| Longdo | 2 | 1 | — | 6.0 h | 9.9 h（1.24 日） | 37.5 h（4.69 日） |

読み方の例:

- **Mapbox が Google より 1.5 時間高い**のは、スタイル URI の作り直し（2.0 h）が Google の `MAP_TYPE`（0.5 h）より重いため
- **HERE が 1 画面では重い**のは、SDK の手動導入 4.0 h が固定で乗るため。画面数が増えると差分の比率が下がる
- **Longdo が 5 画面で最も重い**のは、WebView 固有の調整を各画面で見込むため（スタイル 6.0 h/画面）

## 無料枠の計算

同じファイルに、公開料金に基づく月額計算も入れています。

```kotlin
monthlyCost(OtherMapProvider.MAPBOX, 100_000)   // $300.00
monthlyCost(OtherMapProvider.ARCGIS, 3_000_000) // $150.00
monthlyCost(OtherMapProvider.GOOGLE_MAPS, 10_000_000) // $0.00
```

Mapbox は 25,000 MAU、ArcGIS は 2,000,000 タイルが境界です。境界値と線形性はユニットテストで固定しています。

```kotlin
@Test
fun mapboxFreeTierBoundaryIs25000Mau() {
    assertEquals(0.0, monthlyCost(OtherMapProvider.MAPBOX, 25_000).usd!!, 1e-9)
    assertEquals(20.0, monthlyCost(OtherMapProvider.MAPBOX, 30_000).usd!!, 1e-9)
    assertEquals(300.0, monthlyCost(OtherMapProvider.MAPBOX, 100_000).usd!!, 1e-9)
}
```

HERE / Longdo / MapLibre は「要件次第」なので `null`（表示は「要見積」）を返します。**0 円と偽らない**ための設計です。

# 8. ユースケース別の選定ガイド

| ユースケース | 第一候補 | 理由 |
|---|---|---|
| 日本向けの軽量な地図表示 | MapLibre + 日本語スタイル | 無料、スタイル JSON を自由に差し替え、`OsmBrightJa` がそのまま使える |
| とにかくコストを抑えたいモバイルアプリ | Google Maps | Android Maps SDK が無制限無料。日本語データも強い |
| デザインを自社ブランドに合わせたい | MapLibre / Mapbox | style JSON / style URI を自由に設計できる |
| 世界規模のルーティング・交通データ | HERE | Map Image / Routing の無料枠と HERE の交通データ |
| 企業 GIS・既存 ArcGIS 資産の活用 | ArcGIS | Portal / OAuth / 3D Scene / 業界データとの接続 |
| タイ国内向けサービス | Longdo | タイの地図データ・POI が強い。パッケージ登録が必須 |
| インド国内向けサービス | Mappls | インドの住所・POI に最適化 |
| オフライン前提 | MapLibre / Open Mobile Maps | PMTiles・自前タイル・ネイティブ `.so` の制御が効く |

## 逆に「選ばない」条件

- **Google を選ばない**: スタイルを完全に自社ブランド化したい、Google の地図データでは表現できない独自レイヤが主役
- **Mapbox を選ばない**: 月間 25,000 MAU を超える B2C。MAU 課金が効いてくる
- **HERE を選ばない**: CI に個人アカウントの Artifactory 認証を置けない組織
- **ArcGIS を選ばない**: 2D の軽量表示だけが目的。3D Scene と Portal はオーバースペック
- **Longdo を選ばない**: タイ以外が主戦場、または 60fps のネイティブ挙動が必須

# 9. 移行チェックリスト

- [ ] `settings.gradle.kts` にベンダーリポジトリを追加したか（Mapbox / HERE / ArcGIS / Longdo / MapTiler / TomTom）
- [ ] HERE の Artifactory 認証を `gradle.properties` か CI シークレットに置いたか
- [ ] Manifest のキー名を間違えていないか（`com.google.android.geo.API_KEY` は特に間違えやすい）
- [ ] キー欠落時の挙動を把握したか（例外 / 白地図 / 無言）
- [ ] `MapboxMapDesign` → style URI、`GoogleMapDesign` → `MAP_TYPE`、`ArcGISDesign` → `BasemapStyle`、`HereMapDesign` → `MapScheme`、`LongdoDesign` → レイヤ名、の読み替え表を作ったか
- [ ] HERE の `projection = Globe` を 2D 画面で Mercator に上書きしたか
- [ ] ArcGIS で `ArcGISMapView`（3D）と `ArcGISMapView2D` のどちらを使うか決めたか
- [ ] Longdo のパッケージ名をコンソールに登録したか
- [ ] `onMapLongClick` など、プロバイダによって未対応のコールバックを UI から外したか
- [ ] 実機で「タイル初回ロード完了」を検知するスモークテストを追加したか
- [ ] 料金の無料枠を、自社の MAU / タイル数 / トランザクション数で試算したか

# 10. 未検証・制約

- Mapbox / HERE / ArcGIS / Longdo / Google Maps の**実機スクリーンショットは未取得**です。この記事には画像プレースホルダだけがあります
- HERE SDK の AAR サイズと APK 増分は、Artifactory 認証が必要なため測れていません
- Mapbox / HERE / ArcGIS / Longdo の実 API キーでの課金実績はありません
- 料金は 2026-12-10 時点の公開ページに基づきます。特に HERE と Longdo は契約形態で変わるため、金額を断定していません
- 移行工数はモデル出力です。係数（0.15 h/行、スタイル再作 0.5〜6.0 h）は仮定で、実測ではありません
- `CatalogScreen.kt` / `MainActivity.kt` / `HelloMapScreen.kt` は他タスクとのコンフリクト回避のため編集していません。そのため比較画面は追加しておらず、シミュレータはロジックとユニットテストのみです

# まとめ

- MapConductor 1.3.1 の BOM は **10 プロバイダ + 7 共通モジュール**を固定している
- アダプタ AAR は 170〜360 KB。APK サイズは SDK 本体で決まる
- コード差分はどのプロバイダも **6 行**。移行コストの本体は Gradle・認証・スタイル
- **HERE だけ SDK が `compileOnly`** で、依存解決に個人アカウントが要る
- **Google の Android Maps SDK は無制限無料**、Mapbox は 25,000 MAU、ArcGIS は 200 万タイルが無料枠
- キー欠落時の挙動が「例外 / 白地図 / 無言」に分かれるので、移行時はスモークテストを先に用意する

「同じ API だから 1 行変えるだけ」はコードについては正しく、運用については正しくありません。移行シミュレータの数字が、その差を可視化する助けになれば幸いです。

# 参考リンク

- MapConductor BOM 1.3.1: https://repo1.maven.org/maven2/com/mapconductor/mapconductor-bom/1.3.1/mapconductor-bom-1.3.1.pom
- MapConductor セットアップ: https://mapconductor.com/setup/android/
- Mapbox Pricing: https://www.mapbox.com/pricing
- Google Maps Platform Pricing: https://mapsplatform.google.com/pricing/
- HERE Base Plan: https://www.here.com/get-started/pricing
- ArcGIS Location Platform Pricing: https://location.arcgis.com/pricing/
- MapTiler Cloud Pricing: https://www.maptiler.com/cloud/pricing/
- TomTom Pricing: https://docs.tomtom.com/pricing
- Longdo Map: https://map.longdo.com/
