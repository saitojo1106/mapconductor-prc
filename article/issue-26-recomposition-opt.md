<!--
タイトル: 【Android】MapConductor の Compose 画面で Recomposition を減らす：Bad vs Good をカウンタで可視化する
タグ: Android, Kotlin, JetpackCompose, MapLibre, OpenMobileMaps, MapConductor
-->

# はじめに

地図のドラッグやピンチのあいだ、`cameraPosition` は毎フレームのように変わります。そこで Compose 画面の**どこでカメラ状態を読むか**を間違えると、親が毎回再コンポーズし、マーカーやオーバーレイまで巻き込まれます。

本記事では `RecompositionOptScreen.kt` を作り、**Bad（親でカメラ状態を読んで全体再コンポーズ）**と **Good（スコープ分離＋`remember` で `MarkerState` 保持）**を切り替えながら、各スコープの再コンポーズ回数をリアルタイム表示するデモを紹介します。

- Bad / Good の切り替え（カウンタ表示つき）
- `SideEffect` で親 / MapView / オーバーレイ / HUD の回数を計測
- Good 側の工夫：`remember` で `MarkerState` とラムダを安定化、`derivedStateOf` でズーム帯だけを見る、カメラ座標はリーフスコープに閉じ込める
- MapLibre ↔ Open Mobile Maps の切り替えとカメラ引き継ぎ

<!-- スクリーンショット: 代表カットは screenshots/demo-recomposition-opt.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![画面全体（Bad モード、カウンタが増えている・エミュレータ撮影）](screenshots/demo-recomposition-opt.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

> 📷 未撮影（実機撮影待ち）: 画面全体（Good モード、カウンタが止まっている） （予定ファイル: `screenshots/issue-26-recomposition-opt-good.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/RecompositionOptScreen.kt`
純粋ロジック: `app/src/main/java/com/example/mapconductorprc/demos/RecompositionOptLogic.kt`
ロジックのテスト: `app/src/test/java/com/example/mapconductorprc/demos/RecompositionOptLogicTest.kt`

:::note info
このドラフトの時点で、ビルド（`:app:assembleDebug`）とユニットテスト（`:app:testDebugUnitTest`、本記事の追加分18件を含む）は成功しています。一方で実機のスクショと、カウンタの実測値の記録は未取得です。「理論上の期待値としてテストで固定したもの」と「実機で確かめること」を分けて書いています。
:::

# 画面の構成

| 要素 | 内容 |
|---|---|
| カウンタパネル（最上部・数えない） | 親 / MapView / オーバーレイ / HUD の再コンポーズ回数、モード切替、カウンタリセット |
| オーバーレイ（上部・計測対象） | プロバイダ名、モード、カメラ座標。Bad では文字列パラメータで毎回変わり、Good ではリーフだけが更新 |
| 地図コンテンツ（計測対象） | 東京駅・丸ビル・KITTE のマーカーと吹き出し |
| HUD（下部・計測対象） | カメラ座標 or ズーム帯、「カメラをずらす」「ズーム +0.5」、プロバイダ切替 |
| モード切替 | Bad / Good。同じ地図・同じマーカーで比較できる |
| プロバイダ切替 | MapLibre ↔ Open Mobile Maps（カメラ位置を引き継ぎ） |

`cameraPosition` は Compose の `MutableState` 裏付けなので、コンポーザブル内で読むだけで、そのスコープはカメラが動くたびに再コンポーズされます。Bad と Good の違いは、**この読み取りを「どこに置くか」**だけです。

# Bad パターン vs Good パターン

## Bad：親がカメラを読む

ルートで `cameraPosition` を読むと、ルートのスコープ全体がカメライベントごとに無効化されます。さらに、その座標から作った文字列を子へ渡したり、`MarkerState` を `remember` なしで毎回生成したりすると、子側も「パラメータが変わった」と判断して再コンポーズします。

```kotlin
// Bad（簡略化）
@Composable
fun BadScreen(state: MapViewStateInterface<*>) {
    val camera = state.cameraPosition            // 親が読む → 親が毎回再コンポーズ
    val markers = LANDMARKS.map { landmark ->    // remember なし → 毎回新しいインスタンス
        MarkerState(position = landmark.position, /* ... */)
    }
    Box {
        MapLibreMapView(state = state, content = { markers.forEach { Marker(it) } })
        OverlayPanel(cameraLabel = "緯度 %.4f ...".format(camera.position.latitude))
        HudPanel(cameraLabel = /* 毎回変わる文字列 */, onNudge = { /* 毎回新しいラムダ */ })
    }
}
```

ポイントは3つです。

1. **親で状態を読む**：カメラが少し動くだけで親が再コンポーズする
2. **子へ毎回変わるパラメータを渡す**：文字列化した座標やズームは毎回新しい値になり、子のスキップが効かない
3. **`remember` なしで `MarkerState` を作る**：新しいインスタンスが MapView のコンテンツへ渡り続け、マップコンテンツも毎回再実行される

## Good：スコープ分離＋安定化

Good では、親（ルート）はカメラを読まず、モードとプロバイダだけを読みます。カメラに依存する表示は小さなリーフコンポーザブルに切り出し、そこでだけ `cameraPosition` を読みます。マーカーとコールバックは `remember` で一度だけ生成し、地図コンテンツのラムダ自体も固定します。

```kotlin
// Good（簡略化）
val markers = remember {
    LANDMARKS.map { landmark ->
        MarkerState(
            position = landmark.position,
            onClick = { clicked -> selectedState.value = clicked },
        )
    }
}
val stableNudge = remember(activeState) {
    { activeState.moveCameraTo(nudgedCamera(activeState.cameraPosition, 0.0015, 0.002)) }
}

@Composable
fun CameraCoordinateLeaf(state: MapViewStateInterface<*>) {
    val camera = state.cameraPosition   // 読むのはこのリーフだけ
    Text(/* 座標表示 */)
}
```

さらに「ズーム帯」のように、**生の値そのものではなく、丸めた結果だけが欲しい**場合は `derivedStateOf` を使います。ズームが 14.2 → 14.8 と動いても帯が 14 のままなら、下流は再コンポーズしません。

```kotlin
@Composable
fun ZoomBucketLeaf(state: MapViewStateInterface<*>) {
    val bucket by remember(state) {
        derivedStateOf { recompZoomBucket(state.cameraPosition.zoom) }
    }
    Text("ズーム帯（derivedStateOf）: $bucket")
}
```

# カウンタの仕組み（SideEffect と version）

各スコープの先頭で `SideEffect` を実行し、記録をカウンタへ送ります。

```kotlin
@Composable
private fun CountedHudPanel(/* ... */) {
    SideEffect { counterState.record(RecompScope.HUD) }
    // ...
}
```

ここで注意点があります。カウンタを Compose State で持ち、数える側のコンポーザブル自身がその値を**読んで表示**すると、「記録 → 自分の再コンポーズ → また記録」という無限ループになります。

そこで本画面では役割を分けます。

- 素のカウンタ（`RecompositionCounts`、通常の `Int`）に記録する
- 記録のたびに `version` という State だけを進める
- `version` を読むのは**数えない表示パネルだけ**。数える側は読まないので、記録しても自分は再コンポーズしない

```kotlin
private class RecompCounterState {
    val counts = RecompositionCounts()
    var version by mutableIntStateOf(0)
        private set

    fun record(scope: RecompScope) {
        counts.record(scope)
        version += 1
    }
}
```

表示パネルは `version` を読むことでだけ再コンポーズし、そのつど素のカウンタを読み直して最新値を表示します。ポーリングで画面をちらつかせる必要もありません。

# 期待される増え方（理論値）

モードと操作ごとに「どのスコープが増えるはずか」を純粋ロジックとして固定し、テストしています。

| 操作 | Bad | Good |
|---|---|---|
| カメラ移動（ドラッグ / ピンチ / 「カメラをずらす」） | 親・MapView・オーバーレイ・HUD のすべて | なし（座標リーフとズーム帯リーフだけ更新） |
| マーカー選択 | すべて（親が選択状態も読むため） | MapView のみ（吹き出し表示に必要なため） |

Good の行が空なのは「何も描き直されない」という意味ではありません。座標テキストのようなリーフはちゃんと更新されますが、**パネル単位のスコープは再コンポーズされない**、というのが正確なところです。ここが Compose のスキッピングの肝です。

# 最適化チェックリスト

MapConductor を使った Compose 画面で、まず確認したい項目です。

- [ ] `cameraPosition` を読むのは、座標・方位を表示する最小のリーフに閉じ込めたか（親やパネル全体で読んでいないか）
- [ ] 親から子へ渡すパラメータが、カメラ移動のたびに変わる文字列・新しいインスタンスになっていないか
- [ ] `MarkerState` / `CircleState` などは `remember` で保持し、再コンポーズで作り直していないか
- [ ] `onClick` や `onMapClick` などのラムダは、必要なときだけ作り直される安定したものか（`remember` で固定できるか）
- [ ] 「帯」や「閾値超過」のような丸めた結果だけ必要な場合は `derivedStateOf` を使ったか
- [ ] 選択状態などの UI 状態は、読む場所を吹き出しなど必要なリーフに寄せたか（親で読んで全体を再コンポーズさせていないか）
- [ ] 計測したいときは「数える側はカウンタを読まない」形にしたか（自己参照ループの回避）

# テスト

カウンタと期待モデルの純粋ロジックを JUnit4 で固定しました（18件）。

- `RecompositionCounts`：初期値 0、全スコープ分のキー、対象スコープだけの加算、`reset`、スナップショットのコピー動作
- `recompDelta`：スコープ別の増加量
- 期待モデル：カメラ移動は Bad = 全スコープ / Good = 空、マーカー選択は Bad = 全スコープ / Good = MapView のみ、10回のカメラ移動シミュレーション
- `recompZoomBucket`：切り捨て、0 クランプ、NaN → 0、帯が変わらない範囲では同値
- `nudgedCamera` / `normalizeLongitudeDegrees`：中心のオフセット、ズーム維持、経度のラップ（180 超 → 負側）、緯度のクランプ、非有限のデルタ無視
- `formatRecompCameraLabel`：表示文字列の形式

```sh
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

# ハマりどころ

- **カウンタ表示と計測を同じスコープに置くと無限ループします。** `SideEffect { count++ }` しながら同じスコープで `count` を読むと、記録のたびに自分が再コンポーズし続けます。本画面のように「記録は素のカウンタ＋ version 進捗、表示は別の数えないパネル」に分けるのが安全です。
- **文字列パラメータは毎回「新しい値」です。** `"緯度 %.4f".format(...)` の結果はカメラが少し動くだけで変わり、子はスキップできません。表示するならリーフで読むか、そもそも文字列化をリーフ側に寄せます。
- **ラムダもパラメータです。** コールバックをコンポジション内でそのまま書くと毎回新しいインスタンスになり、子のスキップが効かなくなります。`remember` で固定できるものは固定します。
- **`derivedStateOf` は「丸めた結果が変わったとき」だけ下流へ伝えます。** ズーム帯のような表示には効きますが、生の座標が欲しいリーフには不要です。使い分けがポイントです。
- **カタログ登録は別コミット。** この画面は `CatalogScreen.kt` を触らない制約で実装しているため、一覧への追加はカタログ側の変更で行います。

# スクショ差し込みリスト

- [x] `screenshots/demo-recomposition-opt.png` — Bad モードでドラッグ後の画面（カウンタが全スコープで増えている）（エミュレータ撮影済み）
- [ ] `screenshots/issue-26-recomposition-opt-good.png` — Good モードでドラッグ後の画面（カウンタが止まり、座標リーフだけ更新）
- [ ] `screenshots/issue-26-recomposition-opt-marker.png` — Good モードでマーカー選択（MapView だけ増え、吹き出し表示）
- [ ] `screenshots/issue-26-recomposition-opt-openmobilemaps.png` — Open Mobile Maps へ切り替え（カメラ引き継ぎ確認）

# 実機での記録表（未計測）

| 操作 | モード | 親 | MapView | オーバーレイ | HUD | メモ |
|---|---|---|---|---|---|---|
| 地図ドラッグ約3秒 | Bad | TODO | TODO | TODO | TODO | 全スコープが増えるはず |
| 地図ドラッグ約3秒 | Good | TODO | TODO | TODO | TODO | 増えないはず（リーフのみ更新） |
| 「カメラをずらす」10回 | Bad | TODO | TODO | TODO | TODO | 1回あたり全部 +1 のはず |
| 「カメラをずらす」10回 | Good | TODO | TODO | TODO | TODO | 増えないはず |
| マーカー選択 | Good | TODO | TODO | TODO | TODO | MapView のみ +1 のはず |
| リセット後アイドル30秒 | 両方 | TODO | TODO | TODO | TODO | 増えないはず（ループがない証明） |

# まとめ

- 再コンポーズの範囲は「どこで状態を読むか」で決まります。親で読めば親ごと、リーフで読めばリーフだけです。
- `MarkerState` やラムダは `remember` で安定させないと、毎回新しいパラメータとして子へ伝わり、スキップが効きません。
- 丸めた結果だけが必要な表示には `derivedStateOf` が効きます。生の座標表示リーフと使い分けます。
- 再コンポーズ回数を数えるときは、`SideEffect` で記録しつつ、表示側を数えるスコープと分離しないと自己ループします。

# 参考

- [Jetpack Compose のメンタルモデル](https://developer.android.com/jetpack/compose/mental-model)
- [Compose のパフォーマンス](https://developer.android.com/jetpack/compose/performance)
- [Compose の State と side effects](https://developer.android.com/jetpack/compose/state)
- [MapConductor](https://github.com/MapConductor)
