<!--
タイトル: 【Android】MapConductor 1.3.1 のマーカーアニメーション（Drop / Bounce）と自作パルス・スムーズ移動
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, Animation
-->

# はじめに

マーカーに「落とす」「跳ねさせる」といった演出を付けたいとき、まず気になるのはライブラリ側に標準のアニメーション API があるかどうかです。MapConductor 1.3.1 の AAR（`core` / `compose` / 両プロバイダ実装）を `javap` で読み、実際にコンパイルして確かめたところ、**標準アニメーションは `Drop` と `Bounce` の2種だけ**でした。パルスや座標のスムーズ移動は標準には無いので、Compose アニメーションと `MarkerState.position` の書き換えで自作します。

この記事では1画面 `AnimatedMarkerScreen.kt` に次の3つをまとめました。

- **標準アニメーション**: `MarkerAnimation.Drop` / `MarkerAnimation.Bounce` を、初期値（コンストラクタ）と実行時トリガー（`animate()`）の両方で試す
- **パルス強調（自作）**: 標準に無いパルスを、広がって消える `CircleState` リングで代用する
- **スムーズ移動（自作）**: 東京駅↔秋葉原駅の2点間を、イージング補間（線形 / EaseInOutCubic / EaseOutCubic）で滑らかに移動させる
- MapLibre ↔ Open Mobile Maps の切り替え。移動中でも切り替えられるようにしてあります

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/AnimatedMarkerScreen.kt`

<!-- スクリーンショット: 代表カットは screenshots/demo-animated-marker.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![ドロップ／バウンス実行直後の画面（MapLibre・エミュレータ撮影）](screenshots/demo-animated-marker.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

[▶ 動作動画（MP4）](screenshots/demo-animated-marker.mp4)

:::note info
このドラフトの時点で、ビルドとユニットテスト（補間・イージングの純粋関数）の成功までは確認済みですが、実機でのアニメーション再生・プロバイダ間の見え方の差・GIF は未取得です。「AAR で確認できたこと」と「実機で確かめること」を分けて書いています。後者は本記事末尾の記録表を埋めてから結論を書き直してください。
:::

# 結論：使った API（MapConductor 1.3.1 で確認したこと）

依存は既存の BOM 1.3.1 のままで、新しいモジュールは追加していません（`core` と `compose`、両プロバイダ実装にすべて入っています）。

```toml:gradle/libs.versions.toml
mapconductorBom = "1.3.1"
```

署名は 1.3.1 の AAR の `classes.jar` を `javap` で読み、実際にコンパイルして確かめました（`MarkerState` のコンストラクタは Issue #8 の記事でソース確認済みのものと同じです）。

## 標準アニメーションは Drop と Bounce の2種だけ

`com.mapconductor.core.marker.MarkerAnimation` は enum で、エントリはこの2つだけです。

```kotlin
enum class MarkerAnimation {
    Drop,
    Bounce,
}
```

パルス（Pulse）や、座標を補間する移動アニメーションは enum にも `MapCapability` にも存在しません（`MapCapability` のエントリにアニメーション関連のものはありませんでした）。つまり「強調表示」や「滑らかな移動」は標準 API の外側で自作する必要があります。

## 触り方は3点セット

```kotlin
MarkerState(
    position = GeoPoint(...),
    id = "animated-marker",
    icon = ColorDefaultIcon(...),
    animation = MarkerAnimation.Drop,          // 追加時の初期アニメーション
    onAnimateStart = { state -> /* ... */ },
    onAnimateEnd = { state -> /* ... */ },
)

// 実行中の再トリガー。null で打ち切る
markerState.animate(MarkerAnimation.Bounce)
markerState.animate(null)
```

ポイントは次の4つです。

- `animation=` は**追加時（プロバイダへ登録されたとき）**に一度再生される初期アニメーションです。この画面では青い固定マーカー（有楽町駅）に `animation = MarkerAnimation.Drop` を付けてあります
- 途中で何度も再生したい場合は `animate(MarkerAnimation.Drop)` / `animate(MarkerAnimation.Bounce)` を呼びます。`animate(null)` で進行中を打ち切れます
- 開始・終了は `onAnimateStart` / `onAnimateEnd` で受け取れます（画面上のステータス表示に使っています）
- **現在の値はプロパティではなく関数です**。`markerState.animation` と書くとコンパイルエラーになるので、`markerState.getAnimation()` と呼びます。コンストラクタ引数名も `animation` ですが、保持用のプロパティは private な `internalAnimation` で、公開読み取り側は `getAnimation()` 関数として出ています

```kotlin:demos/AnimatedMarkerScreen.kt
val markerState = remember {
    MarkerState(
        position = START_POINT,
        id = "animated-marker",
        icon = ColorDefaultIcon(
            fillColor = Color(0xFFE65100),
            strokeColor = Color.White,
            strokeWidth = 2.dp,
            scale = 1.15f,
            label = "移動",
        ),
        clickable = true,
        onClick = { it.animate(MarkerAnimation.Bounce) },   // タップでバウンス
        onAnimateStart = { state -> lastEvent = "${state.id}: ${state.getAnimation()?.name} 開始" },
        onAnimateEnd = { state -> lastEvent = "${state.id}: ${state.getAnimation()?.name} 終了" },
    )
}
```

## 再生時間の既定値

レンダラーの既定値は `Settings.Default` から来ており、バイトコードで確認できた限り **Drop は 300ms、Bounce は 2000ms** です。再生時間をパラメータで変える API は `MarkerState` 側には用意されていません（この画面では未使用）。マイクロな演出で Drop の300msが速く感じる場合は、Drop の自作版（後述のスムーズ移動と同じ `withFrameNanos` の書き換えで、座標ではなくアイコンの見え方を変える）が要ります。

# 標準アニメーションの仕組み（1.3.1 の実装を読む）

`AbstractMarkerOverlayRenderer.onAnimate` の流れはこうです（javap のバイトコード確認）。

1. `state.getAnimation()` が `null` なら何もしない
2. アニメーション用オーバーレイのホストがいて、かつレンダラーが `supportsAnimationOverlay = true` なら、**オーバーレイ経路**に入る。本物のマーカーは非表示にし、アイコンの `BitmapIcon` スナップショットを `MarkerAnimationOverlayEntry` としてホストに渡す
3. そうでなければ**ネイティブ経路**: レンダラーがコルーチンでマーカー自体の位置をずらして Drop / Bounce を表現する（`animateMarkerDrop` / `animateMarkerBounce`）

1.3.1 の両レンダラー（`MapLibreMarkerOverlayRenderer` / `OpenMobileMapsMarkerOverlayRenderer`）はどちらもコンストラクタで `supportsAnimationOverlay = true` を返します。つまり通常はオーバーレイ経路が選ばれ、Compose 側の `MarkerAnimationOverlayLayer` が `Animatable` の `tween` でスナップショットを描きます。Drop には線形補間、Bounce には `BounceInterpolator` が使われていました（バイトコードで interpolator の生成を確認。どちらがどちらかは実機の見え方で最終確認してください）。

この構造から分かる実務上の注意点が2つあります。

- オーバーレイ経路では**元のマーカーが隠れてスナップショットが描かれる**ため、再生中にアイコンを差し替えてもスナップショットには映りません。終了のタイミングで `onAnimateEnd` の後に本物のマーカーが戻ります
- `animation=` の初期アニメーションは「追加時」の再生です。プロバイダを切り替えるとマーカーが再登録されるので、初期 Drop の固定マーカーは切り替えのたびに再び落下するはずです（要実機確認）。「切り替え時に再再生されたくない」場合は `animation=` を付けず、`LaunchedEffect` から一度だけ `animate()` する形にしてください

# 自作パルス：広がって消えるリング

パルスは標準 API に無いので、`CircleState` のリングで代用しました。ループで半径を 80m → 400m に広げながら、塗りのアルファを 0.35 → 0 へ落とします（周期 1600ms）。中心は毎フレーム現在のマーカー座標に追随させるので、スムーズ移動中でもリングがマーカーについて来ます。

```kotlin:demos/AnimatedMarkerScreen.kt
val pulseRingState = remember {
    CircleState(
        center = START_POINT,
        radiusMeters = 80.0,
        fillColor = Color(0xFFE65100).copy(alpha = 0.35f),
        strokeColor = Color(0xFFE65100).copy(alpha = 0.6f),
        strokeWidth = 2.dp,
        id = "pulse-ring",
        clickable = false,
        zIndex = 1,
    )
}

LaunchedEffect(pulseEnabled) {
    if (!pulseEnabled) return@LaunchedEffect
    var startNanos = 0L
    while (true) {
        withFrameNanos { frameNanos ->
            if (startNanos == 0L) startNanos = frameNanos
            val elapsedMs = (frameNanos - startNanos) / 1_000_000L
            val phase = (elapsedMs % 1600L).toFloat() / 1600f
            pulseRingState.center = GeoPoint(
                markerState.position.latitude,
                markerState.position.longitude,
            )
            pulseRingState.radiusMeters = pulseRadiusMeters(phase)   // 80m → 400m
            pulseRingState.fillColor = PULSE_COLOR.copy(alpha = pulseAlpha(phase))
            pulseRingState.strokeColor =
                PULSE_COLOR.copy(alpha = (pulseAlpha(phase) * 1.7f).coerceAtMost(0.6f))
        }
    }
}
```

なぜアイコンの拡大・縮小ではなくリングなのかというと、`MarkerState.icon` を毎フレーム差し替える方法は、ビットマップアイコンの再生成とプロバイダ側のキャッシュ差し替えを毎フレーム起こすからです。MapLibre 側はスタイルイメージの参照カウント、Open Mobile Maps 側はテクスチャキャッシュを持っており、毎フレームの新規アイコンはキャッシュの肥大化やちらつきの原因になりえます。リングなら `CircleState` の数値と色の書き換えだけで済みます。アイコン自体を呼吸させたい場合は、スケールを 0.05 刻み程度に量子化して差し替え回数を減らすのが現実解です（本画面では採用していません）。

パルス半径とアルファの計算は純粋関数に切り出してあります。

```kotlin
internal fun pulseRadiusMeters(phase: Float): Double {
    val t = phase.coerceIn(0f, 1f).toDouble()
    return 80.0 + (400.0 - 80.0) * t
}

internal fun pulseAlpha(phase: Float): Float =
    0.35f * (1f - phase.coerceIn(0f, 1f))
```

# 自作スムーズ移動：イージング補間を position に書く

移動は、フレーム時刻から進み具合（0〜1）を求め、イージングを適用して緯度・経度を線形補間し、`MarkerState.position` に書き続けます。Issue #8 の擬似 GPS と同じ `withFrameNanos` の型ですが、あちらが「距離→座標」だったのに対し、こちらは「両端点の直接補間＋イージング」です。

```kotlin:demos/AnimatedMarkerScreen.kt
fun startSmoothMove() {
    moveJob?.cancel()
    val destination = if (targetIsEnd) END_POINT else START_POINT
    val from = GeoPoint(markerState.position.latitude, markerState.position.longitude)
    val easing = moveEasing
    val durationMs = moveDurationMs
    targetIsEnd = !targetIsEnd
    isMoving = true
    moveJob = coroutineScope.launch {
        var startNanos = -1L
        while (true) {
            var finished = false
            withFrameNanos { frameNanos ->
                if (startNanos < 0L) startNanos = frameNanos
                val elapsedMs = (frameNanos - startNanos) / 1_000_000L
                val rawFraction = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                markerState.position =
                    lerpGeoPoint(from, destination, applyEasing(easing, rawFraction))
                moveProgress = rawFraction
                finished = rawFraction >= 1f
            }
            if (finished) break
        }
        isMoving = false
    }
}
```

設計上のポイントは4つです。

- **補間は画面側のコルーチン（`rememberCoroutineScope` の `Job`）で回す**ので、プロバイダを切り替えても移動は止まりません。地図の差し替えは描画先が変わるだけで、`MarkerState` と書き込みループは同一です
- 開始点を「現在の `markerState.position`」から取るので、移動中の再押下は現在地から逆方向へ折り返します。ジョブは前のものをキャンセルしてから起動します
- 停止は `Job.cancel()` です。`withFrameNanos` はキャンセル可能なので、フレーム待ちで止まります
- 目的地の自動判定（A→B / B→A の交互切り替え）は画面側の状態で行い、ライブラリには依存しません

イージングは3種を純粋関数で切り替えられます（線形 / EaseInOutCubic / EaseOutCubic）。区間の両端で速度が0になる EaseInOutCubic は「出発と到着を丁寧に」見せたいタクシー配車系の演出に向きます。

```kotlin
internal fun applyEasing(easing: MoveEasing, fraction: Float): Float {
    val t = fraction.coerceIn(0f, 1f)
    return when (easing) {
        MoveEasing.LINEAR -> t
        MoveEasing.EASE_IN_OUT_CUBIC ->
            if (t < 0.5f) {
                4f * t.pow(3)
            } else {
                1f - ((-2f * t + 2f).pow(3)) / 2f
            }

        MoveEasing.EASE_OUT_CUBIC -> 1f - (1f - t).pow(3)
    }
}

internal fun lerpGeoPoint(from: GeoPointInterface, to: GeoPointInterface, fraction: Float): GeoPoint {
    val t = fraction.coerceIn(0f, 1f).toDouble()
    return GeoPoint(
        from.latitude + (to.latitude - from.latitude) * t,
        from.longitude + (to.longitude - from.longitude) * t,
    )
}
```

補間・イージング・パルスの計算は `AnimatedMarkerEasingTest`（ユニットテスト）で検証しています。

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest --tests "com.example.mapconductorprc.demos.AnimatedMarkerEasingTest"
# AnimatedMarkerEasingTest 6 tests BUILD SUCCESSFUL
```

なお緯度・経度の単純な線形補間は、短距離（この画面は約2km）では問題になりません。長距離を補間する場合は Issue #8 のように距離ベースの点列に変換するか、球面補間（slerp）に切り替えてください。また画面上の直線（メルカトル図法）と緯度経度の補間は厳密には一致しませんが、2km 弱の区間では肉眼では分かりません。

# プロバイダ間の挙動差（1.3.1 ソース確認＋実機確認待ち）

標準アニメーションの描画は共通コード（core の `AbstractMarkerOverlayRenderer` と compose の `MarkerAnimationOverlayLayer`）に寄っていますが、土台のマーカー描画とスナップショット化はプロバイダごとに違います。

| 観点 | MapLibre | Open Mobile Maps |
|---|---|---|
| `supportsAnimationOverlay` | `true`（コンストラクタで固定） | `true`（コンストラクタで固定） |
| 通常の経路 | Compose オーバーレイ（スナップショット描画） | Compose オーバーレイ（スナップショット描画） |
| 土台の描画 | GeoJSON `Feature` ＋スタイルイメージ（参照カウント付きキャッシュ） | アイコンレイヤー＋テクスチャキャッシュ |
| アニメーション対応の capability 宣言 | なし（`MapCapability` にアニメーション系自体が無い） | なし（同上） |

両プロバイダとも宣言は無く、フラグも同値なので、「プロバイダ差でアニメーションだけ動かない」という分岐は1.3.1 の範囲では見当たりませんでした。差が出るとすれば、スナップショットの切り替えの瞬間（一瞬消える／重なる）や、Open Mobile Maps 側のチルト時のストレッチ補正との interplay です。ここは実機で記録表を埋めて確認してください。

切り替え時の注意点として、初期 `animation = Drop` の固定マーカーは再登録のたびに再再生されるはずです（再登録＝追加扱いのため）。本画面では「意図した挙動」としてそのままにしていますが、本番で切り替えのたびに落下させたくない場合は前述のとおり `animation=` を外して初回だけ `animate()` してください。

パルスリングとスムーズ移動は、`CircleState` と `MarkerState.position` の書き換えというプロバイダ非依存の経路だけを使うので、切り替え前後で状態はそのまま引き継がれます。カメラも既存デモと同じ `LaunchedEffect` 方式で引き継ぎます。

# ハマりどころ

- **`state.animation` は読めません。** 公開されるのは `getAnimation()` 関数です。プロパティ形式で書くとコンパイルエラーになるため注意してください（コンストラクタ引数は `animation =` で通ります）
- **標準アニメーションは Drop と Bounce だけです。** パルスやフェード、回転を指定する enum 値は1.3.1 にはありません。「種類を増やす」API は無く、自作するしかありません
- **再生時間は `MarkerState` から変えられません。** 既定は Drop 300ms / Bounce 2000ms（`Settings.Default`）です。任意の時間で落としたい場合は自作アニメーションに切り替えてください
- **再生中は元のマーカーが隠れます。** オーバーレイ経路ではスナップショットが描画されるため、再生中に `icon` や `position` を変えても見た目に反映されません。移動と同時にバウンスさせたい場合は、演出の順序を設計し直してください
- **初期アニメーションは再登録で再再生されます。** `animation=` は「初回だけ」ではなく「追加されるたび」です。プロバイダ切替や画面の再生成で落下が繰り返されて困る場合は、`animation=` を付けずに `LaunchedEffect` から一度だけ `animate()` します
- **パルスにアイコン差し替えを使うとキャッシュを毎フレーム叩きます。** 本画面は `CircleState` リング方式にし、アイコンは触りません。アイコン側で呼吸させたい場合はスケールを粗く量子化してください
- **移動ジョブを `LaunchedEffect` のキーではなく `Job` で持つ意味**は、プロバイダ切替で止めないためです。`LaunchedEffect(useOpenMobileMaps)` の内側で移動ループを回すと、切り替えのたびにキャンセルされてしまいます
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `animated-marker`）。カタログ一覧から開けます。
- **Open Mobile Maps の GIF は実機で撮る必要があります。** Mac のエミュレータでは OpenGL ES 3.2 の要件で真っ白になります

# スクショ・GIF 差し込みリスト

- [x] `screenshots/demo-animated-marker.png` — 画面全体（MapLibre）。東京駅・秋葉原駅・有楽町の3マーカーと操作パネル（エミュレータ撮影済み）
- [ ] `screenshots/issue-14-drop.gif` — ドロップ実行直後（上から落下する様子）
- [ ] `screenshots/issue-14-bounce.gif` — バウンス実行中（跳ねて止まる様子）
- [ ] `screenshots/issue-14-pulse.gif` — パルス ON（リングの拡大と消滅の繰り返し）
- [ ] `screenshots/issue-14-move.gif` — スムーズ移動（東京駅→秋葉原、EaseInOutCubic）
- [ ] `screenshots/issue-14-animated-marker-openmobilemaps.png` — 同一カメラ位置（Open Mobile Maps）でアニメーションが再生されること

<!-- TODO: 実機で撮影し、screenshots/ へ置いてから URL を raw.githubusercontent.com 形式に差し替える -->

# 実機での記録表（未計測）

条件：実機（Open Mobile Maps はエミュレータでは描画されない）。アニメーションは GIF で残すこと。各行を両プロバイダで実施する。

| 操作 | プロバイダ | 期待される結果 | 実測 | 備考 |
|---|---|---|---|---|
| 画面を開く | MapLibre | 青い固定マーカーが Drop で落下する | TODO | 落下距離と着地の収まりも記録 |
| 画面を開く | Open Mobile Maps | 同上 | TODO | MapLibre との見え方の差を確認 |
| 「ドロップ」を押す | 両方 | オレンジマーカーが落下し `onAnimateEnd` のステータスが出る | TODO | 連続押下時の上書き挙動も確認 |
| 「バウンス」を押す | 両方 | オレンジマーカーが跳ねて止まる（約2秒） | TODO | 再生中に元のマーカーが隠れるかも確認 |
| オレンジマーカーをタップ | 両方 | バウンスする | TODO | タップ判定がオーバーレイに吸われないか |
| 「パルス ON」 | 両方 | リングが広がって消えるのを繰り返す | TODO | 移動中との同時実行も確認 |
| 「東京駅→秋葉原へ移動」（EaseInOutCubic） | 両方 | 出発・到着が緩やかに遷移する | TODO | 終端でオーバーシュートしないか |
| 移動中にプロバイダ切替 | 両方 | 移動が止まらず、カメラと進捗が引き継がれる | TODO | Drop 固定マーカーが再落下するかも記録 |
| 移動中にバウンス | 両方 | （仕様確認）オーバーレイのスナップショットが移動に追随するか | TODO | 追随しない場合は同時実行を避ける設計への変更点として記録 |
| 「アニメ停止」 | 両方 | 進行中の Drop / Bounce が打ち切られる | TODO | `animate(null)` の効きを確認 |
| カメラをパン／ズーム中 | 両方 | パルスリングの中心がマーカーに追随する | TODO | 画面端でのリングの描画も確認 |

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest --tests "com.example.mapconductorprc.demos.AnimatedMarkerEasingTest"
# AnimatedMarkerEasingTest 6 tests BUILD SUCCESSFUL
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：`app/src/main/java/com/example/mapconductorprc/demos/AnimatedMarkerScreen.kt`、`app/src/test/java/com/example/mapconductorprc/demos/AnimatedMarkerEasingTest.kt`、本記事ドラフト
- 編集したファイル：なし
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 追加した依存：なし（既存の `core` / `compose` / `for-maplibre` / `for-openmobilemaps` のみ。テストは既存の junit を使用）
- 未確認（TODO）：実機での Drop / Bounce の見え方、パルス・スムーズ移動の実測、プロバイダ切替時の再再生の有無、スクショ・GIF

# まとめ

- 1.3.1 の標準マーカーアニメーションは `MarkerAnimation.Drop` / `MarkerAnimation.Bounce` の2種のみです。初期値（`animation=`）、実行時トリガー（`animate()`）、開始・終了コールバック（`onAnimateStart` / `onAnimateEnd`）が揃っています
- 現在値の読み取りはプロパティではなく `getAnimation()` 関数です。再生時間は `MarkerState` から変えられません（既定 Drop 300ms / Bounce 2000ms）
- 両プロバイダとも `supportsAnimationOverlay = true` のため、通常は Compose オーバーレイがスナップショットを描く経路に入ります。再生中は元のマーカーが隠れる点に注意してください
- パルスやスムーズ移動は標準 API に無いため自作します。パルスは `CircleState` リングの半径・アルファ書き換え（アイコン再生成を避ける）、移動は `withFrameNanos` で求めた進み具合をイージングして `MarkerState.position` に書く形が最小です
- 移動ループを画面側の `Job` で持てば、プロバイダ切替でも移動とカメラが引き継がれます

# 参考リンク

- [MapConductor（GitHub）](https://github.com/MapConductor)
- [MapConductor 日本語ドキュメント](https://mapconductor.com/ja/get-started/)
- [MapLibre Native](https://github.com/maplibre/maplibre-native)
- [Open Mobile Maps](https://github.com/openmobilemaps/maps-core)
- Jetpack Compose Animation: `Animatable` / `tween` / `Easing`（androidx.compose.animation.core）
