<!--
タイトル: 【Android】MapLibre vs Open Mobile Maps を AAR・.so・Capability で徹底比較 ― MapConductor 1.3.1 の実測ダッシュボード
タグ: Android, Kotlin, JetpackCompose, MapLibre, OpenMobileMaps, MapConductor, 比較
-->

# はじめに

MapConductor 1.3.1 は、同じ `MapViewState` / `MarkerState` / `PolygonState` のコードで MapLibre と Open Mobile Maps（以下 OMM）を切り替えられます。便利な一方で、実際にプロダクトへ採用するときは次の問いに答える必要があります。

- 依存 AAR とネイティブ `.so` はどれくらい違うのか
- APK に載るのはどのサイズなのか
- 対応している機能（Capability）は同じなのか
- `MapCameraPosition` や `MapUISettings` の挙動差はどこにあるのか
- 最終的にどちらを選べばよいのか

この記事では、MapConductor 1.3.1 / MapLibre 13.4.1 / Open Mobile Maps 4.0.0 を同じプロジェクトに同居させ、**Gradle キャッシュ上の AAR と AAR 内 `jni/*.so` を byte 単位で実測**しました。その結果を表示する比較ダッシュボード `ProviderComparisonScreen.kt` と、比較ロジックのユニットテストも作りました。

<!-- スクリーンショット: 代表カットは screenshots/demo-provider-comparison.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![MapLibre 側の比較ダッシュボード（上部プレビュー＋実測カード・エミュレータ撮影）](screenshots/demo-provider-comparison.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: Open Mobile Maps 側の比較ダッシュボード （予定ファイル: `screenshots/issue-25-provider-comparison-omm.png`）

> 📷 未撮影（実機撮影待ち）: Capability マトリクスの「差分のみ」表示 （予定ファイル: `screenshots/issue-25-provider-comparison-capability.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/ProviderComparisonScreen.kt`
比較ロジック: `app/src/main/java/com/example/mapconductorprc/demos/ProviderComparisonLogic.kt`
ユニットテスト: `app/src/test/java/com/example/mapconductorprc/demos/ProviderComparisonLogicTest.kt`

:::note info
このドラフトの時点で、`./gradlew :app:testDebugUnitTest :app:assembleDebug` は成功しています（新規9ケースを含む全テスト通過）。ただし実機・エミュレータでのスクリーンショットと、メモリ・FPS の実機計測は未取得です。本文では「AAR / bytecode から確定した事実」と「実機で測る必要があるもの」を分けて書きます。
:::

# 先に結論

| 観点 | MapLibre 13.4.1 | Open Mobile Maps 4.0.0 | 勝者 |
|---|---:|---:|---|
| 依存 AAR/JAR 合計（zip） | 196,483,295 B / 187.4 MiB | 126,946,216 B / 121.1 MiB | OMM |
| ネイティブ `.so` 合計（4 ABI） | 48,562,844 B / 46.3 MiB | 32,337,812 B / 30.8 MiB | OMM |
| `arm64-v8a` の `.so` | 12,742,752 B / 12.2 MiB | 8,493,224 B / 8.1 MiB | OMM |
| SDK の `classes.jar` | 765,031 B / 0.73 MiB | 929,268 B / 0.89 MiB | MapLibre |
| Capability 宣言数 | 0 / 17 | 8 / 17 | OMM（API 判定） |
| Style JSON / ベクタータイル | ○ `styleJsonURL` | × `tileUrlTemplate` のみ | MapLibre |
| ネイティブ 3D / チルト | ○ ネイティブ pitch | △ 2D カメラで疑似再現 | MapLibre |
| ジェスチャー個別 ON/OFF | ○ `UiSettings` | × タッチハンドラ全体のみ | MapLibre |
| ライセンス | BSD-2-Clause | MPL-2.0 | 要件次第 |

**サイズは OMM、表現力とネイティブ挙動は MapLibre** という、はっきりしたトレードオフになりました。

同じアプリに両方を入れた debug APK は **97,299,285 B / 92.8 MiB**、うち `.so` が **80,938,048 B / 77.2 MiB** です。これは両プロバイダ同梱・debug ビルドの値なので、単独プロバイダの APK 増分は「ABI 別 `.so`」の表を見るのが正解です。

# 計測条件

## 何を測ったか

Gradle のモジュールキャッシュ（`~/.gradle/caches/modules-2/files-2.1/`）に落ちている AAR / JAR を対象に、次を測りました。

1. AAR / JAR ファイルそのものの zip サイズ（`stat -f "%z"`）
2. AAR 内 `jni/<abi>/*.so` の uncompressed size（`unzip -l`）
3. AAR 内 `classes.jar` のサイズ
4. debug APK のファイルサイズと、APK 内 `lib/<abi>/*.so` の uncompressed size

`.so` は APK 内で **Stored（無圧縮）** でした。したがって `jni/*.so` のバイト数は、そのまま APK のサイズに効きます。

```text
$ unzip -v app/build/outputs/apk/debug/app-debug.apk | grep lib/arm64
 1292904  Stored  1292904   0%  lib/arm64-v8a/libc++_shared.so
12742752  Stored 12742752   0%  lib/arm64-v8a/libmaplibre.so
 7200320  Stored  7200320   0%  lib/arm64-v8a/libmapscore.so
```

## 集計範囲

比較を公平にするため、**プロバイダ固有の依存だけ**を足しています。両方で使う Kotlin、AndroidX、OkHttp、Compose、`mapconductor-core` / `compose` は除外しました。

| プロバイダ | アダプタ | SDK | 固有の推移依存 |
|---|---|---|---|
| MapLibre | `com.mapconductor:for-maplibre:1.3.1` | `org.maplibre.gl:android-sdk:13.4.1` | annotation-v9、gestures、geojson、turf |
| OMM | `com.mapconductor:for-openmobilemaps:1.3.1` | `io.openmobilemaps:mapscore:4.0.0` | djinni-support-lib |

:::note warn
`for-maplibre:1.3.1` の POM は `android-sdk:13.3.1` を要求しますが、このアプリは `13.4.1` を直接指定しているため、実測対象は 13.4.1 です。POM の宣言バージョンと実解決バージョンは一致しないことがあります。
:::

## AAR サイズは APK サイズではない

最初に注意しておきたいのがここです。MapLibre の AAR は 196 MB ありますが、その大半は `prefab/` 配下の**静的ライブラリ**です。APK に同梱されるのは `jni/<abi>/*.so` だけなので、AAR の zip サイズをそのまま APK 増分と読むと誤ります。

| 項目 | MapLibre android-sdk 13.4.1 | OMM mapscore 4.0.0 |
|---|---:|---:|
| AAR の zip サイズ | 196,007,799 B | 126,759,436 B |
| AAR 内 `prefab` 静的ライブラリ合計（uncompressed） | 718,041,760 B | 437,696,332 B |
| AAR 内 `jni/*.so` 合計（uncompressed） | 48,562,844 B | 32,337,812 B |
| AAR 内 `classes.jar` | 765,031 B | 929,268 B |

この記事では、**配布物の重さ**として AAR/JAR 合計を、**APK への実影響**として `jni/*.so` を別々に扱います。

# 依存 AAR / JAR の実測

## 内訳

| アーティファクト | サイズ | 備考 |
|---|---:|---|
| **MapLibre 合計** | **196,483,295 B / 187.4 MiB** | |
| `for-maplibre-1.3.1.aar` | 250,360 B | MapConductor アダプタ |
| `android-sdk-13.4.1.aar` | 196,007,799 B | MapLibre Native 本体 |
| `android-plugin-annotation-v9-3.0.2.aar` | 84,117 B | annotation |
| `maplibre-android-gestures-0.0.4.aar` | 42,725 B | gesture detector |
| `android-sdk-geojson-6.0.1.jar` | 70,349 B | GeoJSON |
| `android-sdk-turf-6.0.1.jar` | 27,945 B | Turf |
| **OMM 合計** | **126,946,216 B / 121.1 MiB** | |
| `for-openmobilemaps-1.3.1.aar` | 168,518 B | MapConductor アダプタ |
| `mapscore-4.0.0.aar` | 126,759,436 B | MapScore 本体 |
| `djinni-support-lib-1.4.0.aar` | 18,262 B | Djinni ランタイム |

MapLibre は OMM より **69,537,079 B / 66.3 MiB** 大きい。OMM を 100 とすると MapLibre は **154.8%**、OMM は MapLibre 比で **35.4% 小さい**という関係です。

## `classes.jar` は OMM のほうが少し大きい

| SDK | `classes.jar` |
|---|---:|
| MapLibre 13.4.1 | 765,031 B / 0.73 MiB |
| MapScore 4.0.0 | 929,268 B / 0.89 MiB |

OMM のほうが **164,237 B（約 0.16 MiB）大きい**。OMM は MapScore の Kotlin ラッパーと Djinni 生成コードを AAR 内に持つため、コードサイズでは逆転しています。ただしネイティブ `.so` の差に比べれば誤差です。

# ネイティブ `.so` の実測

## ABI 別

| ABI | MapLibre | OMM | OMM の削減率 |
|---|---:|---:|---:|
| `arm64-v8a` | 12,742,752 B / 12.15 MiB | 8,493,224 B / 8.10 MiB | −33.3% |
| `armeabi-v7a` | 9,406,240 B / 8.97 MiB | 6,253,380 B / 5.96 MiB | −33.5% |
| `x86` | 13,110,180 B / 12.50 MiB | 8,824,584 B / 8.42 MiB | −32.7% |
| `x86_64` | 13,303,672 B / 12.69 MiB | 8,766,624 B / 8.36 MiB | −34.1% |
| **合計** | **48,562,844 B / 46.31 MiB** | **32,337,812 B / 30.84 MiB** | **−33.4%** |

- MapLibre は `libmaplibre.so` 1本
- OMM は `libmapscore.so` と `libc++_shared.so` の2本

OMM の数値は **`libmapscore.so` + `libc++_shared.so` の合計**です。`libc++_shared.so` は OMM だけのものではありませんが、この AAR が同梱してくるため、APK への影響として合算しました。

OMM のほうが各 ABI で約 1/3 小さい。ネイティブ差分は **16,225,032 B / 15.5 MiB** です。

## debug APK 内の `.so`

両プロバイダを同梱した debug APK を実際に解凍した結果です。

| ABI | APK 内 `lib/<abi>/*.so` 合計 |
|---|---:|
| `arm64-v8a` | 21,246,072 B / 20.26 MiB |
| `armeabi-v7a` | 15,666,872 B / 14.94 MiB |
| `x86` | 21,944,048 B / 20.93 MiB |
| `x86_64` | 22,081,056 B / 21.06 MiB |
| **4 ABI 合計** | **80,938,048 B / 77.19 MiB** |

| APK 全体 | 値 |
|---|---:|
| `app-debug.apk` | 97,299,285 B / 92.79 MiB |
| うち `.so` | 80,938,048 B / 77.19 MiB（83.2%） |
| うち dex（debug / uncompressed） | 約 36.8 MiB（APK 内では Deflate され約 14.2 MiB） |

debug APK は Compose の tooling や R8 無効化で dex が大きくなります。APK サイズの議論をするときは、**debug の絶対値ではなく `.so` の差分**を見るのが安全です。`.so` はリリースでも圧縮されず、ABI ごとにそのまま残ります。

# Capability の実測

## 17 個の Capability と 5 種類の Status

`com.mapconductor.core.map.MapCapability` は次の 17 個の enum です。

```text
Marker, Polyline, Polygon, Circle, GroundImage, RasterLayer,
PolygonHoles, ClickPassthrough, MarkerDrag, CameraTilt,
CameraRotate, CameraRestriction, ScreenProjectionSync,
GestureScroll, GestureZoom, GestureRotate, GestureTilt
```

`MapCapabilityStatus` は `Supported` / `Approximated` / `Degraded` / `Unsupported` / `Unknown` の 5 種類。`MapServiceRegistry.capabilityStatus()` のデフォルト実装は **`Unknown`** を返します。

## MapLibre は 0 件、OMM は 8 件

`for-maplibre-1.3.1.aar` の `classes.jar` を `javap` と文字列検索で調べたところ、**MapLibre 側には `MapCapability` への参照も `declare` 呼び出しも存在しません**。一方、OMM には `OpenMobileMapsCapabilities.declare()` があり、`OpenMobileMapsMapViewController.declareCapabilities()` から呼ばれています。

```text
# MapLibre 側: MapCapability 参照なし
$ grep -rl "MapCapability" .../for-maplibre/classes.jar 展開先
（ヒットなし）

# OMM 側: 宣言クラスあり
com/mapconductor/openmobilemaps/OpenMobileMapsCapabilities.class
```

その結果が次のマトリクスです。「— 未宣言」は **プロバイダが declare していない**という意味で、未対応ではありません。

| Capability | MapLibre | OMM | 備考 |
|---|---|---|---|
| Marker | — 未宣言 | — 未宣言 | 両者とも `MarkerController` を実装 |
| Polyline | — 未宣言 | — 未宣言 | 両者とも `PolylineController` を実装 |
| Polygon | — 未宣言 | — 未宣言 | 両者とも `PolygonController` を実装 |
| Circle | — 未宣言 | — 未宣言 | 両者とも `CircleController` を実装 |
| GroundImage | — 未宣言 | — 未宣言 | 両者とも `GroundImageController` を実装 |
| RasterLayer | — 未宣言 | — 未宣言 | 両者とも `RasterLayerController` を実装 |
| PolygonHoles | — 未宣言 | ○ 対応 | OMM は Supported を明示 |
| ClickPassthrough | — 未宣言 | ○ 対応 | OMM は Supported を明示 |
| MarkerDrag | — 未宣言 | ○ 対応 | OMM は Supported を明示 |
| CameraTilt | — 未宣言 | △ 近似 | OMM は 2D カメラで疑似再現 |
| CameraRotate | — 未宣言 | — 未宣言 | 両者とも回転を実装 |
| CameraRestriction | — 未宣言 | — 未宣言 | core の `BaseMapViewController` が補正 |
| ScreenProjectionSync | — 未宣言 | ○ 対応 | OMM は Supported を明示 |
| GestureScroll | — 未宣言 | × 非対応 | OMM は個別ジェスチャー制御に非対応 |
| GestureZoom | — 未宣言 | × 非対応 | 同上 |
| GestureRotate | — 未宣言 | — 未宣言 | MapLibre は `UiSettings` で個別切替 |
| GestureTilt | — 未宣言 | × 非対応 | OMM は 2D カメラでチルト操作なし |

## OMM が宣言している理由文（bytecode から）

`OpenMobileMapsCapabilities.declare()` の定数プールから、次の文字列がそのまま取れます。

```text
CameraTilt (Approximated):
  the 2d camera has no pitch; tilt is emulated by rotating the view and
  shifting the camera target (same method as android-for-arcgis 2d)

GestureTilt (Unsupported):
  the 2d camera has no pitch, so there is no tilt gesture to enable or disable

GestureScroll / GestureZoom (Unsupported):
  the sdk exposes no per-gesture toggle; only the whole touch handler can be turned off
```

つまり OMM の「非対応」は、スクロールやズームができないという意味ではありません。**ジェスチャー単位の ON/OFF ができない**という意味です。ここを誤読すると、実装方針を間違えます。

## Capability API を使うなら OMM

`capabilityStatus()` で機能分岐する UI を作る場合、MapLibre は全件 `Unknown` になるため、そのままでは分岐に使えません。

```kotlin
val status = registry.capabilityStatus(MapCapability.CameraTilt)
if (status.isKnownUnsupported()) {
    // OMM ならここに来る（2D カメラ）
}
```

`isKnownUnsupported()` は `Unsupported` のときだけ true です。`Unknown` は「未宣言」であって「非対応」ではないため、MapLibre では何も判定できません。MapLibre を使うなら、`MapUISettings` や各 Controller の実装を直接確認する必要があります。

# API 挙動差

| 項目 | MapLibre | OMM |
|---|---|---|
| Capability 宣言 | 0 / 17（全件 Unknown） | 8 / 17 |
| スタイル入力 | `MapLibreDesign(styleJsonURL)` | `OpenMobileMapsDesign(tileUrlTemplate, tileSize)` |
| チルト | SDK ネイティブの pitch | `OpenMobileMapsMapSurface` が view を回転・拡大して疑似再現 |
| スクロール / ズーム / 回転 / チルトの個別制御 | `UiSettings.set*GesturesEnabled` | タッチハンドラ全体の ON/OFF のみ |
| 投影 | core の共通 `MapProjection` | `ScreenProjectionSync` を Supported と宣言 |
| ネイティブライブラリ | `libmaplibre.so` | `libmapscore.so` + `libc++_shared.so` |
| ライセンス | BSD-2-Clause | MPL-2.0 |

MapLibre の `applyUISettings` は bytecode 上で次の4つを呼んでいます。

```text
UiSettings.setScrollGesturesEnabled(Z)
UiSettings.setZoomGesturesEnabled(Z)
UiSettings.setRotateGesturesEnabled(Z)
UiSettings.setTiltGesturesEnabled(Z)
```

OMM は `MapUISettings` を受け取っても、ジェスチャー単位の setter を持たないため、`GestureScroll` / `GestureZoom` を `Unsupported` と宣言しています。

## スタイル入力の差は大きい

`MapLibreDesign` は `styleJsonURL` を受け取ります。MapLibre Style JSON をそのまま渡せるので、既存のベクタータイル、レイヤー、フィルタ、フォント、スプライトを再利用できます。

`OpenMobileMapsDesign` は `tileUrlTemplate` / `tileSize` / `attributionRules` のみです。MapConductor 1.3.1 の OMM アダプタは**ラスタータイル URL テンプレート**を渡す設計で、Style JSON は受け取りません。MapScore 本体にはベクターレイヤー機能がありますが、このアダプタの公開 API からは使えません。

「既存の MapLibre Style JSON 資産がある」「ベクタータイルの表現を保ちたい」なら、この一点で MapLibre が選ばれます。

# 描画エンジンの違い

## MapLibre Native

MapLibre は C++ の MapLibre Native が Style JSON を解釈し、ベクタータイルを GPU で描画します。レイヤーのフィルタや data-driven styling、シンボルの衝突判定、フォント glyph、スプライトを SDK 側が持ちます。ピッチ・ベアリングもカメラの正式なパラメータです。

`MapCameraPosition` には `tilt` があり、MapLibre はこれをネイティブに扱えます。3D 建物風の表現や斜め視点のパンは、MapLibre のほうが素直です。

## Open Mobile Maps / MapScore

OMM は `io.openmobilemaps.mapscore.map.view.MapView` を `FrameLayout` で包んだ `OpenMobileMapsMapSurface` を持ちます。`visualTilt` を設定すると、view の回転と拡大、カメラターゲットの移動で斜め視点を疑似再現します。

```kotlin
// OpenMobileMapsMapSurface は FrameLayout
// visualTilt を onLayout / applyVisualTilt で行列に反映する
```

そのため、チルトは「できない」わけではありませんが、MapLibre のネイティブ pitch と同じものではありません。Capability でも `Approximated` と正直に宣言されています。

描画対象は MapConductor 1.3.1 のアダプタではラスタータイル中心です。ラスターの場合はタイル画像とテクスチャがメモリに載るため、ベクタータイルの MapLibre とはメモリの増え方が違います。

# メモリ比較（今回は未計測）

正直に書くと、この Issue では**実機のメモリは計測していません**。`.so` のファイルサイズはディスク上の話で、プロセスの PSS や GPU メモリとは別物です。ここで推測値を出すのは避けます。

コードとアーキテクチャから言えるのは次の範囲です。

- MapLibre はベクタータイル、glyph、sprite、レイヤー描画用のバッファをネイティブヒープに持つ
- OMM はラスタータイルのビットマップと GL テクスチャを保持する。タイル画像の解像度・一枚あたりのバイト数に比例しやすい
- どちらも MapConductor の `MarkerViewportSwitch` により、遠景ではマーカーをタイルラスタライズへ落とす。マーカー数が多いときのメモリはプロバイダだけで決まらない
- OMM は `libc++_shared.so` を同梱するが、プロセス内で1回ロードされる共有ライブラリであり、`.so` の 1.2 MiB がそのまま PSS に加算されるわけではない

実機で比較するときは、同じカメラ・同じマーカー数・同じズームで次を取るのが再現性があります。

```bash
# 起動して 10 秒待ってから取得
adb shell dumpsys meminfo com.example.mapconductorprc | head -40

# native / graphics を含む詳細
adb shell dumpsys meminfo -d com.example.mapconductorprc

# 画面遷移を繰り返した後の再取得
adb shell am force-stop com.example.mapconductorprc
```

見る項目は **Total PSS / Native Heap / Graphics / GL mtrack** です。メモリは「起動直後」「同じ地点を 3 分眺めた後」「別の地点へ移動した後」で変わるので、1回の値だけで判断しないほうがよいです。FPS も同様に、`adb shell dumpsys gfxinfo` や Macrobenchmark で別途計測が必要です。この記事の数値表は、あくまで**依存サイズと Capability の実測**です。

# 比較ダッシュボードの実装

## 画面構成

`ProviderComparisonScreen.kt` は、上部にプロバイダ切替付きの地図プレビュー、下部にスクロール可能な比較カードを置いています。

:::note warn
この画面は `CatalogScreen` に登録済みです（デモ ID: `provider-comparison`）。カタログ一覧から開けます。
:::

```text
┌─────────────────────────────┐
│  Provider Comparison / 実測値   │
│  [MapLibre] [OMM]              │
│  地図プレビュー（タップ不要）      │
├─────────────────────────────┤
│  実測サマリー                   │
│  ABI 別ネイティブ .so            │
│  Capability 宣言（17 件）        │
│  API 挙動差                     │
│  プロバイダ特性                  │
│  選定フローチャート              │
│  計測メモ                       │
└─────────────────────────────┘
```

プロバイダを切り替えると、地図の実装（`MapLibreMapView` / `OpenMobileMapsMapView`）と、カード内で強調表示される列が同時に変わります。カメラ位置は既存デモと同じ `moveCameraTo` で引き継ぎます。

```kotlin
LaunchedEffect(provider) {
    if (provider == MapProvider.OPEN_MOBILE_MAPS) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

## データは純粋ロジックへ

Composable の中に数値を直書きすると、テストも記事の更新もつらくなります。`ProviderComparisonLogic.kt` に実測値と判定を寄せました。

```kotlin
internal data class ProviderFootprint(
    val provider: MapProvider,
    val adapterAarBytes: Long,
    val sdkAarBytes: Long,
    val transitiveArtifactBytes: Long,
    val sdkClassesJarBytes: Long,
) {
    val artifactBytes: Long
        get() = adapterAarBytes + sdkAarBytes + transitiveArtifactBytes
}
```

`nativeBytes` は ABI の表から合計します。画面とテストが同じ定数を見るので、「記事に書いた数値と画面の数値が違う」という事故が起きません。

```kotlin
internal val ProviderFootprint.nativeBytes: Long
    get() = abiFootprints.sumOf { it.bytesFor(provider) }
```

## Capability は「宣言」と「実装」を分ける

画面では、MapLibre の全件 `Unknown` を「未対応」と誤解されないよう、`— 未宣言` と表示し、注記を添えています。

```kotlin
internal enum class CapabilityStatus(val symbol: String, val label: String) {
    SUPPORTED("○", "対応"),
    APPROXIMATED("△", "近似"),
    UNSUPPORTED("×", "非対応"),
    UNDECLARED("—", "未宣言"),
}
```

「差分のみ」フィルタは、`maplibre != openMobileMaps` の 8 行だけを残します。全 17 件と差分 8 件を切り替えられるので、記事を書きながら「どこが本質的な差か」を確認できます。

## 選定フローチャート

用途チップを選ぶと、推奨プロバイダと理由・注意点を返します。

```kotlin
internal fun recommendationFor(useCase: ComparisonUseCase): ProviderRecommendation = when (useCase) {
    ComparisonUseCase.LIGHTWEIGHT_APK -> ProviderRecommendation(
        provider = MapProvider.OPEN_MOBILE_MAPS,
        reason = "AAR は 121.1 MiB、ネイティブ .so は 30.8 MiB。MapLibre より .so で 15.5 MiB（33.4%）小さい。",
        caveat = "MapConductor 1.3.1 の OMM はラスタータイル URL テンプレート中心で、Style JSON の表現力は MapLibre が上。",
    )
    // ...
}
```

# 機能対応マトリクスと選定フロー

## 選定フローチャート

```mermaid
flowchart TD
    A[APK サイズが最優先?] -->|Yes| O[Open Mobile Maps]
    A -->|No| B[既存の Style JSON / ベクタータイルを使う?]
    B -->|Yes| M[MapLibre]
    B -->|No| C[Capability API で機能分岐したい?]
    C -->|Yes| O
    C -->|No| D[ネイティブ 3D / チルトが重要?]
    D -->|Yes| M
    D -->|No| E[明示的なオフライン制御が必要?]
    E -->|Yes| M
    E -->|No| O
```

## 用途別の結論

| 用途 | 推奨 | 理由 | 注意点 |
|---|---|---|---|
| APK を軽くしたい | OMM | `.so` が 46.3 → 30.8 MiB、AAR も 187.4 → 121.1 MiB | ラスタータイル中心。Style JSON は不可 |
| 3D・チルトを滑らかに | MapLibre | ネイティブ pitch。OMM は疑似再現 | `.so` が 15.5 MiB 大きい |
| 既存 Style JSON を再利用 | MapLibre | `styleJsonURL` をそのまま渡せる | OMM は `tileUrlTemplate` のみ |
| Capability で分岐 | OMM | 17 件中 8 件を宣言 | MapLibre は全件 Unknown。未宣言≠未対応 |
| オフライン・キャッシュ制御 | MapLibre | `OfflineManager` / ambient cache / `setConnected` | MapConductor の公開 API から `MapLibreMap` を取り出す回避策が必要 |

「オフライン」は既存の Issue #20 で詳しく調べました。MapLibre は `OfflineManager` と ambient cache を持ち、OMM は `DataLoader` のディスクキャッシュ（50 MiB）が中心です。ただし MapConductor 1.3.1 の `MapViewState` から生の `MapLibreMap` は公開されていないため、SDK 直利用が必要になります。

# テスト

比較ロジックには 9 ケースの JVM テストを追加しました。

- `formatComparisonBytes` の B / KiB / MiB 境界
- AAR の実測値（`artifactBytes`、`classes.jar`、推移依存）
- `.so` の 4 ABI 合計と削減率
- `arm64-v8a` / `armeabi-v7a` の個別値
- AAR 比率（1.5478 倍）と差分率（35.39%）
- Capability の宣言数（MapLibre 0 / OMM 8）と代表ステータス
- 「差分のみ」が 8 行になること
- 5 つの用途別推奨
- SDK バージョン・ライセンス・ネイティブライブラリ名

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

結果は `BUILD SUCCESSFUL`。`ProviderComparisonLogicTest` の 9 ケースを含む全ユニットテストが通り、debug APK も生成できました。

:::note warn
スクリーンショットはプレースホルダです。Open Mobile Maps の描画は OpenGL ES 3.2 対応の実機が必要なので、エミュレータで確認する場合は対応状況を先に確認してください。
:::

# まとめ

- **サイズは OMM**。ネイティブ `.so` は 46.3 MiB → 30.8 MiB で、OMM が 33.4% 小さい。APK への実影響はこの差分（約 15.5 MiB）で考える
- **AAR の zip サイズは APK サイズではない**。MapLibre の AAR 196 MB の大半は `prefab` の静的ライブラリで、APK に載るのは `jni/*.so` だけ
- **Capability API は OMM のみ**。MapLibre は 0 / 17 宣言で、`capabilityStatus()` は全件 `Unknown`。未宣言を未対応と読み替えない
- **表現力・3D・ジェスチャー制御・オフラインは MapLibre**。Style JSON とネイティブ pitch は依然として強い
- **メモリと FPS は未計測**。この記事の数値は依存サイズと Capability の実測値。実機 PSS とフレーム時間は別 Issue で測る

同じコードで切り替えられるのが MapConductor の強みですが、依存サイズと Capability の違いはコードだけでは見えません。今回のように AAR と bytecode を直接見ると、選定の根拠を数字で説明できるようになります。

# 参考

- リポジトリ: https://github.com/saitojo1106/mapconductor-prc
- 画面: `app/src/main/java/com/example/mapconductorprc/demos/ProviderComparisonScreen.kt`
- ロジック: `app/src/main/java/com/example/mapconductorprc/demos/ProviderComparisonLogic.kt`
- テスト: `app/src/test/java/com/example/mapconductorprc/demos/ProviderComparisonLogicTest.kt`
- オフライン検証（Issue #20）: `article/issue-20-offline-cache.md`
- MapLibre Native: https://github.com/maplibre/maplibre-native
- Open Mobile Maps: https://github.com/openmobilemaps/maps-core
