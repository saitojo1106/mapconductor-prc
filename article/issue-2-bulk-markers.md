<!--
タイトル: 【Android】MapConductor の Markers でマーカー1,000個を描く — 個別 Marker ループと比べてみた
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

前回の記事では、MapConductor の共通 Compose API でマーカー1つと図形を描き、MapLibre と Open Mobile Maps を実行時に切り替えるところまで試しました。

今回はその続きです。実際のアプリでは「店舗一覧」「配送ドライバー」「センサーの位置」のように、マーカーが数百〜数千個になる場面がよくあります。こうした件数になると、1件ずつ `Marker` コンポーザブルを並べる書き方と、バルク用の `Markers` API とで、効いてくるコストが変わってきます。

この記事では、東京駅周辺にランダム配置のマーカーを 100 / 500 / 1,000 件置くサンプル画面を作り、次の2つの描き方を切り替えられるようにして比較します。

- 個別 `Marker` をループで並べる書き方
- バルク API `Markers(states = ...)` でまとめて渡す書き方

あわせて、どちらのプロバイダでも同じコードがそのまま動くことと、カメラ位置の引き継ぎも前回の画面から引き継ぎます。

<!-- スクリーンショット: 代表カットは screenshots/demo-bulk-markers.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![1,000件のバルク描画（MapLibre・エミュレータ撮影）](screenshots/demo-bulk-markers.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/BulkMarkersScreen.kt`

:::note info
このドラフトの時点で、数値の計測結果はまだ入れていません。「どう測るか」の手順と空の計測表を用意してあるので、実機で測り終わったら数値を埋めます。代表スクリーンショットはヘッドレスエミュレータで撮影済みです。
:::

# 使った API（MapConductor 1.3.1 で確認したこと）

まず、実際に使える API を AAR のクラスとタグ `1.3.1` のソースで確認しました。

- バルク API は `com.mapconductor.compose.marker.Markers` で、シグネチャは `MapViewScope.Markers(states: List<MarkerState>)` です。
- 個別 API の `Marker(state: MarkerState)` と同じ `MapViewScope` の中で呼びます。つまり、両方とも `MapLibreMapView` / `OpenMobileMapsMapView` のラムダの中に書く形です。
- `Markers` の KDoc（1.3.1）には次のように書かれています（意訳）。

> マーカーを1コンポーザブルずつ作らずに効率よく追加する。数千件分の `LaunchedEffect` / `DisposableEffect` のオーバーヘッドを避けるため、追加と削除を1つの effect でまとめて行う。

## 注意: 進捗コールバックは 1.3.1 にはない

最新のソースには `onAddStart` / `onAddProgress` / `onAddEnd` という進捗コールバックが追加されていますが、`1.3.1` の `Markers` にはありません。新しい資料のコードをコピペして 1.3.1 でビルドすると失敗するので、使っているバージョンで API を確認してから書く必要があります。この記事のコードは 1.3.1 のシグネチャに合わせます。

## 内部の動き（1.3.1 ソースから）

- 個別 `Marker(state)`: マーカーごとに `LaunchedEffect(state)` でコレクタへ追加し、`DisposableEffect(state.id)` で取り除きます。件数分の effect が生まれます。
- バルク `Markers(states)`: `LaunchedEffect(states)` 1本です。`Dispatchers.Default` で id の集合を作って前回の集合と差分を取り、コレクタの `StateFlow` を `update` で一括更新します（マーカーごとに流すのではなく、まとめて1回の更新です）。破棄時は自分が追加した id だけを取り除くので、同じ地図上に複数の `Markers` や `Marker` があっても互いを消しません。

描画の最終段（各プロバイダのマーカー実装やタイル化）は共通の仕組みを通るはずですが、そこは断定せず、後述の計測で確かめます。

# サンプル画面

## マーカーの生成

東京駅周辺に固定シードの乱数で点を散らします。シードを固定しているので、件数を 100 → 1,000 に増やしても、先頭100件の位置は変わりません。描き方だけを切り替えて比べたいので、位置データ自体はモードによらず共有します。

`MarkerState` には明示的に `id` を渡しています。`id` を省略すると、位置・`extra`・アイコン・クリック可否などのハッシュから id が作られるため、同じ位置に複数置いた場合に衝突します。今回は `extra` に連番を入れて、吹き出しに「何件中の何番目か」を出せるようにしました。

```kotlin:demos/BulkMarkersScreen.kt
private val TOKYO_STATION = GeoPoint(35.6812, 139.7671)

// 固定シードで生成するので、件数を増やしても先頭のマーカー位置は変わらない
private fun generateMarkerStates(
    count: Int,
    onClick: (MarkerState) -> Unit,
): List<MarkerState> {
    val random = Random(42)
    return List(count) { index ->
        MarkerState(
            position = GeoPoint(
                TOKYO_STATION.latitude + (random.nextDouble() * 2 - 1) * 0.025,
                TOKYO_STATION.longitude + (random.nextDouble() * 2 - 1) * 0.032,
            ),
            id = "bulk-$index",
            extra = index,
            onClick = onClick,
        )
    }
}
```

画面側では件数をキーにして `remember` します。

```kotlin:demos/BulkMarkersScreen.kt（BulkMarkersScreen の中）
val markerStates = remember(markerCount) {
    generateMarkerStates(markerCount) { clicked -> selectedMarker = clicked }
}
```

## 個別ループとバルクの切り替え

`mapContent` の中でモードに応じて呼び分けるだけです。プロバイダを切り替えてもこの部分は変わりません。

```kotlin:demos/BulkMarkersScreen.kt（BulkMarkersScreen の中）
val mapContent: @Composable MapViewScope.() -> Unit = {
    if (mode == BulkMarkerMode.Bulk) {
        Markers(states = markerStates)
    } else {
        markerStates.forEach { state -> Marker(state) }
    }

    selectedMarker?.let {
        InfoBubble(marker = it) {
            Text("Marker #${(it.extra as? Int)?.plus(1) ?: "?"}")
        }
    }
}
```

タップ時の `onClick` は各 `MarkerState` が持つので、バルク描画でも個別描画でも同じ理屈で吹き出しを出せます。ただし、バルク側でのタップ判定が実機でどうなるかはスクショと合わせて確認する項目にしています（TODO）。

<!-- TODO: バルク描画でマーカーをタップして吹き出しが出たスクショ -->
> 📷 未撮影（実機撮影待ち）: バルク Markers でタップして吹き出し（MapLibre） （予定ファイル: `screenshots/issue-2-bulk-tap-maplibre.png`）

## プロバイダ切り替えとカメラ引き継ぎ

前回の `HelloMapScreen` と同じ形です。地図に載せるものは `mapContent` として一度だけ書き、プロバイダごとに替えるのは `MapView` とその State だけです。切り替え時は `moveCameraTo()` で直前のカメラ位置を引き継ぎます。

```kotlin:demos/BulkMarkersScreen.kt（BulkMarkersScreen の中）
// 切り替え先に、いま見ていたカメラ位置を引き継ぐ
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

<!-- TODO: 同じカメラ位置で MapLibre / Open Mobile Maps を並べたスクショ（1,000件・バルク） -->
> 📷 未撮影（実機撮影待ち）: 同一カメラ位置（MapLibre） （予定ファイル: `screenshots/issue-2-bulk-1000-maplibre.png`）

> 📷 未撮影（実機撮影待ち）: 同一カメラ位置（Open Mobile Maps） （予定ファイル: `screenshots/issue-2-bulk-1000-openmobilemaps.png`）

:::note warn
Open Mobile Maps は OpenGL ES 3.2 が必須で、Mac のエミュレータでは地図もマーカーも真っ白になります（前回の記事で確認済み）。この画面のスクショも実機で撮る前提です。
:::

## オーバーレイとコントロール

画面上部には現在の「マーカー数 / 描画モード / プロバイダ名」を重ねて表示し、プロバイダ切り替えボタンもここに置きます。下部には件数（100 / 500 / 1,000）と描画モード（個別 Marker / バルク Markers）の切り替えボタンを置きます。数値比較をするときに、条件を画面から読み取れて混線しないためのものです。

<!-- TODO: 上部の状態オーバーレイと下部のコントロールが映る全体スクショ -->
> 📷 未撮影（実機撮影待ち）: 画面全体（オーバーレイ＋コントロール） （予定ファイル: `screenshots/issue-2-bulk-screen-maplibre.png`）

## 組み込み方

画面は `BulkMarkersScreen` という1つの Composable として用意してあります。使う側は `MainActivity` などから呼ぶだけです。

```kotlin:MainActivity.kt（組み込み例。現在は `CatalogScreen` に登録済み）
MaterialTheme {
    BulkMarkersScreen(modifier = Modifier.fillMaxSize())
}
```

# 比較ポイント

コードの構造として確実に言える違いと、実測で確かめるべき違いを分けておきます。

| 観点 | 個別 `Marker` ループ | バルク `Markers(states = ...)` | 確かめ方 |
|---|---|---|---|
| Compose の effect | マーカーごとに `LaunchedEffect` + `DisposableEffect` | `LaunchedEffect(states)` 1本、`DisposableEffect` も1本 | 1.3.1 ソースで確認済み |
| コレクタへの通知 | 1件ずつ `collector.add(state)` | id の差分を取って `StateFlow` を一括 `update` | 1.3.1 ソースで確認済み |
| 追加・削除の計算スレッド | （主にメインスレッド側の呼び出し） | `Dispatchers.Default` | 1.3.1 ソースで確認済み |
| 件数変更時の差分 | 個別の破棄・追加が件数分発生 | 前回 id 集合との差分だけ追加・削除 | 1.3.1 ソースで確認済み |
| 追加にかかった時間のログ | 同等のログはない | Logcat タグ `MCMarkerTrace` に `collector flow assigned ... elapsedMs=` が出る | 実機で取得する（TODO） |
| 初回描画の体感・フレーム落ち | 件数増加で効いてくるはず（仮説） | まとめて渡す分軽いはず（仮説） | 実測する（TODO） |
| プロバイダ差（MapLibre / Open Mobile Maps） | 下流の描画実装次第 | 下流の描画実装次第 | 両プロバイダで測る（TODO） |

注意点として、バルクでも `MarkerState` オブジェクト自体は件数分作ります（このサンプルではメインスレッド上の `remember` 内で生成しています）。軽くなるのは「描くまでの Compose とコレクタへの受け渡し」であって、描画そのものではありません。ここを取り違えると期待外れになります。

# パフォーマンスの測り方（実測は TODO）

数値はこのドラフトではまだ入れていません。実機で測るときの手順と記録表だけ用意します。

## 条件をそろえる

- 端末: 実機（前回と同じ Pixel 8a / Android 16）。Open Mobile Maps はエミュレータでは描画されないため実機必須。
- 条件: 同じカメラ位置・同じズーム、同じネットワーク状態、画面キャッシュを消した状態から開始。
- 各条件で3回測って中央値を採用する。

## 測るもの

1. Logcat の `MCMarkerTrace` に出る `elapsedMs`（バルク側のみ。個別側には同等のログがないので、個別は下の2つで比べる）。
2. フレーム時間: `adb shell dumpsys gfxinfo <package> framestats`、または Android Studio Profiler の CPU / Frame timeline。
3. 体感: 件数を切り替えた直後のワンテンポと、パン・ズーム時のカクつき（動画かスクショの時系列で記録）。

## 記録表（未計測）

| プロバイダ | マーカー数 | 描画モード | 追加の `elapsedMs`（中央値） | フレーム落ちの有無 | 備考 |
|---|---|---|---|---|---|
| MapLibre | 100 | 個別 Marker | TODO | TODO | |
| MapLibre | 100 | バルク Markers | TODO | TODO | |
| MapLibre | 500 | 個別 Marker | TODO | TODO | |
| MapLibre | 500 | バルク Markers | TODO | TODO | |
| MapLibre | 1,000 | 個別 Marker | TODO | TODO | |
| MapLibre | 1,000 | バルク Markers | TODO | TODO | |
| Open Mobile Maps | 100 | 個別 Marker | TODO | TODO | |
| Open Mobile Maps | 100 | バルク Markers | TODO | TODO | |
| Open Mobile Maps | 500 | 個別 Marker | TODO | TODO | |
| Open Mobile Maps | 500 | バルク Markers | TODO | TODO | |
| Open Mobile Maps | 1,000 | 個別 Marker | TODO | TODO | |
| Open Mobile Maps | 1,000 | バルク Markers | TODO | TODO | |

<!-- TODO: 計測結果が入ったらこの表を埋めて、「## まとめ」の結論を書き直す -->

## スクショ差し込みリスト

- [ ] `screenshots/issue-2-bulk-1000-maplibre.png` — 1,000件・バルク・MapLibre
- [ ] `screenshots/issue-2-bulk-100-openmobilemaps.png` — 100件・バルク・Open Mobile Maps（疎な状態の対照）
- [ ] `screenshots/issue-2-bulk-1000-openmobilemaps.png` — 1,000件・バルク・Open Mobile Maps（MapLibre と同一カメラ）
- [ ] `screenshots/issue-2-individual-1000-maplibre.png` — 1,000件・個別ループ・MapLibre（見た目は同じはずだが、描いた直後の状態）
- [ ] `screenshots/issue-2-bulk-tap-maplibre.png` — バルクでマーカーをタップして吹き出し
- [ ] `screenshots/issue-2-bulk-screen-maplibre.png` — オーバーレイ＋下部コントロール入りの全体像

# ハマりどころ

- **1.3.1 には進捗コールバックがない。** 最新資料の `onAddStart` 等を書くとコンパイルエラーになる。バージョンのタグのソースでシグネチャを確認したうえで書く。
- **`MarkerState` の `id` は明示した方がよい。** 省略時は位置などのハッシュで作られるため、同位置の複数マーカーで衝突しうる。件数が増えるほどこのリスクが効いてくる。
- **件数を切り替えたら選択中の吹き出しを閉じる。** 画面では `LaunchedEffect(markerCount, mode)` で `selectedMarker` をリセットしています。放置すると、消えたマーカーの吹き出しが残ります。
- **バルクでも State 生成のコストは残る。** 1,000件分の `MarkerState` 生成自体はなくなりません。生成が重い場合は `remember` の外（バックグラウンド）で作る余地がありますが、このサンプルでは件数切り替えの再現性を優先して単純にしています。
- **Open Mobile Maps のスクショは実機で撮る。** エミュレータでは OpenGL ES 3.2 の要件で真っ白になる（前回記事参照）。

# まとめ

<!-- TODO: 実測後に結論を書く。現時点の仮説は「Compose 側の受け渡し（effect 数・通知回数）はバルクが圧倒的に少ない。ただし最終的な描画の重さはプロバイダの下流実装次第」。 -->

- MapConductor 1.3.1 のバルク API は `Markers(states: List<MarkerState>)` で、個別 `Marker` と同じ `MapViewScope` の中に書けます。
- 個別ループはマーカーごとに effect が生まれますが、バルクは1つの effect で id の差分だけを一括更新します。この構造差はソースで確認できました。
- プロバイダを切り替えても `mapContent` はそのままで、カメラ位置も引き継げます。描画対象が1,000件になっても書き方は変わりません。
- 体感やフレーム時間といった最終的なパフォーマンスは未計測です。上の記録表を実機で埋めてから結論を書きます。

# 参考リンク

- [MapConductor（GitHub）](https://github.com/MapConductor)
- [android-sdk-compose（MarkerCompose.kt）](https://github.com/MapConductor/android-sdk-compose)
- [MapConductor 日本語ドキュメント](https://mapconductor.com/ja/get-started/)
- [MapLibre Native](https://github.com/maplibre/maplibre-native)
- [Open Mobile Maps](https://github.com/openmobilemaps/maps-core)
