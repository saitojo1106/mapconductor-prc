<!--
タイトル: 【Android】MapConductor を 40 本検証して分かった総まとめ ― 採用基準・プロバイダ選定・ハマりどころ Top 10
タグ: Android, Kotlin, JetpackCompose, MapLibre, OpenMobileMaps, GoogleMaps, MapConductor
-->

# はじめに

MapConductor 1.3.1 を起点に、このリポジトリでは 40 本の Issue を積み上げてきました。地図を出すところから始めて、図形・カメラ・オフライン・プロバイダ比較・Compose 設計・Flutter 連携まで、ひととおり触ったことになります。

本記事は、その 40 本の**総まとめ**です。個別記事の内容を要約するだけでなく、記事をまたいで初めて見えてきた次の 5 つを 1 本にまとめます。

1. 40 本のカテゴリ別インデックス（各記事の実測値つき）
2. 「どんなプロジェクトなら MapConductor を採用してよいか／見送るべきか」の判断マトリクス
3. MapLibre / Open Mobile Maps / Google Maps / Mapbox / HERE / ArcGIS の選定ガイド
4. 実際に踏んだハマりどころと回避策の Top 10（全 41 件のエッジケースから）
5. Dart / Flutter 連携と KMP の展望、そして本家への期待

完成コード: https://github.com/saitojo1106/mapconductor-prc

:::note warn
この記事の数値は、原則として各記事で実測した値をそのまま引用しています。ただし次の 3 種類が混ざるので、表ごとに「実測」「一次情報」「モデル」を明記します。

- **実測**: Gradle / APK / AAR / bytecode / ユニットテストの結果
- **一次情報**: 各社の料金ページ・公式 README（取得日を明記）
- **モデル**: 移行工数シミュレータの出力（係数は仮定）

代表スクリーンショットは各デモ画面ぶん（`screenshots/demo-*.png` 37 枚と MP4 5 本）をヘッドレスエミュレータで撮影済みです。Open Mobile Maps と実機固有の見え方は Pixel 8a など実機での確認が必要で、各記事の未撮影カットとして残しています。
:::

# 先に結論

40 本を貫いて言えることを、先に 8 つに絞ります。

| # | 結論 | 根拠（実測） |
|---|---|---|
| 1 | **「同じ Compose コードでプロバイダを差し替えられる」は本当**。ただし差し替わるのは `MapView` と State だけで、スタイル・認証・課金・表現力は差し替わらない | `HelloMapScreen` のオーバーレイ定義を 1 行も変えずに MapLibre / OMM / Google へ移行。最小差分はどのプロバイダも 6 行 |
| 2 | **APK サイズを決めるのはアダプタではなく SDK の `.so`**。MapConductor のアダプタは 170〜360 KB しかない | MapLibre `.so` 46.3 MiB / OMM 30.8 MiB（4 ABI 合計）。アダプタ AAR は 168,518〜362,387 B |
| 3 | **Capability API は「宣言しているプロバイダ」でしか使えない**。MapLibre は 0/17、OMM は 8/17 | `capabilityStatus()` の既定は `Unknown`。`isKnownUnsupported()` は `Unsupported` のときだけ true |
| 4 | **最大の実務リスクは描画ではなくライフサイクル**。画面回転・プロセス復帰で状態が消える | #29 の時点のデモ画面はすべて `remember` のみ。`rememberSaveable` / `onSaveInstanceState` は未使用 |
| 5 | **オフラインとキャッシュ制御は 1.3.1 の公開 API では完結しない** | `mapViewHolder` は internal。MapLibre ambient 50MB / OMM 50 MiB が既定で、容量変更もリージョン取得も不可 |
| 6 | **地図画面の UI テストは Espresso では書けない**。UiAutomator + スクショ画素判定に寄せる必要がある | メインスレッドがアイドルにならず `AppNotIdleException`。プロバイダ × 5 ケースの計 10 本を UiAutomator で実行 |
| 7 | **Flutter からは「プロトコルを純粋 Kotlin に切り出す」のが正解**。描画は `PlatformView` のまま | 5 メソッドのプロトコルを JVM テスト 22 件で固定。Hybrid Composition 必須（SurfaceView 系） |
| 8 | **KMP 対応はまだ「素材はあるがライブラリ成果物がない」状態**。共有モデルのサンプルはアプリ側で実装できる | `core` は 432 クラス / 152 ソース。`android.*` import 25・`androidx.compose.*` import 31。KMP 用の metadata variant は 0（#35 で共有モデル 21 ケースを実装） |

# 検証の全体像

## 何をどこまで確かめたか

40 本の内訳は、次のように整理できます。

| カテゴリ | Issue | 本数 | 代表的な成果物 |
|---|---|---:|---|
| 導入・土台 | #1 | 1 | MapLibre で地図表示 → 2 プロバイダ切替、UI テスト 10 本 |
| 描画プリミティブ | #2〜#14 | 13 | マーカー / アイコン / ヒートマップ / GeoJSON / ラスター / カメラ / ドラッグ / 線 / 面 / 円 / 吹き出し / クラスタ / アニメーション |
| 表現・座標・外部データ | #15〜#18 | 4 | ダークスタイル / 投影 / 現在地 / OSRM ルート |
| アプリ組み立て | #19〜#24 | 6 | 検索シート / オフライン / 3D / 計測 / 防災 / フォトマップ |
| プロバイダ・品質 | #25〜#32 | 8 | プロバイダ比較 / 再コンポーズ / UDF / UI テスト / エッジケース / API 要望 / Google Maps / 他プロバイダ |
| 他プラットフォーム | #33〜#35 | 3 | Flutter PlatformView / Dart JNIgen / KMP 視点 |
| 画面設計・リリース | #36〜#39 | 4 | レスポンシブ / BOM 更新 / Compose Preview / アクセシビリティ |
| 総括 | #40 | 1 | 本記事 |

現時点のリポジトリには、**デモ画面 31 本（`*Screen.kt`）**、**ユニットテスト 28 クラス / 355 件**、**Instrumented Test 3 クラス**があります。

> 上記は本記事執筆時点の実測値です。その後 #41〜#45（Stack-chan / ESP32 / NMEA / LoRa）のデモを追加し、現在は `CatalogScreen` に **38 デモ**が登録されています。記事も全 45 本になっています。

```text
$ ANDROID_HOME=$HOME/Library/Android/sdk ./gradlew :app:testDebugUnitTest
BUILD SUCCESSFUL
355 tests / 0 failures / 0 errors / 0 skipped（28 クラス）

$ ANDROID_HOME=$HOME/Library/Android/sdk ./gradlew :app:assembleDebug
BUILD SUCCESSFUL
app-debug.apk: 98,929,103 B（94.3 MiB）
```

## 検証環境

| 項目 | バージョン |
|---|---|
| Android Studio | 2026.1 |
| AGP / Gradle | 9.4.1 / 9.6.0 |
| Kotlin | 2.4.10 |
| compileSdk / minSdk / targetSdk | 37 / 26 / 37 |
| MapConductor BOM | 1.3.1（#37 で 1.5.0 もスクラッチ検証） |
| MapLibre Android SDK | 13.4.1（BOM 経由の宣言は 13.3.1） |
| Open Mobile Maps（mapscore） | 4.0.0 |
| UiAutomator | 2.4.0 |
| 確認端末 | エミュレータ（Pixel 8 / API 37 / M4 Mac）、実機（Pixel 8a / Android 16） |

# 全 40 本インデックス

各記事の「主な結論・実測値」を 1 行にまとめました。`状態` 列は、本記事執筆時点で記事ファイルが存在するかを示します。

:::note info
#35・#38・#39 も、本記事の執筆中に main へマージされました。インデックスの数値は各記事の実測値を引用しています。全 45 本の記事が `article/` 配下に揃っています（#41〜#45 はハードウェア連携編）。
:::

## 導入・土台（#1）

| # | テーマ | 主な結論・実測値 | 記事 | 状態 |
|---|---|---|---|---|
| 1 | カタログ化と最初の地図 | MapLibre で地図 → マーカー → 図形 → OMM 切替。UI テスト 10 本。OMM は OpenGL ES 3.2 必須で Mac エミュレータでは真っ白 | `qiita-draft.md` | 既刊 |

## 描画プリミティブ（#2〜#14）

| # | テーマ | 主な結論・実測値 | 記事 | 状態 |
|---|---|---|---|---|
| 2 | 大量マーカー | 100 / 500 / 1,000 件。`Markers(states)` は 1 effect にまとめる。1.3.1 に進捗コールバックは無い。`MarkerState.id` 省略時の自動採番は同位置で衝突しうる | `issue-2-bulk-markers.md` | 既刊 |
| 3 | カスタムアイコン | core 4 種 + icons 5 種。`CircleIcon` のアンカーは左中央 `(0, 0.5)`。アイコンは最終的に Bitmap、プロパティのハッシュでキャッシュ | `issue-3-custom-icons.md` | 既刊 |
| 4 | ヒートマップ | 330 点の疑似データ。半径 12 / 20 / 35 / 50px。`trackPointUpdates` の既定は false。`HeatmapPoint` は `HeatmapOverlay` の内側で呼ぶ | `issue-4-heatmap.md` | 既刊 |
| 5 | GeoJSON | 13 フィーチャー。`parseStream()` は FeatureCollection 専用。タップは `processClick()` の手動転送 | `issue-5-geojson.md` | 既刊 |
| 6 | RasterLayer / GroundImage | 地理院タイルは 256px、既定 `tileSize` は 512。`GroundImageState` に `visible` は無い | `issue-6-ground-raster.md` | 既刊 |
| 7 | カメラとイベント | `fitBounds` に duration が無い。`padding` は MapLibre=px、OMM=ビューポート比（上限 0.4）。イベント発火は非対称 | `issue-7-camera-events.md` | 既刊 |
| 8 | ドラッグと軌跡 | ドラッグ開始は長押し。軌跡には State 版 `Polyline` が必須（パラメータ版は毎回新規 State） | `issue-8-drag-and-track.md` | 既刊 |
| 9 | Polyline 深掘り | `geodesic` の ON/OFF。タップは「最寄りセグメント」が勝ち、`zIndex` は描画順のみ。`clickable = true` は地図クリックを吸収 | `issue-9-polyline-advanced.md` | 既刊 |
| 10 | Polygon の穴 | 1.3.1 は `holes` 正式対応。穴の中タップは `onClick` 非発火。輪郭線は MapLibre が外周のみ、OMM は穴の縁にも描く | `issue-10-polygon-holes.md` | 既刊 |
| 11 | Circle ジオフェンス | 半径 200〜2,000m、10 スポット。`fillColor` 既定は白の半透明で明るい地図では見えない。`clickable = false` で地図クリックへ通す | `issue-11-circle-geofence.md` | 既刊 |
| 12 | InfoBubble | 複数同時表示は標準対応。内部 Map のキーが `marker.id` なので同一マーカーへの複数登録は潰し合う。枠は登録時固定 | `issue-12-infobubble.md` | 既刊 |
| 13 | クラスタリング | 200 スポット。自作グリッドは約 100 行。標準 `marker-clustering` は experimental。セルは端末ピクセル基準で境界が跳ぶ | `issue-13-clustering.md` | 既刊 |
| 14 | マーカーアニメーション | 標準は Drop / Bounce の 2 種のみ。既定は Drop 300ms / Bounce 2000ms。現在値は `getAnimation()` 関数 | `issue-14-animated-marker.md` | 既刊 |

## 表現・座標・外部データ（#15〜#18）

| # | テーマ | 主な結論・実測値 | 記事 | 状態 |
|---|---|---|---|---|
| 15 | ダークスタイル | MapLibre 9 プリセット / OMM 3 プリセットのどちらにもダーク系が無い。OMM のテンプレートは `{s}` を置換せず全タイル 404 | `issue-15-map-style-dark-mode.md` | 既刊 |
| 16 | 投影オーバーレイ | 投影は `MapViewState` 直下に無く `getMapViewHolder()` 経由。Holder は State でないため準備完了を検知できず、`withFrameNanos` で待つ | `issue-16-projection-overlay.md` | 既刊 |
| 17 | 現在地追従 | Fused + `LocationManager` フォールバック、権限ガイド、精度円、追従解除を自作。現在地レイヤーは無い | `issue-17-current-location.md` | 既刊 |
| 18 | OSRM ルーティング | 座標順は `lon,lat`。HTTP 200 でも `code != Ok` なら経路なし。失敗時は直線補間へフォールバック | `issue-18-osrm-routing.md` | 既刊 |

## アプリ組み立て（#19〜#24）

| # | テーマ | 主な結論・実測値 | 記事 | 状態 |
|---|---|---|---|---|
| 19 | スポット検索シート | 12 スポット。`BottomSheetScaffold` と地図の双方向連動は「選択状態を 1 つ」に集約すると素直に書ける | `issue-19-spot-search-sheet.md` | 既刊 |
| 20 | オフライン / キャッシュ | MapLibre は ambient 50MB（`filesDir`）、OMM は OkHttp 50 MiB（`cacheDir`）。どちらも容量変更 API は非公開。`LocalTileServer` はベースマップのキャッシュではない | `issue-20-offline-cache.md` | 既刊 |
| 21 | チルトとコンパス | チルト 0〜60° / ベアリング 0〜360°。3D 建物は MapLibre の fill-extrusion のみ。OMM のチルトは `Approximated` | `issue-21-tilt-compass.md` | 既刊 |
| 22 | 距離・面積計測 | ハバーサイン + 球面面積。東京ドーム換算まで自作。地球半径の定数が 6,371,000 / 6,371,008.8 / 6,378,137 m と 3 種類に散らばった | `issue-22-measure-tool.md` | 既刊 |
| 23 | 防災マップ | 4 カテゴリ・最寄り探索・徒歩 80m/分換算。同距離のタイブレークは暗黙になりやすい。ロジック 14 ケース | `issue-23-disaster-map.md` | 既刊 |
| 24 | フォトマップ | Exif の DMS は有理数。S/W は負の十進度。写真ピッカー利用。位置情報入り写真は共有前に Exif 除去 | `issue-24-photo-map.md` | 既刊 |

## プロバイダ・品質（#25〜#32）

| # | テーマ | 主な結論・実測値 | 記事 | 状態 |
|---|---|---|---|---|
| 25 | MapLibre vs OMM | AAR 196.48 MB vs 126.95 MB、`.so` 48.56 MB vs 32.34 MB（**−33.4%**）、Capability 0/17 vs 8/17。比較ロジック 9 ケース | `issue-25-provider-comparison.md` | 既刊 |
| 26 | 再コンポーズ最適化 | カメラを読む場所で範囲が決まる。`remember` / `derivedStateOf` / リーフ分離。18 ケース | `issue-26-recomposition-opt.md` | 既刊 |
| 27 | ViewModel + UDF | `MapViewState` を ViewModel に入れない。状態は `StateFlow`、カメラ操作は `SharedFlow` の Effect。12 ケース（当時全 188 件） | `issue-27-viewmodel-udf.md` | 既刊 |
| 28 | UI テスト / スクショ回帰 | Espresso はアイドルにならず不成立。UiAutomator 4 シナリオ + ヘルパー 16 ケース（当時全 192 件）。Instrumented は未実行 | `issue-28-ui-tests.md` | 既刊 |
| 29 | エッジケース 41 件 | 本家報告候補 9 件 / アプリ側回避 32 件。連続切替 5・10 回、最大 860 オーバーレイ、ヒープ表示、±180° / ±85.05°。15 ケース（当時全 191 件） | `issue-29-edge-cases-bugs.md` | 既刊 |
| 30 | API ギャップ Top 10 | 25 ユースケースから P0 4 件・P1 4 件・P2 2 件。全 25 画面がプロバイダ切替の定型を手書き | `issue-30-feature-requests.md` | 既刊 |
| 31 | Google Maps 追加 | Google 側 AAR 合計 567,831 B・`.so` 0。キー未設定でも落ちないフォールバック。15 ケース | `issue-31-google-maps-provider.md` | 既刊 |
| 32 | Mapbox / HERE / ArcGIS / Longdo | 7 プロバイダの依存・認証・料金・移行コスト。コード差分はどれも 6 行。移行モデル 4.4〜9.9 h / 画面。HERE だけ SDK が `compileOnly` | `issue-32-other-providers-comparison.md` | 既刊 |

## 他プラットフォーム（#33〜#35）

| # | テーマ | 主な結論・実測値 | 記事 | 状態 |
|---|---|---|---|---|
| 33 | Flutter PlatformView | コマンド 3 + イベント 2 の 5 メソッド。純粋ブリッジ 22 ケース。Hybrid Composition から始める。SurfaceView / スレッドマージ / `ComposeView.dispose` が要点 | `issue-33-flutter-platformview.md` | 既刊 |
| 34 | Dart Native（JNIgen） | ファサード 10 API・23 ケース。距離 12〜16ns、10 万座標 bounds 57µs、JSON 10,000 件は 1.6〜10ms。JSON をホットパスに置かない | `issue-34-dart-native-jnigen.md` | 既刊 |
| 35 | KMP 視点 | `core` は 432 クラス / 152 ソース。`android.*` import は 25 ソース、`androidx.compose.*` は 31 ソース。97 ファイル（64%）は直接 import なし。共有モデルサンプル 21 ケース | `issue-35-kmp-abstraction.md` | 既刊 |

## 画面設計・リリース（#36〜#39）

| # | テーマ | 主な結論・実測値 | 記事 | 状態 |
|---|---|---|---|---|
| 36 | レスポンシブ | 600dp / 840dp の Material 3 境界。リサイズで `MapView` を作り直さない。12 ケース（現在全 355 件） | `issue-36-responsive-layout.md` | 既刊 |
| 37 | BOM アップグレード | 1.3.1 → 1.5.0 でビルド・テスト 290 件は成功。ただし MapLibre 13.4.1 → 13.7.1、play-services-maps 20.0.0 → 20.1.0、debug APK +2.63 MB、`libtile_png_jni.so` が新規 | `issue-37-bom-upgrade-guide.md` | 既刊 |
| 38 | Compose Preview | `LocalInspectionMode` でネイティブ `MapView` を composition から外す `PreviewSafeMapContainer`。ライト / ダーク / タブレットの 3 プレビュー。11 ケース | `issue-38-compose-preview.md` | 既刊 |
| 39 | アクセシビリティ | 代替リスト + ライブリージョン + `contentDescription` / `stateDescription` + WCAG 2.1 コントラスト計算 + ピンチ不要の 6 ボタン。21 ケース | `issue-39-accessibility.md` | 既刊 |

## 総括（#40）

| # | テーマ | 主な結論・実測値 | 記事 | 状態 |
|---|---|---|---|---|
| 40 | 総まとめ | 本記事。40 本の横断分析、採用判断、プロバイダ選定、ハマりどころ Top 10 | `issue-40-grand-summary.md` | 本記事 |

# 数字で見る 40 本

## ビルドと APK

| 項目 | 値 | 出典 |
|---|---:|---|
| debug APK（2 プロバイダ） | 97,299,285 B / 92.79 MiB | #25 |
| debug APK（3 プロバイダ） | 97,761,924 B / 93.2 MiB | #31 |
| debug APK（現在・31 画面） | 98,929,103 B / 94.3 MiB | 本記事で再測 |
| release APK（1.3.1・R8 有効） | 93,160,546 B | #37 |
| APK 内 `.so`（4 ABI・2 プロバイダ） | 80,938,048 B / 77.19 MiB（APK の 83.2%） | #25 |
| `arm64-v8a` の `.so` 合計 | 21,246,072 B / 20.26 MiB | #25 |
| debug dex（非圧縮） | 約 36.8 MiB（APK 内では約 14.2 MiB） | #25 |

debug APK は Compose tooling と R8 無効化で膨らみます。サイズの議論は **release の絶対値**か、**`.so` の差分**で行うのが安全です。`.so` はリリースでも無圧縮（Stored）のまま残ります。

## プロバイダの依存サイズ

| 観点 | MapLibre 13.4.1 | OMM 4.0.0 | 差分 |
|---|---:|---:|---:|
| 依存 AAR/JAR 合計（zip） | 196,483,295 B / 187.4 MiB | 126,946,216 B / 121.1 MiB | OMM が 69,537,079 B 小さい |
| ネイティブ `.so`（4 ABI） | 48,562,844 B / 46.31 MiB | 32,337,812 B / 30.84 MiB | **−33.4%** |
| `arm64-v8a` | 12,742,752 B / 12.15 MiB | 8,493,224 B / 8.10 MiB | −33.3% |
| SDK の `classes.jar` | 765,031 B / 0.73 MiB | 929,268 B / 0.89 MiB | OMM が 0.16 MiB 大きい |

**AAR の zip サイズは APK サイズではありません。** MapLibre の AAR 196 MB の大半は `prefab/` の静的ライブラリで、APK に載るのは `jni/<abi>/*.so` だけです。この混同は採用判断を大きく誤らせます。

アダプタ単体はどれも小さく、170〜360 KB です。

| アダプタ | AAR サイズ | アダプタ | AAR サイズ |
|---|---:|---|---:|
| `for-openmobilemaps` | 168,518 B | `for-maplibre` | 250,360 B |
| `for-longdo` | 191,934 B | `for-mappls` | 258,278 B |
| `for-googlemaps` | 212,158 B | `for-mapbox` | 266,100 B |
| `for-tomtom` | 220,068 B | `for-arcgis` | 362,387 B |
| `for-maptiler` | 221,543 B | | |
| `for-here` | 238,916 B | | |

Google Maps はアダプタ + `play-services-maps` の 2 AAR で 567,831 B、**`.so` は 0 個**でした（#31）。

## Capability

`MapCapability` は 17 種、`MapCapabilityStatus` は `Supported` / `Approximated` / `Degraded` / `Unsupported` / `Unknown` の 5 種です。

| プロバイダ | 宣言数 | 代表的な宣言 |
|---|---:|---|
| MapLibre | **0 / 17** | 無し（全件 `Unknown`） |
| OMM | **8 / 17** | PolygonHoles / ClickPassthrough / MarkerDrag / ScreenProjectionSync = Supported、CameraTilt = Approximated、GestureScroll / Zoom / Tilt = Unsupported |
| Google Maps | 1 件 | ClickPassthrough = Degraded |
| Mapbox / HERE / ArcGIS | 0 件 | 無し |
| Longdo | 1 件 | ScreenProjectionSync = Degraded |

OMM の `Unsupported` は「スクロールできない」ではなく、**ジェスチャー単位の ON/OFF ができない**という意味です。宣言の理由文まで bytecode から読めます。

```text
GestureScroll / GestureZoom (Unsupported):
  the sdk exposes no per-gesture toggle; only the whole touch handler can be turned off
```

## テスト

現在のユニットテストは 28 クラス / 355 件です。クラス別の件数は次のとおりで、多い順に並べています。

| テストクラス | 件数 | テストクラス | 件数 |
|---|---:|---|---:|
| `MapConductorJniFacadeTest` | 23 | `UdfMapViewModelTest` | 12 |
| `FlutterMapBridgeTest` | 22 | `ResponsiveLayoutLogicTest` | 12 |
| `AccessibleMapLogicTest` | 21 | `MarkerClusteringTest` | 12 |
| `KmpSharedModelDemoTest` | 21 | `PreviewSafeMapLogicTest` | 11 |
| `RecompositionOptLogicTest` | 18 | `OtherProvidersMigrationTest` | 11 |
| `PhotoMapLogicTest` | 17 | `MeasureToolLogicTest` | 10 |
| `SpotSearchSheetTest` | 16 | `ProviderComparisonLogicTest` | 9 |
| `ScreenshotRegressionTest` | 16 | `MapStyleDarkModeTest` | 8 |
| `EdgeCaseStressLogicTest` | 15 | `PolygonHolesClassifyTest` | 8 |
| `ThreeProvidersLogicTest` | 15 | `CircleGeofenceTest` | 8 |
| `DisasterMapLogicTest` | 14 | `CurrentLocationLogicTest` | 7 |
| `TiltCompassTest` | 13 | `OfflineCacheLogicTest` | 7 |
| `OsrmRouteParserTest` | 13 | `InfoBubbleSelectionTest` | 6 |
| | | `AnimatedMarkerEasingTest` | 6 |
| | | `ProjectionOverlayTest` | 4 |
| | | **合計** | **355** |

テストの傾向として、**Android / Compose に依存しない純粋ロジックへ寄せた**ものばかりです。距離計算、境界値、状態遷移、プロトコルのバリデーション、料金計算。逆に、ネイティブ描画そのものは UiAutomator とスクショ画素判定でしか守れていません。

## マニフェスト（ここが実務で効く）

40 本の横断調査で、記事があまり触れていなかった重要な事実が AAR の Manifest から出てきました。**本記事と #35 で確認した実測**です。

| 由来 | 宣言 | 実務への影響 |
|---|---|---|
| `com.mapconductor:core:1.3.1` | `<uses-feature glEsVersion="0x00030000" required="true">` | GLES 3.0 非対応端末が Play の配信対象から外れる |
| `com.mapconductor:core:1.3.1` | `<application android:largeHeap="true">` | アプリ全体のヒープ上限が上がる。メモリ使用量の設計が変わる |
| `org.maplibre.gl:android-sdk:13.4.1` | Vulkan 1.0 必須、`INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` / `COARSE_LOCATION` / `FINE_LOCATION` | Vulkan 非対応端末が除外。**位置情報権限がライブラリからマージされる** |
| `io.openmobilemaps:mapscore:4.0.0` | `<uses-feature glEsVersion="0x00030002" required="true">` | **GLES 3.2 非対応端末が配信対象から外れる**（#1 のエミュレータ真っ白と同根） |
| 本アプリの merged manifest | `glEsVersion 0x00030002`、Vulkan 1.0 必須、`largeHeap="true"` | OMM を入れた時点で 3.2 必須になる |

「地図が出ない」の前に、**ストアで配信されない**可能性があるのは見落としやすいポイントです。MapLibre だけなら GLES 3.0 + Vulkan 1.0、OMM を足すと GLES 3.2 に上がります。

# 採用判断マトリクス

## 向くプロジェクト

| 条件 | なぜ向くか | 根拠 |
|---|---|---|
| 将来プロバイダを替える可能性がある | オーバーレイ定義が共通。移行の最小差分は 6 行 | #1 / #31 / #32 |
| 画面を Jetpack Compose で書いている | `Marker` / `Polygon` / `InfoBubble` が Composable。State も Compose 親和 | #2〜#14 |
| 日本向けで、API キーなしで試したい | `MapLibreDesign.OsmBrightJa` と地理院タイルがすぐ出る | #1 / #6 |
| 地図が「画面の主役」で、マーカー・図形・吹き出し中心 | 17 Capability の範囲でほぼ足りる | #2〜#14 |
| マルチプロバイダを要件にしたい（顧客ごとに切替） | 同一コードで MapLibre / OMM / Google を切替可能 | #25 / #31 |
| Flutter アプリに一部だけネイティブ地図を埋めたい | `ComposeView` + MethodChannel の境界設計が効く | #33 |

## 向かない・待つべきプロジェクト

| 条件 | 理由 | 代替 |
|---|---|---|
| 本格的なオフライン地図が主機能 | 1.3.1 はキャッシュ容量・リージョン取得・強制接続の公開 API が無い | MapLibre SDK 直利用、または Mapbox Offline |
| 3D 建物・斜め視点が必須 | OMM は 2D カメラの疑似再現。MapLibre でもスタイル依存 | MapLibre + fill-extrusion、または ArcGIS / Mapbox |
| ジェスチャー単位の細かい制御が必要 | OMM はタッチハンドラ全体の ON/OFF のみ | MapLibre の `UiSettings` |
| 大規模クラスタリングを本番品質で | 標準は experimental、自作は境界・アニメーションが弱い | 標準モジュール + 実機検証、またはサーバ側クラスタ |
| iOS も同じコードで出したい | 本記事の検証は Android のみ。iOS アダプタは別設計 | Flutter プラグイン、または iOS 側で別実装 |
| KMP の common UI に載せたい | `core` は Android AAR で、152 ソース中 31 が Compose を import。KMP variant が無い | モデルだけ共有し、UI はプラットフォーム別 |
| アクセシビリティが調達要件 | 地図キャンバスがアクセシビリティツリーに出ない。#39 の代替リスト + ライブリージョン方式で対応できるが、実機 TalkBack は未検証 | 代替リスト・操作ボタン・読み上げを別途設計 |
| APK を極限まで小さくしたい | `.so` だけで 30.8〜46.3 MiB（4 ABI） | ABI split / App Bundle、または Google Maps（`.so` 0） |

## 導入可否フロー

```mermaid
flowchart TD
    A[地図はアプリの主要機能か] -->|いいえ| B[WebView / 外部アプリ連携を検討]
    A -->|はい| C[オフラインが必須か]
    C -->|はい| D[MapConductor では完結しない。SDK 直利用を併用]
    C -->|いいえ| E[3D / 高度な表現が必須か]
    E -->|はい| F[MapLibre 固定 + Style JSON で設計]
    E -->|いいえ| G[プロバイダを替える可能性があるか]
    G -->|はい| H[MapConductor 採用。Provider 層を薄く保つ]
    G -->|いいえ| I[Google Maps か MapLibre 単体でも可]
    H --> J[GLES / Vulkan / 権限の配信条件を確認]
    F --> J
    I --> J
    J --> K[ライフサイクルとテスト戦略を先に決める]
```

## 採用時に見積もるコスト

| 項目 | 目安 | 種別 |
|---|---|---|
| 初期セットアップ（MapLibre・キーなし） | 半日以内。依存 4 行 + `INTERNET` | 実測（#1） |
| プロバイダ追加（コード差分） | 6 行 | 実測（#32） |
| プロバイダ追加（Gradle・認証・スタイル） | 4.4〜9.9 h / 画面 | **モデル**（#32） |
| 5 画面へ展開 | 10.0〜37.5 h | **モデル**（#32） |
| 画面回転・復帰対応 | 全画面。`rememberSaveable` + `key(generation)` + カメラ再適用 | 実測（#29） |
| UI テスト基盤 | UiAutomator + スクショ回帰。Espresso は不可 | 実測（#28） |

# プロバイダ選定ガイド

## 一覧

| プロバイダ | 認証 | スタイル指定 | ネイティブ `.so` | Capability 宣言 | 無料枠（2026-12 時点） |
|---|---|---|---|---|---:|
| **MapLibre** | 不要 | Style JSON URL | 46.3 MiB（4 ABI） | 0/17 | SDK 無料（タイル別途） |
| **Open Mobile Maps** | 不要 | ラスタータイル URL | 30.8 MiB（4 ABI） | 8/17 | SDK 無料（データ別途） |
| **Google Maps** | API キー 1 個 | `MAP_TYPE` 定数 | 0 | 1（Degraded） | Android Maps SDK は無制限無料 |
| **Mapbox** | アクセストークン 1 個 | style URI | あり（NDK 版） | 0 | 25,000 MAU / 月 |
| **HERE** | Key ID + Secret の 2 個 | `MapScheme` enum | あり（要 Artifactory 認証） | 0 | Map Image 30,000 / 月 など |
| **ArcGIS** | API キー 1 個（OAuth 可） | `BasemapStyle` enum | あり（3D） | 0 | ベースマップ 200 万タイル / 月 |
| Longdo | API キー + パッケージ登録 | レイヤ名（WebView） | なし | 1（Degraded） | 非商用 |
| MapTiler | API キー | style | あり | 0 | 100,000 req / 月 |
| TomTom | API キー | style | あり | 0 | タイル 50,000 / 日 |
| Mappls | 要問い合わせ | style | あり | 0 | トライアル |

## 選定フロー

```mermaid
flowchart TD
    A[APK サイズが最優先] -->|はい| O[Open Mobile Maps]
    A -->|いいえ| B[既存の Style JSON / ベクタータイル資産がある]
    B -->|はい| M[MapLibre]
    B -->|いいえ| C[Capability API で機能分岐したい]
    C -->|はい| O
    C -->|いいえ| D[ネイティブ 3D / チルトが重要]
    D -->|はい| M
    D -->|いいえ| E[Google の住所検索・ストリートビューが要件]
    E -->|はい| G[Google Maps]
    E -->|いいえ| F[オフライン制御が必要]
    F -->|はい| M
    F -->|いいえ| H[企業 GIS / 既存 ArcGIS 資産]
    H -->|はい| R[ArcGIS]
    H -->|いいえ| I[世界規模のルーティング・交通]
    I -->|はい| HE[HERE]
    I -->|いいえ| O
```

## プロバイダ別の現実

### MapLibre ― 表現力の基準点

- 強み: Style JSON をそのまま渡せる。ベクタータイル、レイヤー、フィルタ、フォント、スプライト、ネイティブ pitch。ジェスチャー個別制御もある
- 弱み: `.so` が 46.3 MiB（4 ABI）。Capability 0/17。AAR の Manifest が Vulkan 1.0 と位置情報権限を宣言する（アプリの Manifest にマージされる）
- 選ぶ条件: 既存スタイル資産、3D、細かいジェスチャー制御、オフラインを SDK 直利用で補う前提
- やめる条件: とにかく APK を軽くしたい、Capability で分岐したい

### Open Mobile Maps ― サイズと宣言のプロバイダ

- 強み: `.so` が 30.8 MiB で MapLibre より 33.4% 小さい。Capability を 8/17 宣言し、理由文まで持つ。疑似チルトを `Approximated` と正直に自己申告
- 弱み: ラスタータイル URL のみで Style JSON 不可。GLES 3.2 必須。Mac エミュレータでは地図も図形も真っ白（タップと吹き出しだけ動く）。`{s}` 未対応
- 選ぶ条件: APK サイズ優先、Capability で UI を出し分けたい、ラスターで足りる
- やめる条件: ベクター表現・3D・ジェスチャー制御が必須、GLES 3.2 非対応端末を切れない

### Google Maps ― 無料枠の逆転

- 強み: Android の Maps SDK は **Unlimited, Free**。`.so` が 0 で APK 増分は dex とリソースだけ（2 AAR で 567,831 B）。住所検索・ストリートビューなど周辺 API が強い
- 弱み: スタイルは `MAP_TYPE` 5 種で任意 JSON 不可。キー必須。Maps SDK 以外の SKU は従量課金
- 選ぶ条件: コスト最優先、日本語データ、Google の周辺 API が要件
- やめる条件: 完全な自社ブランドスタイル、独自レイヤが主役

### Mapbox ― MAU 課金に注意

- 強み: スタイル URI、豊富な表現、ナビ系
- 弱み: 25,000 MAU 超で課金。10 万 MAU なら **$300/月**（一次情報・2026-12）。MapLibre の Style JSON はそのまま使えない。Maven のダウンロードトークンが必要
- 選ぶ条件: デザイン自由度とエコシステム。B2B でユーザー数が読める
- やめる条件: MAU が読めない B2C

### HERE ― CI の壁

- 強み: 世界規模のルーティング・交通データ。スタイル 14 種
- 弱み: **SDK が `compileOnly`** で、依存解決に個人アカウントの Artifactory 認証が要る唯一のプロバイダ。`HereMapView` の projection 既定が **Globe** で、2D 画面では明示的に Mercator へ
- 選ぶ条件: HERE のデータが差別化になる
- やめる条件: CI に個人認証を置けない組織

### ArcGIS ― 3D と企業 GIS

- 強み: 3D Scene、Portal / OAuth、60 種のベースマップ、業界データ
- 弱み: 2D だけならオーバースペック。`ArcGISMapView`（3D）と `ArcGISMapView2D` の選択が必須。タイル課金（200 万 / 月、超過 $0.15 / 1,000）
- 選ぶ条件: 既存 ArcGIS 資産、企業 GIS 連携
- やめる条件: 軽量な 2D 表示だけ

## キー欠落時の挙動

移行で一番ハマるのがこれです。**クラッシュするプロバイダと、無言で白地図になるプロバイダが混在**します。

| プロバイダ | キー欠落時 | 症状 |
|---|---|---|
| Mapbox | `Exception` | 最初のコンポジションでクラッシュ |
| HERE | `Exception` | 同上 |
| ArcGIS | `false` を返してログ | クラッシュせず**地図が白いまま** |
| Longdo | `Log.w` のみ | 地図が読み込まれない |
| Google Maps | アダプタ側では何もしない | Google SDK 側でタイル取得失敗 |

Google は **ビルド時にキーを検証しません**。空文字でも APK はできます（#31 の merged manifest で確認）。だからこそ、実行時にキー状態を判定して `GoogleMapView` を組み立てない設計が必要でした。

```kotlin
internal enum class ApiKeyState(val label: String, val isUsable: Boolean) {
    PRESENT("設定済み", true),
    MISSING("未設定", false),
    UNRESOLVED_PLACEHOLDER("プレースホルダ未解決", false),
    PLACEHOLDER_VALUE("ダミー値", false),
    TOO_SHORT("形式が不正", false),
}
```

## カメラ仕様の差

プロバイダを切り替えると、同じ `MapCameraPosition` でも上限が違います。

| プロバイダ | zoom | tilt 上限 | 切替時の補正 |
|---|---:|---:|---|
| MapLibre | 0–22 | 60° | ほぼそのまま |
| Open Mobile Maps | 0–21 | 0° | チルトを 0 に落とし、方位は保持 |
| Google Maps | 0–21 | 67.5° | 67.5° を超えた分だけ補正 |

緯度は ±85.05112878°、方位は 0〜360° に正規化するのが安全です（#31 の 15 ケースで境界を固定）。

## 料金の比較（一次情報・2026-12-10）

| プロバイダ | 課金単位 | 無料枠 | 超過後 | 試算例 |
|---|---|---|---:|---:|
| Google Maps | 地図ロード | Android Maps SDK は無制限無料 | 他 SKU は従量 | 1,000 万 MAU でも Maps SDK は $0 |
| Mapbox | MAU | 25,000 | $4 / 1,000 MAU（初段） | 10 万 MAU → **$300 / 月** |
| ArcGIS | タイル | 2,000,000 | $0.15 / 1,000 | 300 万タイル → **$150 / 月** |
| HERE | トランザクション | Map Image 30,000 / 月 など | 契約次第 | 要見積 |
| MapTiler | リクエスト | 100,000 / 月 | Flex $30 / 月〜 | — |
| TomTom | リクエスト | タイル 50,000 / 日 | 従量 | — |

「ユーザー数で課金される Mapbox」と「描画量で課金される ArcGIS」は、同じ 10 万ユーザーでも請求が変わります。DAU が高く 1 セッションが短いアプリは Mapbox が不利、少数ヘビーユーザーなら ArcGIS が不利になり得ます。

# ハマりどころ＆回避策 Top 10

#29 で整理した 41 件（本家報告候補 9 件 / アプリ側回避 32 件）から、**採用判断と実装コストに効く順**に 10 件を選びました。

## 1. Capability の「未宣言」を「非対応」と読む

**症状**: MapLibre で `capabilityStatus()` が全件 `Unknown` になり、分岐が何も判定できない。

**原因**: `Unknown` は「宣言していない」であって「実装がない」ではありません。MapLibre は `PolygonHoles` も `ScreenProjectionSync` も実装済みですが、宣言がありません。`isKnownUnsupported()` は `Unsupported` のときだけ true です。

**回避**: Capability で分岐せず、戻り値・Controller・`UiSettings` で判定します。

```kotlin
val offset = holder.toScreenOffset(point)
if (offset != null) {
    // 投影できた（宣言ではなく結果で判断する）
}
```

## 2. OMM は GLES 3.2 必須。地図も図形も真っ白になる

**症状**: Mac のエミュレータで OMM に切り替えると、地図も図形も白。ただし**マーカーのタップと吹き出しは動く**。Logcat に `unsupported shader version`。

**原因**: MapScore のシェーダーが `#version 320 es`。Mac の ANGLE は 3.1 までしか名乗らず、`-gpu host` などでも 3.2 にならない。さらに AAR の Manifest が `glEsVersion 0x00030002 required=true` を宣言するため、配信対象にも影響します。

**回避**: OMM の確認は GLES 3.2 対応の実機で行う。エミュレータは最終手段として `exposeNonConformantExtensionsAndVersions` を有効化（ただし MapLibre の描画が崩れ、両立しない）。

```bash
emulator -avd Pixel_8 -gpu swiftshader_indirect -feature GuestAngle
adb shell setprop debug.angle.feature_overrides_enabled exposeNonConformantExtensionsAndVersions
adb shell setprop debug.angle.feature_overrides_disabled 'supportsBlend*'
```

## 3. 画面回転・プロセス復帰で状態が全部消える

**症状**: 回転するとカメラが東京駅に戻り、選択中のマーカー・フィルタ・負荷設定が消える。

**原因**: #29 の時点のデモ画面は状態をすべて `remember` で持ち、`rememberSaveable` も `onSaveInstanceState` も使っていませんでした。`MapViewState` 自体も再生成されます。

**回避**: 3 点セットで対応します。

1. 設定値は `rememberSaveable`（`MapCameraPosition` は `listSaver` で保存）
2. ネイティブ `MapView` は `key(generation)` で明示的に作り直す
3. 復元後に `moveCameraTo` でカメラを再適用する（`cameraPosition` は「適用済みの値」なので直後に読むと古いことがある）

```kotlin
var restoredCamera by rememberSaveable(stateSaver = CameraSaver) {
    mutableStateOf(INITIAL_CAMERA)
}
key(rotationGeneration) {
    MapScreen(restoredCamera = restoredCamera)
}
```

## 4. `clickable = true` が地図クリックを吸収する

**症状**: 装飾のポリラインを置いたら、地図のタップが効かなくなった。重ねた線の上をタップすると、意図と違う線が選ばれる。

**原因**: `clickable = true` の図形は `onClick` 未設定でも地図クリックを吸収します。当たり判定の優先順は種別固定（Circle → GroundImage → Polyline → Polygon）で、`zIndex` は**描画順にしか効きません**。重ねた Polyline は「最寄りセグメント」が勝ちます。ポリゴンの穴の中は `onClick` が発火しません。

**回避**: 装飾は `clickable = false`。正確なタップ座標が要るなら `onMapClick` と組み合わせる。穴の内外は自前の Point-in-Polygon で判定する。

## 5. `fitBounds` にアニメーションが無い。`padding` の意味がプロバイダで違う

**症状**: ルート表示で「ふわっと寄る」ができない。同じ `padding = 48` なのに、MapLibre と OMM で余白が揃わない。

**原因**: `fitBounds(bounds, padding: Int)` に duration が無い。MapLibre は px、OMM はビューポート比へ変換し、上限 0.4 で頭打ちです。

**回避**: アニメーションは目標ズームを自前計算して `moveCameraTo(durationMillis = 800)`。余白はプロバイダ別に換算するか、`padding` を小さめの共通値にして UI 側で吸収します。

## 6. オフライン / キャッシュ制御に公開 API が無い

**症状**: 「キャッシュしてあるつもり」で機内モードにしたら、未閲覧エリアが真っ白。容量も変えられない。

**原因**: `MapViewState` から生の `MapLibreMap` に届かず（`mapViewHolder` は internal）、`OfflineManager` / ambient cache を呼べません。OMM は `DataLoader` の OkHttp 50 MiB が内部固定。`LocalTileServer` はベースマップのキャッシュではありません。

**回避**: 1.3.1 では MapLibre SDK を直利用する別画面を作る。MapConductor 側は「表示してキャッシュを温める」までと割り切る。既定値は MapLibre ambient 50MB / `filesDir`、OMM 50 MiB / `cacheDir`。

## 7. InfoBubble は同じマーカーに 2 つ付けられない

**症状**: 同じマーカーに通常の吹き出しとカスタム吹き出しを出すと、片方を閉じたときにもう片方も消える。枠の色を変えても反映されない。

**原因**: 内部の `MutableMap<String, InfoBubbleEntry>` が `marker.id` キーで上書きします。枠パラメータ（色・角丸・縁幅）と `icon` は登録時固定で、ライブ追従するのは `position` だけ。サイズは `onGloballyPositioned` のため 1 フレーム遅れます。

**回避**: 1 マーカー 1 吹き出しを排他にする。枠を変えるときは閉じて開き直す。複数出したい場合は別マーカーにする。

## 8. 地図画面は Espresso でテストできない

**症状**: `IdlingResource` がタイムアウトし、`AppNotIdleException`。`onView(withText(...))` も引けない。マーカーを座標どおりタップしても当たらない。

**原因**: 地図 SDK がメインスレッドで描画ループを回し続け、Espresso の「暇な瞬間」が来ません。Compose の `Text` は View 階層に存在しません。マーカーの当たり判定はアイコンの矩形で、既定アイコンは下端中央が座標なので、座標の少し上（12dp 程度）をタップする必要があります。図形は描画レイヤーに直接描かれ、UiAutomator から見えません。

**回避**: UiAutomator に寄せ、図形はスクショの画素色で判定する（多数決にするとラベルの重なりに強い）。プロバイダ切替は画面上のボタンで行い、JUnit の `Parameterized` で回す。

```kotlin
// マーカーは「アイコンの矩形」で判定される。既定アイコンは下端中央が座標。
val offsetPx = with(density) { 12.dp.toPx() }
device.click(centerX, centerY - offsetPx)
```

## 9. プロバイダ切替でカメラが初期位置に戻る

**症状**: 地図を動かしてから OMM に切り替えると、東京駅に戻る。

**原因**: カメラは State ごとに別。切替時にコピーしないと初期値のままです。全 25 画面が同じ定型を手書きしており、書き忘れが起きやすい構造でした。

**回避**: 切替先へ `moveCameraTo` する。さらにプロバイダ上限（zoom / tilt）で clamp する。

```kotlin
LaunchedEffect(activeProvider) {
    when (activeProvider) {
        MAPLIBRE -> mapLibreState.moveCameraTo(clamped)
        OPEN_MOBILE_MAPS -> openMobileMapsState.moveCameraTo(clamped)
        GOOGLE_MAPS -> googleMapsState.moveCameraTo(clamped)
    }
}
```

## 10. ビルドと依存の落とし穴

| 症状 | 原因 | 回避 |
|---|---|---|
| `Expecting '(' to open a loop range` | Version Catalog のエイリアスに `for` を入れた（`libs.mapconductor.for.maplibre`） | `mapconductor-maplibre` にする（`for` は Kotlin 予約語） |
| 指定した MapLibre と違うバージョンが使われる | `for-maplibre` の POM が 13.3.1 を要求。競合解決で高い方が選ばれる | 実解決バージョンを `dependencies` で確認 |
| BOM を上げたら無関係な SDK も上がった | BOM は `com.mapconductor:*` しか固定しない | 1.5.0 で MapLibre 13.7.1 / play-services 20.1.0 / APK +2.63 MB / `libtile_png_jni.so` 新規を確認 |
| OkHttp が 4.12.0 → 5.3.2 に上がる | `for-googlemaps` の runtime 依存 | 通信があるアプリは回帰確認 |
| `Conflicting declarations` でビルドが落ちる | 同一パッケージのトップレベル定数が重複（`EARTH_RADIUS_METERS` など） | 画面ごとに接頭辞を付ける。作業前に `git pull` |

## 番外（Top 10 の外）

| 症状 | 回避 |
|---|---|
| OMM で `{s}` を含むタイル URL が全 404 | `a.tile...` のように固定サブドメインにする |
| ヒートマップの点を書き換えても反映されない | `trackPointUpdates = true` かリスト差し替え |
| アニメーションがプロバイダ切替のたびに再落下 | `animation =` を付けず、`LaunchedEffect` から一度だけ `animate()` |
| `marker.animation` がコンパイルエラー | `getAnimation()` を使う |
| `CircleState.fillColor` の既定が白半透明で見えない | 塗り色・alpha・線幅を明示 |
| 地理院タイルがぼやける / 欠ける | `tileSize = 256` を明示（既定 512） |
| 吹き出しが画面外に出ると描画されない | カメラを戻す。座標直接版のカスタム吹き出しは無い |
| `@Preview` で地図が落ちる / 真っ白 | `LocalInspectionMode.current` が true のときネイティブ `MapView` を composition しない（#38） |
| TalkBack でマーカーを個別に選べない | 地図の外に代替リスト + `liveRegion` + ピンチ不要の操作ボタン（#39） |
| Longdo で `onMapLongClick` が来ない | 未使用（`@Suppress`）。UI から外す |
| HERE の既定 projection が Globe | 2D 画面では `projection = MapProjection.Mercator` を明示 |

## 回避策チートシート

| やりたいこと | 1.3.1 での正解 |
|---|---|
| Capability で分岐 | しない。実装クラス・戻り値・`UiSettings` で判定 |
| 吹き出しの投影可否 | `toScreenOffset()` が null かで判定 |
| 穴の中のタップ | 地図クリック側で Point-in-Polygon |
| 線・面のタップを透過 | `clickable = false` |
| 重ねた線の当たり判定 | 最寄りセグメントが勝つ。必要ならタップ側で制御 |
| 切替後のカメラ | 切替先 State へ `moveCameraTo` |
| 回転後の復元 | `rememberSaveable` + `key(generation)` + カメラ再適用 |
| オフライン制御 | MapConductor では不可。SDK 直利用の別画面 |
| OMM のタイル URL | `{s}` / `{r}` を残さず固定サブドメイン |
| ヒートマップの点更新 | リスト差し替え or `trackPointUpdates = true` |
| 連続切替の検証 | 5 回 / 10 回を 300ms 間隔、ヒープとカメラを同時に見る |

# Dart / Flutter 連携

## 結論：境界を設計する

Flutter から Android の地図を出す方法は 3 つありますが、本リポジトリで実装・テストまで到達したのは「`ComposeView` を `PlatformView` として埋め、`MethodChannel` で操作する」方式です。

要点は、**プロトコルと状態遷移を Flutter エンジンに依存しない純粋 Kotlin に切り出す**こと。これで Dart ↔ Android のメッセージ往復を JVM テストで守れます（22 ケース）。

| 方向 | メソッド | 引数 |
|---|---|---|
| Dart → Android | `moveCamera` | lat / lon / zoom? / bearing? / tilt? / durationMillis? |
| Dart → Android | `setMarkers` | `markers: [{id, latitude, longitude, title?}]`（全置き換え） |
| Dart → Android | `switchProvider` | `"maplibre"` / `"openMobileMaps"` |
| Android → Dart | `onMarkerClick` | markerId / lat / lon |
| Android → Dart | `onCameraIdle` | lat / lon / zoom / bearing / tilt |

設計上の約束は 4 つです。

1. 数値は `Number` として読む（Dart の `int` は `Integer` / `Long` で届く。文字列の数字は拒否）
2. バリデーションはブリッジ側で完結（緯度 ±90、経度 ±180、zoom 0–22、`durationMillis >= 0`）
3. `setMarkers` は全置き換え（差分計算を Dart に押し付けない）
4. `onCameraIdle` は「最後に確認できたカメラ」として冪等に上書き（発火回数に依存しない）

## PlatformView の方式選択

| 方式 | 強み | 弱み | 地図での判断 |
|---|---|---|---|
| テクスチャ方式（既定 `AndroidView`） | Flutter の性能が良い。変換・クリップが効く | 高速スクロールでジャンク。`SurfaceView` のアクセシビリティが失われる | 地図では避ける |
| Hybrid Composition（`PlatformViewLink` + `AndroidViewSurface`） | ネイティブ再現度が高い。`SurfaceView` 対応 | ラスタスレッドとプラットフォームスレッドが合流し FPS が落ちる | **ここから始める** |
| HCPP（実験的） | 再現度と性能の両立 | Android 34+ / Vulkan / Impeller が必要 | 対応端末が揃ったら検討 |

MapLibre は `GLSurfaceView`、OMM は `SurfaceView` 系なので、テクスチャ方式では「地図が真っ黒」「Flutter のカードが地図に重ならない」が起きます。

`ComposeView` 固有の注意は 3 つです。

- `dispose()` で `disposeComposition()` を必ず呼ぶ（呼ばないとネイティブリソースが残る）
- 破棄戦略は `DisposeOnDetachedFromWindow`（既定は Activity のライフサイクルに紐づく）
- コンテキストは Activity のものを使う（`applicationContext` だと `ComponentActivity` 前提が壊れる）

## JNIgen / dart:ffi の使いどころ

`MethodChannel` は「1 回が遅い」のではなく「回数に比例して効く」コストです。数値の往復が多い処理は JNIgen の方が向きます。

ファサードは境界に出す型を `String` / `Double` / `Int` / `Boolean` / `DoubleArray` だけに絞り、nullable は NaN、構造化データは JSON にしました（23 ケース）。JVM 上の参考値は次のとおりです。

| 処理 | 中央値 | 補足 |
|---|---:|---|
| `distanceMeters` 1 回 | 約 12–16 ns | 100 万回ループ |
| `boundsOf`（4 座標） | 約 19–48 ns | 配列確保込み |
| `boundsOf`（10 万座標） | 約 57 µs（p95 142 µs） | 1 回の JNI 呼び出し |
| `pathLengthMeters`（1,000 座標） | 約 8.9 µs | 999 区間 |
| `gridCoordinates` 100×100 | 約 6.6 µs | 10,000 点 |
| `markersJson`（10,000 座標） | 約 1.6 ms | 文字列生成が支配 |
| `coordinatesFromJson`（10,000 座標） | 約 10 ms | 正規表現パースが支配 |

**数値の境界は安く、JSON は高い。** JSON は起動時設定・デバッグ・低頻度の受け渡しに限定し、ホットパスは `DoubleArray` にします。

JNIgen のチェックリストは次の 5 つです。

- `object` + `@JvmStatic`（静的バインディングを出す）
- デフォルト引数を使わない（`foo$default` になり JNI に向かない）
- `suspend` / `Flow` を境界に出さない（`Continuation` が漏れる）
- value class / inline class を境界に出さない（型が消え、メソッド名にハッシュが付く）
- リリースビルド用に `@Keep` を付ける（難読化で `ClassNotFoundException`）

## 分担の目安

| レイヤ | 担当 | 技術 |
|---|---|---|
| 画面遷移・一覧・検索条件 | Flutter | Dart |
| 高頻度の数値計算・モデル変換 | Dart ⇄ Android | JNIgen / FFI |
| 低頻度のコマンド・イベント購読 | Dart ⇄ Android | MethodChannel / Pigeon / EventChannel |
| 地図描画・カメラ・ジェスチャー | Android | Compose + MapConductor（PlatformView） |

「JNIgen にすれば PlatformView が不要になる」は誤解です。JNIgen が置き換えるのは**チャネルの内側の計算**で、View の埋め込みではありません。

# KMP の展望

## 現状の計測

#35 で `core:1.3.1` と `compose:1.3.1` の AAR / sources jar を静的解析した結果です。

| モジュール | class ファイル | `.kt` ソース | `android.*` import | `java.*` import | `androidx.compose.*` import |
|---|---:|---:|---:|---:|---:|
| `core` | 432 | 152 | 25 | 26 | 31 |
| `compose` | 66 | 23 | 6 | 6 | 23 |

`core` の 152 ファイルのうち **97 ファイル（約 64%）は `android.*` / `java.*` / `androidx.compose.*` を直接 import していません**。ただし「直接 import がない = そのまま `commonMain` でコンパイルできる」ではありません。参照先の型が Android 依存だったり、`java.util.concurrent` を間接的に使っていたりします。

成果物は AAR のみで、KMP の `klib` や `*-metadata` は公開されていません。`core` の Manifest は GLES 3.0 必須と `largeHeap="true"` を持ちます。

## 依存境界は 4 層

| 層 | 代表的な型 | KMP への距離 | 主なブロッカー |
|---|---|---|---|
| 値オブジェクト・数理 | `GeoPoint` / `GeoRectBounds` / `MapCameraPosition` / `spherical` / `geometry` / `zoom` | **近い**。ほぼ純粋 Kotlin | `java.io.Serializable`、一部の `Offset` / `Dp` |
| 状態モデル | `MarkerState` / `MapViewState` / `*State` | **近いが要改造** | Compose Runtime の `MutableState`、`extra: Serializable` |
| 描画・アイコン | `MarkerIconInterface` / `ColorDefaultIcon` / `MarkerTileRenderer` | **遠い** | `android.graphics.Bitmap` / `Canvas` / `Typeface` / `Drawable` |
| 画面ホスト | `MapViewBase` / `BaseMapViewSaver` / 各プロバイダ | **プラットフォーム固有** | `AndroidView` / `Context` / `Bundle` / 各 SDK の View |

パッケージ別に見ると、切れ目はもっとはっきりします。

| パッケージ | ファイル数 | Android | JVM | Compose | 評価 |
|---|---:|---:|---:|---:|---|
| `core.features` | 2 | 0 | 2 | 0 | `Serializable` を外せば共有可 |
| `core.spherical` | 14 | 0 | 0 | 1 | ほぼ純粋。`Offset` 1 箇所のみ要注意 |
| `core.geometry` | 4 | 0 | 0 | 0 | **そのまま共有候補** |
| `core.zoom` | 2 | 0 | 0 | 0 | **そのまま共有候補** |
| `core.projection` | 5 | 0 | 0 | 4 | 数理は共有可。`Offset` が API に露出 |
| `core.map` | 17 | 4 | 3 | 6 | カメラは共有可。View ホストは不可 |
| `core.marker` | 32 | 12 | 3 | 10 | 状態は共有可。アイコンが Android 固定 |
| `core.geocell` | 4 | 0 | 2 | 2 | 数理は共有可。`java.util` 依存 |
| `settings` | 1 | 0 | 0 | 1 | `Dp` が API に露出 |

### 3 つの決定的な事実

1. **`GeoPoint` は `java.io.Serializable` のためだけに JVM 扱い**。`GeoPointInterface` 自体は純粋です。`Serializable` を外し、`altitude` の null 許容を揃えるだけで大きく前進します
2. **`MarkerState` は状態と描画が同じファイル**。`MarkerState` 本体は `Bitmap` を使いませんが、同じ `Marker.kt` に `BitmapIcon(bitmap: Bitmap, ...)` が定義されています。「状態は共有、アイコンはプラットフォーム」と分ける必要があります
3. **`compose` は Compose Multiplatform 対応ではありません**。`MapViewBase` の型引数が `ActualMapView : View` で Android 固定。`compose` 23 ファイルはすべて Compose を import し、6 ファイルが `android.*`（`MapViewBase` の `AndroidView`、`BaseMapViewSaver` の `Bundle`、`MarkerAnimationLayer` の `Interpolator` など）を使います

プロバイダ AAR もすべて Android です（`for-maplibre` 117 クラス、`for-googlemaps` 116、`for-openmobilemaps` 75、`icons` 15、`geojson` 61）。ここを common に移すのではなく、**インターフェースを common、実装を各 source set** に置くのが自然です。

## KMP 化のロードマップ

#35 が示した段階を、採用判断に必要な順に圧縮します。

| Phase | やること | 現実性 |
|---|---|---|
| 0 | アプリ側で共有モデル（`KmpCamera` / `KmpMarker` / アダプタ）を分離する | **今日できる**。#35 で 21 ケース実装済み |
| 1 | `core` を `core-model` と `core-android` に割る | `features` / `geometry` / `spherical` / `zoom` が候補 |
| 2 | 状態層を Compose Multiplatform の Runtime に寄せる | `MapViewState` は `android.*` 非依存なので可能性あり |
| 3 | `MapViewBase` を `expect` / `actual` に分ける | `ActualMapView : View` の除去が前提 |
| 4 | プロバイダをプラットフォーム別に実装する | iOS アダプタの新規実装 |
| 5 | テストを `commonTest` / `androidUnitTest` に分ける | `MapDriverConformance` は JUnit 非依存で再利用可 |

```kotlin
// Phase 0: アプリ側の共有モデル（#35 のサンプル）
data class KmpCamera(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val bearing: Double,
    val tilt: Double,
)

fun KmpCamera.toMapCameraPosition(): MapCameraPosition = MapCameraPosition(
    position = GeoPoint(latitude, longitude),
    zoom = zoom,
    bearing = normalizeBearing(bearing),
    tilt = tilt.coerceIn(0.0, 60.0),
)

fun MapCameraPosition.toKmpCamera(): KmpCamera = KmpCamera(
    latitude = position.latitude,
    longitude = position.longitude,
    zoom = zoom,
    bearing = bearing,
    tilt = tilt,
)
```

## 今日できること

KMP 対応を待たずに、**共有コードに置いてよいもの**はあります。

- 座標・距離・面積・bounds・内外判定（#22 / #34 / #35 が実証）
- 検索条件・フィルタ・並び順などのドメインロジック
- `MapViewState` を持たない ViewModel（#27 の判断と同型）
- プロトコル（#33 の 5 メソッド）と JSON スキーマ
- カメラの値オブジェクトと正規化（#35 の `KmpCamera`）

逆に、共有コードに置いてはいけないものは `MapViewState`・`MarkerState`・`InfoBubble`・アイコン・`Dp` です。これらは Compose とネイティブ View のライフサイクル、または Android の描画型に密結合しています。

### 共有モデルで踏んだ 2 つの罠（#35）

- **`MapCameraPosition` の `equals` は `Any.equals` ではない**。`assertEquals(expected, actual)` が参照比較になり得るため、フィールドごとに比較するか `equals(MapCameraPositionInterface)` を明示します
- **`GeoPoint.altitude` は interface では nullable、実装では非 null**。`altitude = null` を返す実装を `GeoPoint` に変換すると `0.0` になります。`Double?` を維持するならアダプタのテストで固定します

## 期待

MapConductor 1.5.0 は 1.3.1 とソース互換でビルドが通りましたが、KMP の metadata variant はまだありません。今後期待したいのは次の順です。

1. `core-model` の KMP 公開（`features` / `geometry` / `spherical` / `zoom` だけでよい）
2. `MapViewState` の `expect` / `actual` 化と `isMapReady` の State 化（#30 Top 3 と同一）
3. iOS アダプタ（MapLibre / MapKit）
4. Compose Multiplatform の `MapView` 実装

「Android の Compose ラッパー」から「KMP の地図抽象」へ進むには、**状態と View、状態とアイコンの分離**が先決です。Capability の未宣言（#30 Top 1）と投影 API の置き場所（Top 3）は、KMP 化しても同じ問題として残ります。

# 今後の MapConductor への期待

#30 で 25 ユースケースから抽出した Top 10 を、採用判断に効く順に要約します。

## P0（これが無いと採用判断が変わる）

| 順位 | 要望 | 現状 | 採用への影響 |
|---:|---|---|---|
| 1 | Capability 宣言を実装と一致させる | MapLibre 0/17 | 分岐コードが書けない。プロバイダ名で分岐するしかない |
| 2 | `fitBounds` の duration と padding 意味の統一 | 即時のみ、px / 比率 | 全画面のカメラコードにマジックナンバーが残る |
| 3 | 投影 API を `MapViewState` 直下へ + 地図準備完了を State 化 | Holder 経由、State でない | オーバーレイ同期のたびに `withFrameNanos` ループ |
| 4 | タイルキャッシュ / オフラインの抽象 API | 公開 API なし | オフライン要件があると採用不可 |

## P1（ほぼ全画面で毎回書く定型）

| 順位 | 要望 | 現状 |
|---:|---|---|
| 5 | ダーク系スタイル標準搭載 + `{s}` 展開 | ダーク 0 件、`{s}` 404 |
| 6 | クリック配送の統一（自動登録・生タップ位置・穴の分類） | `processClick()` 手動、`event.clicked` は最近点 |
| 7 | プロバイダ切替の統一コンポーネント + Preview 用 Fake State | 25 画面が手書き、Preview 用の標準コンポーネントは無い（#38 でアプリ側ラッパーを実装） |
| 8 | インライン版と State 版の API パリティ | `clickable` 無し、既定値が違う |

## P2（自作可能だが全員が同じ自作を繰り返す）

| 順位 | 要望 | 現状 |
|---:|---|---|
| 9 | `CircleIcon` のラベル対応とアンカー見直し | ラベル無し、アンカーが左中央 |
| 10 | ジオメトリ計算ユーティリティの core 公開 | ハバーサインが 7 ファイルに重複、地球半径が 3 種 |

1.5.0 のスクラッチ検証では、**ビルドとテストが通ることまで**しか確認していません。上記の API ギャップが解消されたかは未確認です。BOM を上げる前に、`Capability` の宣言数と `fitBounds` のシグネチャを必ず確認してください。

# 実務導入チェックリスト

## 採用前

- [ ] プロバイダを 1 つに固定できるか。固定できるなら MapConductor は「保険」として価値がある
- [ ] オフラインが必須要件か。必須なら 1.3.1 では完結しない
- [ ] 3D / チルト / ジェスチャー個別制御が必須か。必須なら MapLibre 固定
- [ ] 配信対象端末の GLES / Vulkan を確認したか（core 3.0、OMM 3.2、MapLibre Vulkan 1.0）
- [ ] 位置情報権限が MapLibre からマージされることを許容できるか
- [ ] APK 増分を `.so` の差分で見積もったか（AAR の zip サイズではない）
- [ ] 料金の課金単位（MAU / タイル / トランザクション）で試算したか
- [ ] HERE を使う場合、CI に Artifactory 認証を置けるか
- [ ] ライセンス（BSD-2 / MPL-2.0 / 各社規約）を確認したか

## 実装中

- [ ] オーバーレイ定義をプロバイダ非依存の `mapContent` に切り出したか
- [ ] プロバイダ切替時のカメラ引き継ぎと上限 clamp を入れたか
- [ ] 状態を `rememberSaveable` に移し、`key(generation)` で MapView を作り直したか
- [ ] 装飾図形を `clickable = false` にしたか
- [ ] `fitBounds` の余白をプロバイダ別に換算したか
- [ ] 吹き出しを 1 マーカー 1 つに排他したか
- [ ] Capability ではなく戻り値で分岐したか
- [ ] OMM のタイル URL に `{s}` を残していないか
- [ ] MapView を ViewModel に入れていないか
- [ ] カメラを読む場所をリーフに閉じ込めたか（再コンポーズ）

## リリース前

- [ ] 実機で MapLibre / OMM / Google の 3 プロバイダを起動確認したか（OMM は GLES 3.2 端末）
- [ ] 画面回転・プロセス復帰・連続切替 5 回で状態とヒープを確認したか
- [ ] UiAutomator のスモーク（起動 → 一覧 → デモ → プロバイダ切替 → スクショ）を通したか
- [ ] 図形の描画をスクショの画素色で確認したか
- [ ] Google のキー未設定時にクラッシュせずフォールバックするか
- [ ] キーが `local.properties` / CI シークレットにあり、リポジトリに入っていないか
- [ ] BOM 更新時に外部 SDK の差分（MapLibre / play-services）をレビューしたか
- [ ] `assembleRelease` と R8 有効で JNI の `@Keep` が効いているか（JNIgen を使う場合）
- [ ] 地図以外の代替 UI（一覧・テキスト）で情報に到達できるか（アクセシビリティ）

# まとめ

- **MapConductor の価値は「プロバイダ差し替えの保険」**です。オーバーレイ定義は共通で、移行のコード差分は 6 行。ただしスタイル・認証・課金・表現力・サイズはプロバイダごとに大きく違います
- **サイズは OMM、表現力は MapLibre、コストは Google**。`.so` は 46.3 MiB vs 30.8 MiB（−33.4%）、Google は `.so` 0。AAR の zip サイズを APK 増分と誤読しないこと
- **Capability は OMM しか宣言していない**（0/17 vs 8/17）。`Unknown` を非対応と読み替えると、動く機能が消えます
- **一番の実務リスクはライフサイクルとテスト**。画面回転で状態が消え、Espresso は使えず、マーカーの当たり判定はアイコン矩形。`rememberSaveable` + `key(generation)` + UiAutomator + 画素判定が現実解です
- **Flutter は境界設計、KMP はまだ素材の段階**。プロトコルを純粋 Kotlin に切り出せば JVM で守れます。KMP は `core` の Android / Compose 依存をほどく作業が先です
- **40 本やって一番変わったのは「地図ライブラリの評価軸」**でした。API の見た目ではなく、`.so` のバイト数、Capability の宣言、Manifest の `uses-feature`、そして画面回転で何が残るか。この 4 つで、採用判断の説得力が大きく変わります

# 参考リンク

- リポジトリ: https://github.com/saitojo1106/mapconductor-prc
- MapConductor（GitHub 組織）: https://github.com/MapConductor
- MapConductor 日本語ドキュメント: https://mapconductor.com/ja/get-started/
- MapConductor セットアップ（Android）: https://mapconductor.com/setup/android/
- MapLibre Native: https://github.com/maplibre/maplibre-native
- Open Mobile Maps: https://github.com/openmobilemaps/maps-core
- Flutter Platform Views: https://docs.flutter.dev/platform-integration/platform-views
- dart-lang/native（jnigen）: https://github.com/dart-lang/native/tree/main/pkgs/jnigen
- Google Maps Platform 料金: https://mapsplatform.google.com/pricing/
- Mapbox Pricing: https://www.mapbox.com/pricing
- HERE Base Plan: https://www.here.com/get-started/pricing
- ArcGIS Location Platform Pricing: https://location.arcgis.com/pricing/
- 全 40 本の個別記事: `article/issue-*.md`、`article/qiita-draft.md`

# 付録：計測に使ったコマンド

```bash
# ビルドとユニットテスト
ANDROID_HOME=$HOME/Library/Android/sdk ./gradlew :app:assembleDebug :app:testDebugUnitTest

# APK 内のネイティブライブラリ（Stored なのでサイズがそのまま効く）
unzip -v app/build/outputs/apk/debug/app-debug.apk | grep "lib/arm64"

# AAR 内の jni/*.so と classes.jar
unzip -l ~/.gradle/caches/modules-2/files-2.1/org.maplibre.gl/android-sdk/13.4.1/*/android-sdk-13.4.1.aar \
  | grep -E "jni/|classes.jar"

# 解決されたバージョン（BOM の外側も見る）
./gradlew :app:dependencies --configuration debugRuntimeClasspath

# BOM の一貫性チェック
./scripts/check_mapconductor_bom.sh

# マニフェストのマージ結果（GLES / Vulkan / largeHeap）
grep -n "glEsVersion\|vulkan\|largeHeap" \
  app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml

# メモリ（実機）
adb shell dumpsys meminfo com.example.mapconductorprc | head -40
```
