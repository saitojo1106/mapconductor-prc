<!--
タイトル: 【Android】MapConductor 1.3.1 のタイルキャッシュを AAR から読み解く ― 機内モードで「既閲覧エリア / 未閲覧エリア」を行き来する検証画面
タグ: Android, Kotlin, JetpackCompose, MapLibre, OpenMobileMaps, MapConductor, オフライン
-->

# はじめに

地図アプリのオフライン対応は「キャッシュしてあるつもり」で終わりがちです。実際には

- どのタイルが、どのストレージに、どれくらいの容量で残るのか
- 機内モードにした瞬間、既に表示した場所と未表示の場所で何が変わるのか
- ズームを変えるとキャッシュに当たるのか、外れるのか

を切り分けないと、原因の分からない空白タイルに悩むことになります。

この記事では MapConductor 1.3.1（MapLibre 13.4.1 / Open Mobile Maps 4.0.0）の AAR とソースを読み、**キャッシュ・オフライン関連 API がどこまで公開されているか**を整理したうえで、オンライン／オフラインをリアルタイム表示しながら「既閲覧エリア（東京駅）」と「未閲覧エリア（大阪・札幌・那覇）」をワンタップで行き来できる検証画面 `OfflineCacheScreen.kt` を作ります。

<!-- スクリーンショット: 代表カットは screenshots/demo-offline-cache.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![オンライン状態の検証画面（MapLibre、東京駅 z16・エミュレータ撮影）](screenshots/demo-offline-cache.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/OfflineCacheScreen.kt`
純粋ロジック: `app/src/main/java/com/example/mapconductorprc/demos/OfflineCacheLogic.kt`
ユニットテスト: `app/src/test/java/com/example/mapconductorprc/demos/OfflineCacheLogicTest.kt`

:::note info
このドラフトの時点で、`:app:testDebugUnitTest`（新規7件を含む全テスト）と `:app:assembleDebug` は成功しています。ただし実機・エミュレータでの機内モード切り替えとスクショは未取得です。本文中の「1.3.1 のソースで確認できたこと」と「実機で確かめること」は分けて書いています。
:::

# できあがったもの

| 機能 | 実装 |
|---|---|
| 接続状態バナー | `ConnectivityManager.registerDefaultNetworkCallback` で Wi-Fi / モバイル / 未接続と `NET_CAPABILITY_VALIDATED` を監視し、オンライン・疎通未確認・オフラインを色分け |
| プリセット移動 | 東京駅（既閲覧）・大阪駅・札幌駅・那覇空港（未閲覧）へワンタップ移動 |
| ズーム切替 | `z10`（広域）と `z16`（詳細）をトグル。同じ中心でも z/x/y が変わるためキャッシュミスを誘発できる |
| 期待値表示 | オンラインで訪問済みかどうかと現在の接続状態から「ヒット期待 / ミス期待」を表示 |
| 操作ログ | 移動・ズームごとに時刻・プリセット・ズーム・期待値を最大4件記録 |
| 容量表示 | `filesDir` と `cacheDir` の使用量を5秒ごとに再計算（MapLibre / Open Mobile Maps の保存先の違いを可視化） |
| プロバイダ切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ |
| 擬似オフライン | MapLibre のみ `MapLibre.setConnected(false)` で機内モードを再現（画面離脱時に `null` へ戻す） |

この画面は `CatalogScreen` に登録済みです（デモ ID: `offline-cache`）。カタログ一覧から開けます。

# 調査: 1.3.1 の AAR で確認したこと

以降は `com.mapconductor:*:1.3.1` の AAR（`classes.jar`）を `javap` で読み、依存する MapLibre / Open Mobile Maps の SDK も突き合わせた結果です。

## MapConductor はキャッシュ API を公開していない

`MapViewState` / `MapLibreViewState` / `OpenMobileMapsViewState` の公開メンバーは、カメラ・UI 設定・サービスレジストリ・`moveCameraTo` / `fitBounds` が中心です。タイルキャッシュのサイズ変更やオフラインリージョンの作成に相当するメソッドはありません。

`MapViewState` には `getMapViewHolder()`（生の `MapLibreMap` / `MapInterface` を返す）がありますが、Kotlin からは `internal` 相当で、アプリ側から `state.mapViewHolder` を参照するとコンパイルエラーになります。

```text
e: Unresolved reference 'mapViewHolder'.
```

つまり **MapConductor 1.3.1 の公開 API だけでは、キャッシュの ON/OFF も容量変更もできません**。できるのは「表示してキャッシュを温める」「接続状態を自前で監視する」ところまでです。

## MapLibre 13.4.1 側にあるもの

`for-maplibre` が依存する MapLibre Android SDK には、キャッシュ関連の API が一式あります。

| API | 用途 |
|---|---|
| `MapLibreMap.setTileCacheEnabled(boolean)` / `getTileCacheEnabled()` | タイルキャッシュの有効・無効 |
| `MapLibreMap.setPrefetchesTiles(boolean)` / `setPrefetchZoomDelta(int)` | 先読みタイルの制御 |
| `MapLibreMap.setOfflineRegionDefinition(OfflineRegionDefinition)` | オフラインリージョンを地図に適用 |
| `OfflineManager.getInstance(context)` | リージョン一覧・作成・削除、ambient cache の操作 |
| `OfflineManager.setMaximumAmbientCacheSize(bytes, callback)` | ambient cache の上限（既定 50MB） |
| `OfflineManager.clearAmbientCache(callback)` / `invalidateAmbientCache(callback)` | キャッシュの削除・無効化 |
| `MapLibre.setConnected(Boolean)` / `isConnected()` | 接続状態の強制上書き（`null` で自動検知に戻る） |

`MapLibreDesign` は `id` / `styleJsonURL` / `attributionRules` のみで、キャッシュ設定のフィールドはありません。`MapConductor` が `MapView` を生成するときも `MapLibreMapOptions.createFromAttributes(...)` にカメラと `textureMode` を足すだけで、キャッシュ系オプションは渡していません。**したがって MapLibre 側は SDK の既定値（ambient cache 50MB、`filesDir` 配下の SQLite）で動く**、というのがコードから読み取れる結論です。

`OfflineManager` を使えば本格的なオフラインリージョンを切れますが、MapConductor の `MapViewState` から `MapLibreMap` を取り出せないため、1.3.1 のままでは「画面の外側で `OfflineManager` を呼ぶ」か「MapLibre を直接使う画面を別途作る」必要があります。

## Open Mobile Maps 4.0.0 側にあるもの

`for-openmobilemaps` の `OpenMobileMapsMapView` は、地図生成時に次の `DataLoader` を組み立てています（バイトコードから読み取った実値）。

```kotlin
DataLoader(
    context = context,
    cacheDirectory = context.cacheDir,
    cacheSize = 52_428_800L, // 50 MiB
    referrer = "",
    userAgent = "MapConductor",
    interceptors = listOf(emptyLocalTileInterceptor()),
    networkInterceptors = emptyList(),
)
```

- タイルは OkHttp の **ディスクキャッシュ 50MiB**（`cacheDir`）に保存されます
- HTTP ヘッダに従うため、配信元が `Cache-Control` を返さない／`no-store` の場合は残りません
- MapConductor 側に容量変更 API はなく、`DataLoader` はコンポーザブル内部の `remember` で生成されます
- mapscore の `MapInterface` にもキャッシュ操作 API はありません（キャッシュはローダー層の責務）

MapLibre が `filesDir` に SQLite、Open Mobile Maps が `cacheDir` に OkHttp という違いがあるため、画面では両方のサイズを並べて表示しています。

## `LocalTileServer` はベースマップのキャッシュではない

`core` には `com.mapconductor.core.tileserver.LocalTileServer` と `TileServerRegistry` があります。名前だけ見るとオフラインタイル配信に見えますが、これは **アプリ内で生成したラスタータイル（マーカーのタイル描画や GroundImage）を 127.0.0.1 の HTTP サーバー経由で地図へ渡す仕組み**です。

- `Cache-Control: public, max-age=31536000, immutable`（`forceNoStoreCache` 時は `no-store`）を付けて返す
- Open Mobile Maps 側は `emptyLocalTileInterceptor()` でこのローカル URL を横取りする
- ベースマップ（OSM タイル）のディスクキャッシュやオフラインリージョンとは無関係

「MapConductor にオフライン用サーバーがある」と早合点しないよう注意が必要です。

# 画面の実装ポイント

## 接続状態のリアルタイム監視

`ConnectivityManager.registerDefaultNetworkCallback` で `onAvailable` / `onLost` / `onCapabilitiesChanged` を拾い、`activeNetwork` の `NetworkCapabilities` からトランスポートと `NET_CAPABILITY_VALIDATED` を読みます。

```kotlin
val callback = object : ConnectivityManager.NetworkCallback() {
    override fun onCapabilitiesChanged(
        network: Network,
        networkCapabilities: NetworkCapabilities,
    ) {
        networkSnapshot = snapshotOf(networkCapabilities, connected = true)
    }
    // onAvailable / onLost でも activeNetwork から読み直す
}
manager.registerDefaultNetworkCallback(callback)
```

判定は純粋関数に切り出しました。

```kotlin
internal fun networkStateOf(snapshot: NetworkSnapshot): NetworkState = when {
    !snapshot.connected || snapshot.transport == NetworkTransport.NONE -> NetworkState.OFFLINE
    snapshot.validated -> NetworkState.ONLINE
    else -> NetworkState.LIMITED
}
```

機内モードでは `activeNetwork` が消えるので `OFFLINE`、Wi-Fi は繋がっているが captive portal で外に出られない場合は `LIMITED`（疎通未確認）になります。「接続はあるのにタイルが来ない」をバナーで切り分けられます。

`ACCESS_NETWORK_STATE` を追加しています。

```xml
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
```

## 既閲覧 / 未閲覧を行き来するプリセット

```kotlin
internal enum class OfflinePreset(
    val label: String,
    val areaNote: String,
    val latitude: Double,
    val longitude: Double,
) {
    TOKYO("東京駅", "既閲覧エリア", 35.6812, 139.7671),
    OSAKA("大阪駅", "未閲覧エリア", 34.7025, 135.4959),
    SAPPORO("札幌駅", "未閲覧エリア", 43.0687, 141.3508),
    NAHA("那覇空港", "未閲覧エリア", 26.2064, 127.6809),
}
```

「閲覧済み」は固定値ではなく、**オンライン中にそのプリセットへ移動したら集合へ追加**します。機内モード中は追加しません。

```kotlin
fun moveToPreset(preset: OfflinePreset) {
    val outcome = cacheOutcome(preset, visited, networkSnapshot.connected)
    moveCamera(presetCameraPosition(preset, detailedZoom))
    probeMarker.position = preset.position
    selectedPreset = preset
    if (networkSnapshot.connected) {
        visited = visited + preset
    }
    addProbe("移動", preset, outcome)
}
```

期待値は4状態に分けました。

```kotlin
internal fun cacheOutcome(
    preset: OfflinePreset,
    visited: Set<OfflinePreset>,
    online: Boolean,
): CacheProbeOutcome = when {
    !online && preset in visited -> CacheProbeOutcome.OFFLINE_HIT
    !online -> CacheProbeOutcome.OFFLINE_MISS
    preset in visited -> CacheProbeOutcome.ONLINE_VISITED
    else -> CacheProbeOutcome.ONLINE_NEW
}
```

「履歴リセット」を押すと `visited` を空にできるので、同じ端末で何度でも「初回ミス」を再現できます。

## ズーム切替がキャッシュ検証になる理由

タイルは `z/x/y` 単位です。同じ東京駅でも `z10` と `z16` では要求するタイルがまったく違います。そこで中心を動かさずズームだけを切り替えるボタンを置きました。

```kotlin
internal const val OFFLINE_WIDE_ZOOM = 10.0
internal const val OFFLINE_DETAIL_ZOOM = 16.0

internal fun presetCameraPosition(
    preset: OfflinePreset,
    detailedZoom: Boolean,
): MapCameraPosition = MapCameraPosition(
    position = preset.position,
    zoom = if (detailedZoom) OFFLINE_DETAIL_ZOOM else OFFLINE_WIDE_ZOOM,
)
```

手順としては「機内モードで東京駅 z16 → z10」と動かすと、z16 で温めたタイルの一部が z10 では別タイルになり、ミスが混ざる様子を確認できます。逆に「z10 で広域を一周 → z16 へ」では、詳細ズームのタイルが未取得で空白になりやすいはずです。

## 容量表示の読み方

- `filesDir` … MapLibre Native の ambient cache（SQLite）など
- `cacheDir` … Open Mobile Maps の OkHttp ディスクキャッシュ（50MiB 上限）など

`File.walkTopDown()` で合計するだけの素朴な計測ですが、「タイルを見たのに増えていない」のか「別の場所に保存されている」のかを切り分ける助けになります。サンプルアプリは他デモの一時ファイルも同じ領域に置くため、厳密なタイル専用の値ではない点は注意してください。

## MapLibre の擬似オフライン

機内モードを毎回切り替えなくても、MapLibre には接続状態を上書きする API があります。

```kotlin
MapLibre.setConnected(false) // オフライン扱い
MapLibre.setConnected(null)  // 自動検知へ戻す
```

画面では「強制オフライン」ボタンとして実装し、`DisposableEffect` の `onDispose` で必ず `null` に戻しています。他デモへ状態が漏れないようにするためです。Open Mobile Maps 側に相当する API はないため、ボタンは MapLibre 選択時のみ有効にしています。

# ユニットテスト

Compose や Android API に依存しない部分を `OfflineCacheLogic.kt` に寄せ、JVM テストで検証しています（新規7件）。

```kotlin
@Test
fun offlineProbeHitsOnlyVisitedPresets() {
    val visited = setOf(OfflinePreset.TOKYO)

    assertEquals(CacheProbeOutcome.OFFLINE_HIT,
        cacheOutcome(OfflinePreset.TOKYO, visited, online = false))
    assertEquals(CacheProbeOutcome.OFFLINE_MISS,
        cacheOutcome(OfflinePreset.NAHA, visited, online = false))
    assertEquals(CacheProbeOutcome.ONLINE_NEW,
        cacheOutcome(OfflinePreset.NAHA, visited, online = true))
}
```

テストしている内容は次の通りです。

- プリセット移動で中心とズームが指定どおりになる
- `connected` でも `transport == NONE` ならオフライン扱い
- `VALIDATED` が無い接続は `LIMITED`
- 未閲覧プリセットは東京から 300km 以上離れている（「既閲覧」前提が崩れていないかのガード）
- バイト表記（B / KB / MB / GB）
- ディレクトリサイズの再帰合計
- ズーム表記の丸め

# 機内モード検証手順

1. Wi-Fi またはモバイル接続でアプリを起動し、バナーが「オンライン」になることを確認する
2. **東京駅** をタップして z16 のタイルを最後まで表示する（数秒待つ）
3. ズームボタンで **z10** に切り替え、広域タイルも表示する
4. **大阪駅・札幌駅・那覇空港**のうち1つを選び、オンラインのまま表示する（必要なら「履歴リセット」で未閲覧に戻す）
5. 端末を機内モードにする（バナーが「オフライン」に変わることを確認）
6. **東京駅** へ移動 → 取得済みタイルが表示されるか確認
7. **未閲覧のプリセット**（大阪・札幌・那覇のうち手順4で見ていない場所）へ移動 → 空白または前回のタイルが残るか確認
8. 同じ場所で **z10 ↔ z16** を切り替え、ズームによって表示可否が変わるか確認
9. プロバイダを **MapLibre ↔ Open Mobile Maps** で切り替え、キャッシュの挙動差を確認

期待値の目安です。

| 状態 | 既閲覧エリア | 未閲覧エリア |
|---|---|---|
| オンライン | 取得・更新される | 新規取得 |
| 機内モード | 取得済みタイルは表示されやすい | 空白 or 前回タイル |
| 機内モード + ズーム変更 | 未取得の z/x/y はミスしうる | ほぼミス |
| アプリ再起動後 | ambient cache が残っていれば表示されうる | 同上 |

<!-- TODO: 実機で撮影して screenshots/ へ置き、URL を差し替える -->
> 📷 未撮影（実機撮影待ち）: 機内モードで既閲覧エリア（東京駅）を表示したところ （予定ファイル: `screenshots/issue-20-offline-cache-airplane-hit.png`）

> 📷 未撮影（実機撮影待ち）: 機内モードで未閲覧エリア（札幌駅）を表示したところ （予定ファイル: `screenshots/issue-20-offline-cache-airplane-miss.png`）

# 検証記録（実機で埋める）

| 項目 | 端末 / OS | 結果 | メモ |
|---|---|---|---|
| バナーのオンライン→オフライン追従 |  |  |  |
| 東京駅 z16 の再表示 |  |  |  |
| 東京駅 z10 の再表示 |  |  |  |
| 札幌駅（未閲覧）の表示 |  |  |  |
| 那覇空港（未閲覧）の表示 |  |  |  |
| 大阪駅をオンラインで viewing 後の再訪 |  |  |  |
| MapLibre 強制オフライン |  |  |  |
| Open Mobile Maps での同手順 |  |  |  |
| アプリ再起動後の再表示 |  |  |  |
| filesDir / cacheDir の増加 |  |  |  |

# まとめ

- MapConductor 1.3.1 はタイルキャッシュ／オフラインの設定 API を公開していない。`MapViewState.mapViewHolder` は internal で、生の `MapLibreMap` には通常コードから届かない
- MapLibre 側は SDK 既定の ambient cache（50MB、`filesDir`）が有効。`MapLibreMap.setTileCacheEnabled` や `OfflineManager` は SDK にはあるが、MapConductor 経由では呼べない
- Open Mobile Maps 側は `DataLoader` が `cacheDir` に 50MiB の OkHttp ディスクキャッシュを作る。こちらも MapConductor から容量変更はできない
- `LocalTileServer` はベースマップのキャッシュではなく、アプリ生成タイルをローカル HTTP で渡す仕組み
- 検証画面としては「接続監視」「既閲覧／未閲覧のプリセット移動」「ズーム切替」「プロバイダ切替」があれば、機内モード時のヒット／ミスを切り分けられる

# 参考

- MapConductor: https://github.com/mapconductor
- MapLibre Native Android `OfflineManager`: https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.offline/-offline-manager/
- MapLibre Native の ambient cache（既定 50MB）: https://maplibre.org/maplibre-native/android/api/-map-libre%20-native%20-android/org.maplibre.android.offline/-offline-manager/set-maximum-ambient-cache-size.html
- Open Mobile Maps: https://openmobilemaps.io/
