<!--
タイトル: 【Android】MapConductor 1.3.1 に Google Maps を足して 3 プロバイダ切替を安全に設計する ― キー未設定でも壊れないフォールバック
タグ: Android, Kotlin, JetpackCompose, GoogleMaps, MapLibre, MapConductor
-->

# はじめに

MapConductor 1.3.1 の BOM には `for-maplibre` と `for-openmobilemaps` だけでなく、**`for-googlemaps`** も含まれています。同じ `MapViewState` / `MarkerState` / `CircleState` のコードのまま、Google Maps を 3 つ目のプロバイダとして差し込める、というのが建前です。

ただし Google Maps には他の 2 つに無い制約があります。

- API キーが必須（Manifest の `com.google.android.geo.API_KEY`）
- 地図タイルが課金対象（Google Maps Platform の SKU 課金）
- キーが無い状態で `GoogleMapView` を描画すると、地図は灰色のままエラーになる

この記事では、`for-googlemaps` の**アーティファクト構成と公開 API を実際の AAR から確認**し、**API キー未設定でもクラッシュせず MapLibre にフォールバックする 3 プロバイダ切替画面**と、その判定ロジックのユニットテストを作った記録をまとめます。

![TODO: 実機で撮影して screenshots/ へ置き、URL を差し替えてください](screenshots/issue-31-three-providers.png)

完成コード: https://github.com/saitojo1106/mapconductor-prc

- 画面: `app/src/main/java/com/example/mapconductorprc/demos/ThreeProvidersScreen.kt`
- ロジック: `app/src/main/java/com/example/mapconductorprc/demos/ThreeProvidersLogic.kt`
- テスト: `app/src/test/java/com/example/mapconductorprc/demos/ThreeProvidersLogicTest.kt`

:::note info
このドラフト時点で `./gradlew :app:testDebugUnitTest :app:assembleDebug` は成功しています（新規 15 ケースを含む）。ただし実機スクリーンショットと、キーを設定した状態での Google Maps 実表示は未取得です。記事では「AAR / Manifest / ビルドログから確定した事実」と「キー設定後に実機で確認すべきこと」を分けて書きます。
:::

# 先に結論

| 観点 | MapLibre | Open Mobile Maps | Google Maps |
|---|---|---|---|
| アーティファクト | `for-maplibre` + `android-sdk` | `for-openmobilemaps` + `mapscore` | `for-googlemaps` + `play-services-maps` |
| API キー | 不要 | 不要 | **必須** |
| ネイティブ `.so` | あり（`libmaplibre.so`） | あり（`libmapscore.so`） | **なし** |
| スタイル入力 | Style JSON URL | ラスタータイル URL | `GoogleMapDesign`（Normal / Satellite / Hybrid / Terrain） |
| チルト | ネイティブ 60° | 疑似（2D カメラ） | ネイティブ 67.5° |
| データ課金 | タイル提供元次第 | タイル提供元次第 | **Google Maps Platform の従量課金** |
| ライセンス | BSD-2-Clause | MPL-2.0 | Google Maps Platform 利用規約 |

**「キーが無ければ Google を選ばせない」を UI とロジックの両方で保証する**のが、この画面の設計方針です。キー未設定時に `GoogleMapView` を組み立てないので、既存の MapLibre / OMM のビルドとテストはそのまま通ります。

# for-googlemaps のモジュール構成

## BOM に入っているアーティファクト

`com.mapconductor:mapconductor-bom:1.3.1` の POM を展開すると、17 モジュールが制約として並びます。

```text
core, compose, for-arcgis, for-googlemaps, for-here, for-longdo,
for-mapbox, for-maplibre, for-mappls, for-maptiler,
for-openmobilemaps, for-tomtom, geojson, heatmap, icons, kml, marker-clustering
```

`for-googlemaps` は 1.3.1 として Maven Central に存在し、POM の依存は次の通りでした。

| 依存 | バージョン | スコープ |
|---|---|---|
| `com.google.android.gms:play-services-maps` | 20.0.0 | compile |
| `com.mapconductor:compose` | 1.3.1 | compile |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.2.10 | compile |
| `androidx.core:core-ktx` | 1.16.0 | runtime |
| `androidx.compose.ui:ui` / `foundation` | 1.7.8 | runtime |
| `com.squareup.okhttp3:okhttp` | 5.3.2 | runtime |
| `androidx.lifecycle:lifecycle-runtime-ktx` | 2.8.7 | runtime |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.9.0 | runtime |

AAR 自体は小さく、ネイティブライブラリを持ちません。

```text
$ stat -f "%z" ~/.gradle/caches/.../for-googlemaps-1.3.1.aar
212158
$ stat -f "%z" ~/.gradle/caches/.../play-services-maps-20.0.0.aar
355673
$ ls -l .../for-googlemaps-1.3.1.aar/classes.jar
231330
$ ls -l .../play-services-maps-20.0.0.aar/classes.jar
376076
```

合計 **567,831 B（約 554.5 KiB）** の AAR で、`.so` は 0 個です。MapLibre の `libmaplibre.so`（arm64 で 12.7 MB）や MapScore の `libmapscore.so`（同 7.2 MB）と比べると、**サイズ増加はほぼ dex とリソースだけ**です。実際、3 プロバイダ同居の debug APK でも `lib/` 配下は `libmaplibre.so` / `libmapscore.so` だけで、Google 由来の `.so` は入っていませんでした。

```text
$ unzip -l app-debug.apk | grep lib/arm64
  10096  lib/arm64-v8a/libandroidx.graphics.path.so
1292904  lib/arm64-v8a/libc++_shared.so
12742752 lib/arm64-v8a/libmaplibre.so
7200320  lib/arm64-v8a/libmapscore.so
```

## 公開 API（classes.jar を javap で確認）

`for-googlemaps` の公開面は MapLibre / OMM とほぼ同型です。

```text
com.mapconductor.googlemaps.GoogleMapViewKt
  GoogleMapView(state, modifier, markerTilingOptions, cameraRestriction, ... , content)
  createGoogleMapViewController(GoogleMapViewHolder, MarkerTilingOptions, MutableMapServiceRegistry)

com.mapconductor.googlemaps.GoogleMapViewStateImplKt
  rememberGoogleMapViewState(mapDesign, cameraPosition)

com.mapconductor.googlemaps.GoogleMapDesign
  Normal / Satellite / Hybrid / Terrain / None / Custom(int, List<AttributionRule>)

com.mapconductor.googlemaps.GoogleMapViewScope  (extends MapViewScope)
com.mapconductor.googlemaps.GoogleMapViewHolder  (MapView / GoogleMap をそのまま公開)
```

注目したいのは次の 2 点です。

1. `GoogleMapViewState` は `MapViewState<MapDesignTypeInterface<Int>>` を継承しており、`cameraPosition` や `moveCameraTo()` は他プロバイダと共通の API で扱えます。
2. `GoogleMapViewHolder` が `MapView` / `GoogleMap` を公開しているので、MapConductor で足りない設定だけネイティブ SDK に降りられます。

AAR の `AndroidManifest.xml` は `minSdkVersion 26` のみで、このアプリの `minSdk = 26` と一致します。

# セットアップ手順

## 1. 依存を追加する

BOM があるのでバージョン指定は不要です。`play-services-maps` は推移依存で入りますが、明示すると解決バージョンが読みやすくなります。

```kotlin
// gradle/libs.versions.toml
mapconductor-googlemaps = { group = "com.mapconductor", name = "for-googlemaps" }
play-services-maps = { group = "com.google.android.gms", name = "play-services-maps", version.ref = "playServicesMaps" }

// app/build.gradle.kts
implementation(platform(libs.mapconductor.bom))
implementation(libs.mapconductor.googlemaps)
implementation(libs.play.services.maps)
```

## 2. API キーを「無くてもビルドできる」形で注入する

キーをソースに書かず、Gradle プロパティ → 環境変数 → `local.properties` の順で読みます。**未設定なら空文字**を Manifest に渡すので、キーが無い環境でも `assembleDebug` は通ります。

```kotlin
// app/build.gradle.kts
val googleMapsApiKey: String = providers.gradleProperty("GOOGLE_MAPS_API_KEY")
    .orElse(providers.environmentVariable("GOOGLE_MAPS_API_KEY"))
    .orElse(
        providers.provider {
            val localProperties = rootProject.file("local.properties")
            if (!localProperties.exists()) return@provider ""
            localProperties.readLines()
                .firstOrNull { it.startsWith("GOOGLE_MAPS_API_KEY=") }
                ?.substringAfter("=")
                ?.trim()
                .orEmpty()
        },
    )
    .getOrElse("")

android {
    defaultConfig {
        manifestPlaceholders["googleMapsApiKey"] = googleMapsApiKey
    }
}
```

```xml
<!-- app/src/main/AndroidManifest.xml -->
<meta-data
    android:name="com.google.android.geo.API_KEY"
    android:value="${googleMapsApiKey}" />
```

`local.properties` は `.gitignore` 済みなので、キーがリポジトリに入ることはありません。CI では環境変数 `GOOGLE_MAPS_API_KEY` を渡す運用にできます。

## 3. Google Cloud Console 側の設定

1. Maps SDK for Android を有効化する
2. API キーを発行し、**パッケージ名と署名 SHA-1 で制限**する（debug と release で別キーにする）
3. 予算アラートを設定する（無料枠を超えた従量課金に気づくため）

MapConductor の公式セットアップは https://mapconductor.com/setup/android/google-maps/ にまとまっています。

# API キー未設定時の安全なフォールバック

## キー状態を 5 値で判定する

「空文字かどうか」だけでは、`YOUR_API_KEY` のようなダミー値や、解決されなかったプレースホルダを見逃します。そこで純 Kotlin の判定関数を用意しました。

```kotlin
internal enum class ApiKeyState(val label: String, val isUsable: Boolean) {
    PRESENT("設定済み", true),
    MISSING("未設定", false),
    UNRESOLVED_PLACEHOLDER("プレースホルダ未解決", false),
    PLACEHOLDER_VALUE("ダミー値", false),
    TOO_SHORT("形式が不正", false),
}

internal fun apiKeyState(rawValue: String?): ApiKeyState {
    val trimmed = rawValue?.trim().orEmpty()
    if (trimmed.isEmpty()) return ApiKeyState.MISSING
    if (trimmed.contains("\${")) return ApiKeyState.UNRESOLVED_PLACEHOLDER
    if (trimmed.lowercase() in PLACEHOLDER_VALUES) return ApiKeyState.PLACEHOLDER_VALUE
    if (trimmed.length < 20) return ApiKeyState.TOO_SHORT
    return ApiKeyState.PRESENT
}
```

キーの実在チェックはしません。できるのは「形式として使えそうか」の判定だけなので、**通信して検証しない**ことを設計上の前提にしています。実際の有効性は Google Maps の初回描画で判断されます。

## 要求と実表示を分ける

UI の選択状態（`requested`）と、実際に描画するプロバイダ（`active`）を分離すると、フォールバックが破綻しません。

```kotlin
internal data class ProviderSelection(
    val requested: ThreeProvider,
    val active: ThreeProvider,
    val requiresSetup: Boolean,
    val reason: String,
)

internal fun resolveProviderSelection(
    requested: ThreeProvider,
    googleMapsKey: ApiKeyState,
): ProviderSelection {
    if (requested == ThreeProvider.GOOGLE_MAPS && !googleMapsKey.isUsable) {
        return ProviderSelection(
            requested = requested,
            active = ThreeProvider.MAPLIBRE,
            requiresSetup = true,
            reason = "Google Maps の API キーが${googleMapsKey.label}のため、" +
                "クラッシュを避けて MapLibre で表示しています。",
        )
    }
    return ProviderSelection(requested, requested, false, "")
}
```

画面側は `selection.active` だけを見て `MapLibreMapView` / `OpenMobileMapsMapView` / `GoogleMapView` を出し分けます。Google を選んでもキーが無ければ `active` は MapLibre のままなので、**`GoogleMapView` の composable が呼ばれません**。

```kotlin
ThreeProvider.GOOGLE_MAPS -> if (keyState.isUsable) {
    GoogleMapView(state = googleMapsState, content = mapContent)
} else {
    ApiKeyFallbackPanel(requested = requested, keyState = keyState)
}
```

`GoogleMapViewState` 自体はキーの有無に関係なく生成できます（`MapView` を作るのは `GoogleMapView` の composable だけ）。そのため `remember` の条件分岐を作らずに済み、Compose の状態破棄も起きません。

# 3 プロバイダ切替画面の実装

## 画面構成

`ThreeProvidersScreen.kt` は上から次の順に並びます。

1. プレビュー（高さ 260dp）＋ 上部に 3 プロバイダの切替ボタン＋キー状態バッジ
2. フォールバック中の警告（該当時のみ）
3. カメラ引き継ぎの結果とプロバイダ別カメラ上限
4. `for-googlemaps` の 5 ステップセットアップガイド
5. 3 プロバイダ比較表
6. コスト・ライセンスの注意点

地図に載せるものは 3 プロバイダで共通です。

```kotlin
val mapContent: @Composable MapViewScope.() -> Unit = {
    Circle(circleState)
    Marker(markerState)
}
```

Google Maps のときだけ、`GoogleMapDesign` を切り替えるチップを出します。

```kotlin
private val GOOGLE_MAP_DESIGNS = listOf(
    "Normal" to GoogleMapDesign.Normal,
    "Satellite" to GoogleMapDesign.Satellite,
    "Hybrid" to GoogleMapDesign.Hybrid,
    "Terrain" to GoogleMapDesign.Terrain,
)
```

## カメラ引き継ぎ

プロバイダごとにカメラの上限が違います。切替時に中心座標とズームを引き継ぎ、はみ出す値だけ補正します。

| プロバイダ | zoom | tilt 上限 | 補正の内容 |
|---|---:|---:|---|
| MapLibre | 0–22 | 60° | ほぼそのまま |
| Open Mobile Maps | 0–21 | 0° | チルトを 0 に落とし、方位は保持 |
| Google Maps | 0–21 | 67.5° | チルト 67.5° を超えた分だけ補正 |

実装は「切替前のカメラをスナップショット → 行き先のポリシーで clamp → 移動」です。

```kotlin
LaunchedEffect(selection.active) {
    val target = selection.active
    if (target == previousProvider) return@LaunchedEffect

    val sourceCamera = when (previousProvider) {
        ThreeProvider.MAPLIBRE -> mapLibreState.cameraPosition
        ThreeProvider.OPEN_MOBILE_MAPS -> openMobileMapsState.cameraPosition
        ThreeProvider.GOOGLE_MAPS -> googleMapsState.cameraPosition
    }
    val result = cameraHandoff(previousProvider, target, cameraSnapshotOf(sourceCamera))
    val destinationCamera = MapCameraPosition(
        position = GeoPoint(result.after.latitude, result.after.longitude),
        zoom = result.after.zoom,
        tilt = result.after.tilt,
        bearing = result.after.bearing,
    )
    when (target) {
        ThreeProvider.MAPLIBRE -> mapLibreState.moveCameraTo(destinationCamera)
        ThreeProvider.OPEN_MOBILE_MAPS -> openMobileMapsState.moveCameraTo(destinationCamera)
        ThreeProvider.GOOGLE_MAPS -> googleMapsState.moveCameraTo(destinationCamera)
    }
    handoff = result
    previousProvider = target
}
```

`cameraHandoff()` は「どの値をどう補正したか」を文字列で返すので、そのまま画面に出せます。

```text
MapLibre → Open Mobile Maps
中心 35.68120, 139.76710 / zoom 13.0 / tilt 0.0° / bearing 20.0°
チルトを 45.0° → 0.0° に補正
```

# 3 プロバイダ比較（設計時の整理）

| 観点 | MapLibre | Open Mobile Maps | Google Maps |
|---|---|---|---|
| スタイル入力 | Style JSON URL | ラスタータイル URL | `GoogleMapDesign`（Normal / Satellite / Hybrid / Terrain） |
| API キー | 不要 | 不要 | 必須（Manifest meta-data） |
| ネイティブチルト | ○ 60° | △ 疑似（2D） | ○ 67.5° |
| 地図データの課金 | タイル提供元の規約次第 | タイル提供元の規約次第 | Google Maps Platform の SKU 課金 |
| ライセンス | BSD-2-Clause | MPL-2.0 | Google Maps Platform 利用規約 |
| ネイティブ `.so` | `libmaplibre.so` | `libmapscore.so` + `libc++_shared.so` | なし |

用途別の目安は次の通りです。

- **OSS で完結させたい / 既存の Style JSON 資産がある** → MapLibre
- **APK を軽くしたい / Capability 宣言で分岐したい** → Open Mobile Maps
- **住所検索・ストリートビュー・Google の地図データが要件** → Google Maps

# コスト・ライセンスの注意点

## Google Maps Platform

- Maps SDK for Android は **Dynamic Maps の SKU で課金**されます。地図を表示したセッション数ではなく、読み込み回数でカウントされる点に注意してください。
- 無料枠は月単位でリセットされますが、**上限に達すると課金される**だけで地図が止まるわけではありません。予算アラートと割り当て上限を必ず設定します。
- API キーは「アプリの制限」で `applicationId` と署名 SHA-1 を指定します。制限なしのキーは第三者に使われます。
- 料金・無料枠は変更されることがあります。実装前に公式の料金ページを確認してください。

## MapLibre / Open Mobile Maps

- SDK 自体は OSS（BSD-2-Clause / MPL-2.0）ですが、**地図タイルは別契約**です。
- OpenStreetMap の公式タイルサーバーは商用利用に制約があります。本番では自前配信か、MapTiler / Stadia Maps などの商用タイルを契約します。
- MapLibre は Style JSON、OMM はラスタータイル URL という違いがあるため、タイル提供元を替えるときの移行コストも変わります。

# ユニットテスト

判定とカメラ補正は Android に依存しないので、JVM のユニットテストで検証できます。新規 15 ケースです。

```text
$ ./gradlew :app:testDebugUnitTest
ThreeProvidersLogicTest tests=15 failures=0 errors=0
```

主なケースは次の通りです。

| ケース | 検証内容 |
|---|---|
| キーが null / 空 / 空白 | `MISSING` |
| `${googleMapsApiKey}` | `UNRESOLVED_PLACEHOLDER` |
| `YOUR_API_KEY` / `replace_me` | `PLACEHOLDER_VALUE` |
| 6 文字のキー | `TOO_SHORT` |
| 39 文字のキー（前後空白あり） | `PRESENT` |
| Google 選択 + キー未設定 | `active = MapLibre`、`requiresSetup = true` |
| Google 選択 + キー設定済み | `active = Google Maps` |
| MapLibre / OMM + キー未設定 | フォールバックしない |
| MapLibre → OMM | tilt 45 → 0、中心と方位は保持 |
| OMM → Google | tilt 45 は保持され、補正なし |
| Google へ緯度 90 / zoom 25 / tilt 80 / bearing -10 | 85 / 21 / 67.5 / 350 に補正 |
| 方位の正規化 | -10 → 350、370 → 10、-180 → 180 |
| 比較表・コスト表・セットアップ手順 | 3 プロバイダ分が欠けていない |

`formatCoordinate` と `normalizeBearing` は既存画面（`OsrmRoutingScreen.kt` / `TiltCompassScreen.kt`）と同名のトップレベル関数が既にあったため、`formatLatLng` / `normalizeBearingTo360` に改名しました。同じパッケージに置くときは名前空間に注意が必要です。

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

結果は **BUILD SUCCESSFUL**。ユニットテストは既存分を含めて全通過し、debug APK は **97,761,924 B（約 93.2 MiB）** でした。3 プロバイダ同居でもネイティブ `.so` は MapLibre と MapScore の 2 つだけです。

merged manifest では、キー未設定時に空文字が入ることを確認しました。

```xml
<meta-data
    android:name="com.google.android.geo.API_KEY"
    android:value="" />
```

:::note warn
`CatalogScreen.kt` / `MainActivity.kt` / `HelloMapScreen.kt` は並行作業とのコンフリクトを避けるため編集していません。したがってこの画面はカタログ未登録で、表示にはカタログへの 1 行追加が必要です。画面単体のコンパイルとビルドは上記コマンドで確認済みです。
:::

# ハマりどころ

## OkHttp が 4.12.0 → 5.3.2 に上がる

`for-googlemaps` が `okhttp:5.3.2` を runtime 依存に持つため、既存の 4.12.0 が 5.3.2 に解決されます。

```text
+--- com.squareup.okhttp3:okhttp:4.12.0 -> 5.3.2
|    \--- com.squareup.okhttp3:okhttp-android:5.3.2
```

今回はビルド・テストとも問題ありませんでしたが、OkHttp のメジャーアップは挙動差が出やすいので、既存機能の通信があるアプリでは回帰確認が必要です。

## coroutines も 1.9.0 → 1.10.2 に上がる

同じく推移解決で `kotlinx-coroutines-android` が 1.10.2 になります。`kotlinx-coroutines-test` は 1.9.0 のままなので、バージョンを揃えたい場合は明示的に上げます。

## キー未設定でもビルドは通るが、地図は出ない

Google Maps の API キーは**ビルド時には検証されません**。空文字でも APK は作れてしまいます。だからこそ、実行時に `ApiKeyState` で判定して `GoogleMapView` を描画しない設計が必要でした。

## `GoogleMapView` の引数順

`GoogleMapView(state, modifier, markerTilingOptions, cameraRestriction, ...)` と引数が多いので、名前付き引数で呼ぶのが安全です。`content` は最後のスロットです。

# まとめ

- MapConductor 1.3.1 の BOM には `for-googlemaps` が含まれ、`GoogleMapView` / `rememberGoogleMapViewState` / `GoogleMapDesign` は MapLibre / OMM とほぼ同型の API で使えます
- Google Maps は **API キー必須・課金対象・ネイティブ `.so` なし**。AAR は 2 つ合わせて約 554.5 KiB で、サイズ増は dex とリソースが中心でした
- キーは `local.properties` / 環境変数 / Gradle プロパティから Manifest プレースホルダ経由で注入し、未設定なら空文字のままビルドできます
- 「要求プロバイダ」と「実表示プロバイダ」を分離し、キーが使えないときは MapLibre にフォールバックするので、**キー未設定でもクラッシュしません**
- カメラは中心・ズームを引き継ぎ、プロバイダ上限（tilt 60° / 0° / 67.5°）に合わせて補正します

次にやるなら、実機で 3 プロバイダのスクリーンショットを撮り、Google Maps の実表示と課金カウントを確認するところです。

# 参考

- MapConductor（GitHub 組織）: https://github.com/MapConductor
- for-googlemaps リポジトリ: https://github.com/MapConductor/android-for-googlemaps
- Google Maps セットアップ: https://mapconductor.com/setup/android/google-maps/
- MapConductor 日本語ドキュメント: https://mapconductor.com/ja/get-started/
- Google Maps Platform 料金: https://mapsplatform.google.com/pricing/
- MapLibre Native: https://github.com/maplibre/maplibre-native
- Open Mobile Maps: https://github.com/openmobilemaps/maps-core
