# MapConductor 1.3.1 で踏んだエッジケース 41 件と、本家にそのまま出せるバグ報告テンプレート

> この記事は Issue #29 のドラフトです。MapConductor 1.3.1 の AAR / ソース / 実機挙動をもとに、#2〜#26 の検証記事から「仕様差・落とし穴・バグ候補」を横断収集し、ストレス検証画面と GitHub Issue テンプレートに落とし直したものです。
>
> 検証環境: MapConductor BOM 1.3.1 / Kotlin 2.4.10 / AGP 9.4.1 / minSdk 26 / compileSdk 37 / MapLibre 13.4.1 / Open Mobile Maps (mapscore) 4.0.0。

![エッジケース検証画面（エミュレータ撮影）](screenshots/demo-edge-case-stress.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版は実機で撮影してください。

## TL;DR

- 1.3.1 のプロバイダ差は「Capability の宣言有無」と「描画プリミティブ」に集中しています。**未宣言（Unknown）を非対応と読み替えると壊れます**。
- タップ系は「`clickable = true` が地図クリックを吸収する」「zIndex は描画順だけで、当たり判定の優先順位には効かない」の 2 点でハマりやすいです。
- 画面回転・プロセス復帰で状態が消える問題は、デモ全体に共通する **`rememberSaveable` 未使用** が原因です。ネイティブ MapView の再生成とセットで検証する必要があります。
- 本家に投げる価値が高いのは、Capability の未宣言、InfoBubble の同一マーカー衝突、`animation` の読み取り API、`mapViewHolder` の internal 固定などです。
- ストレス画面 `EdgeCaseStressScreen.kt` と 15 件のユニットテストを追加しました。5 回 / 10 回の連続切替、最大 860 枚のオーバーレイ着脱、`Runtime.getRuntime()` のヒープ表示、±180° / ±85.05° ジャンプを 1 画面で回せます。

## なぜこの記事を書いたか

個別の機能記事（#2〜#26）では、その機能固有の落とし穴だけを書いていました。しかし実際にプロバイダを切り替えながら触ると、

- MapLibre では動くが Open Mobile Maps では見た目が違う
- 宣言が無いだけで、実装はある
- 画面回転や復帰で状態が消える
- 連続切替やオーバーレイの大量着脱でヒープが増え続ける

といった「機能をまたぐ問題」が残ります。今回はそれらを 1 枚の表にまとめ、再現手順と回避策を付け、そのまま GitHub Issue に貼れるテンプレートにしました。

## エッジケース一覧（41 件）

「症状」は 1.3.1 で確認した挙動、「回避策」はアプリ側で取れる現実的な対処です。「出典」は本リポジトリの `article/issue-XX-*.md` に対応します。`★` は本家への報告候補、`☆` はドキュメント改善候補、`●` はアプリ側で回避する項目です。

### A. Capability と API の差（8 件）

| ID | 症状 | 回避策 | 出典 |
|---|---|---|---|
| E-01 ★ | MapLibre は Capability を 1 件も宣言せず、`capabilityStatus()` が全件 `Unknown` になる。`isKnownUnsupported()` は `Unsupported` のときだけ true なので、`Unknown` では何も判定できない | Capability で分岐せず、実際の Controller / UiSettings / 戻り値で判定する。表示用途に限定する | #12, #16, #25 |
| E-02 ★ | `ScreenProjectionSync` は MapLibre 未宣言（Unknown）だが投影は実装されている。OMM は `Supported` を明示 | `check()` の結果ではなく `toScreenOffset()` の null / 非 null で可否を決める | #12, #16 |
| E-03 ★ | `PolygonHoles` は OMM だけ `Supported` を宣言。MapLibre は未宣言だが穴描画は実装済み。さらに MapLibre は外周だけ、OMM は穴の縁にも輪郭線を描く | 穴の有無は宣言ではなく描画結果で確認。輪郭線の差はプロバイダ別のデザインとして吸収する | #10 |
| E-04 ● | OMM は `GestureScroll` / `GestureZoom` / `GestureTilt` を `Unsupported` と明示。個別ジェスチャーの ON/OFF ができない（タッチハンドラ全体のみ） | ジェスチャー制御はプロバイダ共通 API にせず、画面側で「操作モード」を分ける | #25 |
| E-05 ● | OMM の `CameraTilt` は `Approximated`。2D カメラを X 軸回転して疑似再現するため、同一 `tilt` でも画角が違う | 数値の一致ではなく見た目で比較する。3D 表現が必須なら MapLibre を選ぶ | #21, #25 |
| E-06 ● | `cameraPosition` は「要求値」ではなく「実際に適用された値」（既定 `optimisticCameraUpdate = false`）。`moveCameraTo` 直後に読むと古い値が返ることがある | 反映待ちが必要な処理は `onCameraMoveEnd` か数フレーム後の読み直しにする | #7 |
| E-07 ● | `moveCameraTo` は既定で瞬間移動。`fitBounds` にアニメーション指定はない | アニメーションは `durationMillis` を正の値で明示。`fitBounds` は即時前提で UI を組む | #7 |
| E-08 ● | `padding` の解釈がプロバイダで違う。MapLibre は px、OMM はビューポート比（上限 0.4）へ変換する | 同じ数値を渡さず、プロバイダ別に換算する。比較記事では実測値を出す | #7 |

### B. 図形・描画（9 件）

| ID | 症状 | 回避策 | 出典 |
|---|---|---|---|
| E-09 ● | ポリゴンの穴の中をタップしても `PolygonState.onClick` が発火しない。コアのヒットテストが穴を除外するため | 穴の中かを知りたい場合は地図クリック側で自前の Point-in-Polygon を行う | #10 |
| E-10 ● | 穴・外周とも 3 点未満のリングは無視される。穴が外周の外にはみ出す場合や自己交差リングの挙動は保証されない | 穴は最低 3 点、描画では閉じたとき 4 点以上にする。穴は完全に内側へ置く | #10 |
| E-11 ● | インライン版 `Polygon(points, holes = ...)` には `clickable` が無い。`strokeWidth` の既定もインライン 1.dp / State 2.dp と違う | タップ制御が要るなら `PolygonState` を直接組み立てる。線幅は明示する | #10 |
| E-12 ● | インライン版 `Polyline(points, ...)` / `Polyline(bounds, ...)` にも `clickable` が無い。点が 2 つ未満の線は描画されない | State 版を使う。1 点だけの線は描かない前提で UI を組む | #9 |
| E-13 ● | `CircleState.geodesic` の既定は true。描画は測地線、タップ判定は常にハバーサイン距離なので、高緯度・大半径で見た目と判定がずれる | 判定は仕様として受け入れる。見た目を平面にしたいときだけ `geodesic = false` | #11 |
| E-14 ● | `CircleState.fillColor` の既定は白の半透明で、明るい地図ではほぼ見えない。`strokeWidth` も State 1.dp / インライン 2.dp と違う | 塗り色・alpha・線幅を明示する | #11 |
| E-15 ★ | OMM のタイル URL テンプレートは `{z}` `{x}` `{y}` しか置換しない。`{s}` や `{r}` を残すと全タイルが 404 になる。MapLibre のカスタムはタイル URL ではなく Style JSON の URL が必要 | OMM はサブドメインを固定（`a` など）。MapLibre は完全な Style JSON を渡す | #15 |
| E-16 ● | `RasterLayerSource.UrlTemplate` / `GroundImageState` の `tileSize` 既定は 512。地理院タイルは 256px。`GroundImageState` に `visible` は無い。`GeoRectBounds.center` と `GroundImageEvent.clicked` は nullable | 256 を明示。表示切替は呼び出し有無で行う。nullable をそのまま触らない。画像のアスペクト比を bounds に合わせる | #6 |
| E-17 ● | `CircleIcon` のアンカーは左中央。地域別グリフパック（`android-icons-jp` 等）は BOM 1.3.1 に含まれない | 位置ずれを前提に配置する。日本語グリフは `MapIconGlyph` で自作する | #3 |

### C. タップ・イベント（8 件）

| ID | 症状 | 回避策 | 出典 |
|---|---|---|---|
| E-18 ● | `clickable = true` のポリライン / ポリゴンは、`onClick` 未設定でも地図クリックを吸収する | 装飾だけの図形は `clickable = false` にする | #9 |
| E-19 ● | オーバーレイ種別のタップ優先順位は Circle → GroundImage → Polyline → Polygon。`zIndex` は描画順にしか効かない | 重ね順と当たり判定を分けて設計する。必要なら `clickable` を切り替える | #9 |
| E-20 ● | 重ねた Polyline 同士では「最寄りセグメント」が勝ち、`zIndex` は当たり判定に効かない。`event.clicked` は線上の最近点 | 「正確なタップ座標」は `onMapClick` と組み合わせる。上の線を確実に選ぶならタップ側で制御する | #9 |
| E-21 ● | カメライベントの発火回数・発火元はプロバイダで違う。`onCameraMoveEnd` が来ない操作もある | 回数を前提にしたロジックを書かない。追従解除は時刻ウィンドウ方式にする | #7, #17 |
| E-22 ● | `bearing` を負値のまま渡すと表示もプロバイダへの受け渡しも想定外になる | `(bearing + 360).mod(360)` で 0〜360 に正規化する | #7, #21 |
| E-23 ● | チルトは画面側で 0〜60° に抑える必要がある。負チルトは両プロバイダとも「カメラ位置」解釈でターゲットを前進させる | `coerceIn` と負値の換算を画面側で行う。OMM は疑似表現である点を UI に書く | #7, #21 |
| E-24 ★ | 同じマーカーに InfoBubble を 2 つ付けると、登録キーが `marker.id` のため上書きされる。片方を閉じるともう片方まで消える可能性がある | 1 マーカー 1 吹き出しに排他制御する。複数出したい場合は別マーカーにする | #12 |
| E-25 ★ | InfoBubble の枠パラメータ（色・角丸・縁幅）と `icon` は登録時に固定。`position` だけがライブ追従。サイズは `onGloballyPositioned` のため 1 フレーム遅れる | 枠を変えるときは閉じて開き直す / マーカーを差し替える。展開直後のズレは許容する | #12 |

### D. アニメーション・パフォーマンス（6 件）

| ID | 症状 | 回避策 | 出典 |
|---|---|---|---|
| E-26 ★ | `MarkerState` の `animation` はプロパティとして読めず、`getAnimation()` 関数のみ。標準アニメーションは Drop / Bounce だけで、再生時間も `MarkerState` から変えられない | 読むときは `getAnimation()`。任意の演出は自作する | #14 |
| E-27 ● | アニメーション再生中は元のマーカーが隠れ、`icon` / `position` の変更が反映されない。`animation =` は再登録のたびに再再生される | 移動とアニメを同時にしない。プロバイダ切替で再落下させたくないなら `LaunchedEffect` から一度だけ `animate()` | #14 |
| E-28 ● | ヒートマップは `HeatmapPoint` を `HeatmapOverlay` の外で呼ぶと実行時エラー。重み 0 以下・NaN の点は描画されない。`trackPointUpdates` の既定は false | `HeatmapOverlay` の内側で呼ぶ。重みの生成式を確認する。その場更新は `trackPointUpdates = true` かリスト差し替え | #4 |
| E-29 ● | ヒートマップの半径・グラデーション・`maxIntensity` 変更はタイル再描画で重い。自動正規化ではズームで色の意味が変わる | 連続スライダーではなく離散ボタンにする。比較時は `maxIntensity` を固定する | #4 |
| E-30 ● | クラスタリングはグリッド境界をまたぐと数 px でも別クラスタになる。セルサイズは端末ピクセル基準。中心は単純平均なのでズームバケットで跳ぶ。再計算はメインスレッド | dp 基準に換算するか、標準の六角形セル＋半径併合を使う。件数が多い場合は `Dispatchers.Default` へ逃がす | #13 |
| E-31 ● | 再コンポーズ回数を数えるカウンタを同じスコープで読むと無限ループする。文字列パラメータとラムダは毎回新しい値として子へ渡る | 記録と表示を分離する。文字列化はリーフに寄せる。ラムダは `remember` で固定する | #26 |

### E. データ・通信（5 件）

| ID | 症状 | 回避策 | 出典 |
|---|---|---|---|
| E-32 ● | `parseStream()` は FeatureCollection 専用。パース結果にスタイルは入らない。GeoJSON レイヤーはタップを自動登録せず `processClick()` の手動転送が必要 | 単一 Feature は `parse()` / `parseFeature()`。スタイルは `copy()` かカスタム Provider。タップは明示転送する | #5 |
| E-33 ● | OSRM は座標順が `lon,lat`。HTTP 200 でも `code != Ok` なら経路なし。公開デモサーバーはレート制限・停止があり得る。`org.json` はユニットテストで使えない | パース層で名前付き型を挟む。`code` も見る。`HttpURLConnection` は `finally` で `disconnect()`。自前ホストへ切り替える | #18 |
| E-34 ● | Exif の撮影日時はタイムゾーンを持たない壁時計。S/W は負の十進度になる。位置情報付き写真は共有前に Exif を落とす必要がある | 時系列は目安として扱う。N/E 正・S/W 負をテストで固定する。共有前に GPS を除去する | #24 |
| E-35 ★☆ | MapConductor 1.3.1 はタイルキャッシュ / オフラインの設定 API を公開していない。`MapViewState.mapViewHolder` は internal で生の `MapLibreMap` に届かない。`LocalTileServer` はベースマップのキャッシュではない | MapLibre は SDK 既定（ambient 50MB / filesDir）、OMM は `DataLoader` の OkHttp 50MiB（cacheDir）と理解して運用する。本格オフラインは SDK 直利用の別画面にする | #20 |
| E-36 ● | 避難所の最寄り探索で同距離のタイブレークが暗黙になる。フィルタの空集合を「全件」と誤解しやすい | 同距離はリスト順と決めてテストで固定する。空＝0 件と決め、初期状態に全カテゴリを入れる | #23 |

### F. ライフサイクル・ビルド・環境（5 件）

| ID | 症状 | 回避策 | 出典 |
|---|---|---|---|
| E-37 ★ | 画面回転・プロセス復帰でカメラ・オーバーレイ・選択状態が消える。全デモ画面で `rememberSaveable` も `onSaveInstanceState` も未使用 | 設定値は `rememberSaveable`、ネイティブ MapView は `key(generation)` で作り直し、復元後にカメラを再適用する | #29（本記事） |
| E-38 ● | `private const val EARTH_RADIUS_METERS` などのトップレベル宣言が同一パッケージで重複し、`Conflicting declarations` でビルドが落ちる | 画面ごとに一意な接頭辞を付ける（`MEASURE_...`、`EDGE_...`）。作業前に `git pull` する | #21, #22 |
| E-39 ● | Mac のエミュレータでは OMM が OpenGL ES 3.2 要件で真っ白になる | OMM の比較スクショは実機で撮る。MapLibre だけで先に UI を確認する | #10〜#21 |
| E-40 ● | 各デモ画面は当時 `CatalogScreen` / `MainActivity` へ未配線だった（他 Issue との競合回避。現在は解消済み） | 追加作業なし。現在は全デモがカタログ登録済みで、デモ ID から直接開ける | #10〜#26 |
| E-41 ● | InfoBubble のカスタム版には GeoPoint 版が無い。吹き出しが画面外に出ると描画されない | 見えないマーカーを用意してマーカー版カスタムを使う。再表示はカメラを戻す | #12 |

> 41 件の内訳: 本家報告候補（★）9 件（うち E-35 はドキュメント改善も）、アプリ側回避（●）32 件。

## 再現手順つき詳細（上流に出す候補）

ここからは、特に「本家にそのまま出せる」ものを抜き出して、最小再現と期待値を書きます。

### 1. MapLibre の Capability が全件 Unknown（E-01）

**再現**

1. `com.mapconductor:for-maplibre:1.3.1` で `MapView` を作る。
2. `MapCapability.entries` を回して `capabilityStatus(capability)` を表示する。
3. 17 件すべて `Unknown` になる。OMM は 8 件が `Supported` / `Approximated` / `Unsupported`。

**期待**

- 「未宣言」と「非対応」を区別できる API（例: `isDeclared()`）があると、`Unknown` を非対応と誤読しない。
- 少なくとも実装済みの Marker / Polyline / Polygon / Circle / GroundImage / RasterLayer は `Supported` を宣言してほしい。

**回避策**

```kotlin
// Capability ではなく、実際の戻り値で判定する
val offset = holder.toScreenOffset(point)
if (offset != null) {
    // 投影できた
}
```

### 2. ポリゴンの穴の中をタップしても onClick が来ない（E-09）

**再現**

1. 外周リングと穴リングを持つ `PolygonState` を置く（`clickable = true`）。
2. 穴の中心をタップする。
3. `PolygonState.onClick` は呼ばれず、地図クリックだけが来る。

**期待**

- 穴の中を「ポリゴン外」として扱うのは妥当だが、そのことがドキュメントに明記されていると助かる。
- `onClick` に「穴の中かどうか」を渡す、または穴判定用の API があるとアプリ側の二重実装が減る。

**回避策**

- 地図クリック側で巻き数法の Point-in-Polygon を実装し、穴の中かを判定する。

### 3. 同じマーカーに InfoBubble を 2 つ付けると潰し合う（E-24）

**再現**

1. 1 つの `MarkerState` に `InfoBubble(marker)` と `InfoBubbleCustom(marker)` を同時に置く。
2. 内部の `MutableMap<String, InfoBubbleEntry>` が `marker.id` キーで上書きされる。
3. 片方を閉じると、もう片方の表示も消えることがある。

**期待**

- 同じマーカーに複数吹き出しを許すなら、キーを `marker.id + style` などにする。
- 許さないなら、登録時に警告ログを出す。

**回避策**

- 画面側で「表示スタイルは排他」にする。1 マーカー 1 吹き出しを守る。

### 4. `MarkerState.animation` がプロパティとして読めない（E-26）

**再現**

```kotlin
val marker = MarkerState(position = point, animation = MarkerAnimation.Drop)
val current = marker.animation // コンパイルエラー
```

**期待**

- `getAnimation()` とプロパティのどちらでも読めるようにしてほしい。Kotlin のプロパティ構文と Java 由来の getter が混在すると、コード補完でも迷う。

**回避策**

```kotlin
val current = marker.getAnimation()
```

### 5. InfoBubble の枠が登録時固定（E-25）

**再現**

1. `InfoBubble(marker = marker, bubbleColor = red)` を表示する。
2. `bubbleColor` を青に変える。
3. 枠は赤のまま。`content` 内のテキスト色だけは変わる。

**期待**

- `DisposableEffect(marker)` のキーに枠パラメータも含める、または「枠は登録時固定」とドキュメントに書く。

**回避策**

- 吹き出しを閉じて開き直す。マーカーのインスタンスを差し替える。別コールサイトで出し直す。

### 6. ヒートマップの点更新が既定で追随しない（E-28）

**再現**

1. `HeatmapPoints` に `HeatmapPointState` を渡す。
2. 後から `weight` を書き換える。
3. 既定の `trackPointUpdates = false` では描画が変わらない。

**期待**

- 「State を書き換えれば追随する」という他の図形と同じ挙動に揃える、または既定値をドキュメントで強調する。

**回避策**

- リストを作り直して渡す、または `trackPointUpdates = true` にする。

### 7. OMM の `{s}` が置換されず全タイル 404（E-15）

**再現**

1. `OpenMobileMapsDesign` に `https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png` を渡す。
2. `{s}` が残ったままリクエストされ、全タイルが失敗する。

**期待**

- `{s}` を `a` / `b` / `c` に展開する、または未対応プレースホルダを検出して警告する。

**回避策**

- `https://a.tile.openstreetmap.org/{z}/{x}/{y}.png` のように固定する。

### 8. 生の MapLibreMap に届かない（E-35）

**再現**

```kotlin
val map = viewState.mapViewHolder // internal のためコンパイルエラー
```

**期待**

- キャッシュ制御や `OfflineManager` を使うための公開アクセサ（`experimental` でも可）があると、MapConductor 経由のアプリでもオフライン機能を実装できる。

**回避策**

- 1.3.1 では MapLibre を直接使う画面を別途用意する。MapConductor 側は「表示してキャッシュを温める」まで。

## ストレス検証画面の実装

追加した `EdgeCaseStressScreen.kt` は、次の 4 つを 1 画面で回せるようにしています。

### 1. プロバイダ高速連続切替（5 回 / 10 回）

- 300ms 間隔で MapLibre ↔ Open Mobile Maps を自動切替します。
- 実行中は完了回数と累計回数を表示し、停止ボタンで `LaunchedEffect` をキャンセルします。
- 切替のたびに、いま見ているカメラを切替先へ `moveCameraTo` で引き継ぎます。ここが漏れると「切替後に東京へ戻る」バグとして見えます。

```kotlin
LaunchedEffect(runId) {
    if (!switchRunning) return@LaunchedEffect
    repeat(runTarget) { index ->
        delay(EDGE_SWITCH_INTERVAL_MS)
        useOpenMobileMaps = !useOpenMobileMaps
        switchesCompleted = index + 1
        totalSwitches += 1
    }
    switchRunning = false
}
```

### 2. オーバーレイ大量着脱

- Marker / Circle / Polyline / Polygon を一括 ON/OFF します。
- 負荷は 3 段階です。

| レベル | Marker | Circle | Polyline | Polygon | 合計 |
|---|---:|---:|---:|---:|---:|
| 軽量 | 80 | 16 | 12 | 8 | 116 |
| 中量 | 250 | 48 | 32 | 24 | 354 |
| 大量 | 600 | 120 | 80 | 60 | 860 |

- ON/OFF は `if (overlayEnabled)` でコンポジションから外すだけです。MapConductor 側の `LaunchedEffect(state)` が破棄され、登録解除が走ります。ここでヒープが戻らない場合は解放漏れの疑いがあります。

### 3. 現在ヒープメモリの表示

`Runtime.getRuntime()` の `totalMemory() - freeMemory()` を 1 秒ごとに読み、上限と使用率を表示します。

```kotlin
val runtime = Runtime.getRuntime()
val used = runtime.totalMemory() - runtime.freeMemory()
val max = runtime.maxMemory()
```

使用率 70% で「注意」、85% で「危険」に色を変えます。連続切替や着脱を繰り返したあとに単調増加が続くかを見ます。

### 4. エッジ座標ジャンプ

- 日付変更線の `+180°` / `-180°`
- Web Mercator の限界 `±85.05112878°`（極付近）

ジャンプ前に経度を `-180..180`、緯度を `±85.05112878` に正規化します。ピンクの `EDGE` ピンを置くので、線や面が日付変更線で折り返していないかを目視できます。

### 5. 画面回転・復帰シミュレーション

- 「回転」は `key(rotationGeneration)` で `MapView` の State を作り直し、保存しておいたカメラを再適用します。
- 「プロセス復帰」はプロバイダ・オーバーレイ・負荷・カメラを既定値に戻し、`MapView` を再構築します。
- 回転回数と復帰回数を表示するので、再生成後にヒープが初期値へ戻るかを確認できます。

### ユニットテスト

`EdgeCaseStressLogicTest.kt` に 15 件追加しました。Compose / Android API に依存しない純粋関数だけをテストしています。

- 5 回 / 10 回切替の順序と訪問回数
- 0 回・負数の境界
- 300ms 間隔のタイムライン
- 4 種類のオーバーレイ合計（116 / 354 / 860）
- 経度の ±180 / 190 / -190 / 540 / 360 / NaN
- 緯度の ±85.05112878 クランプ
- エッジ座標プリセットの範囲
- ヒープ使用率・空き・警告 / 危険の境界
- 上限を超えるヒープ値の正規化
- ヒープ表示文字列
- 回転でプロバイダ・オーバーレイ・カメラが保持されること
- プロセス復帰で既定値に戻ること
- プロバイダ index の負数ラップ

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

結果: 191 tests / 0 failures、`assembleDebug` BUILD SUCCESSFUL。

## 画面回転・復帰の落とし穴（E-37）

今回の横断調査で一番影響が大きかったのがこれです。既存のデモ画面は、状態をすべて `remember` で持っており、`rememberSaveable` も `onSaveInstanceState` も使っていません。

```kotlin
var useOpenMobileMaps by remember { mutableStateOf(false) }
var loadLevel by remember { mutableStateOf(StressOverlayLevel.MEDIUM) }
```

画面回転では Activity が再生成されるため、これらは初期値に戻ります。さらに `rememberMapLibreMapViewState` / `rememberOpenMobileMapsMapViewState` も作り直されるので、ネイティブ地図の再初期化コストと、登録解除漏れの両方を見る必要があります。

対策の基本形は次の 3 つです。

1. UI の設定値は `rememberSaveable` に移す。
2. ネイティブ MapView は `key(generation)` で明示的に作り直す。
3. 復元後に `moveCameraTo` でカメラを再適用する。`cameraPosition` は「適用済みの値」なので、復元直後に読んでも初期値のことがある。

```kotlin
var restoredCamera by rememberSaveable(stateSaver = CameraSaver) {
    mutableStateOf(EDGE_START_CAMERA)
}
key(rotationGeneration) {
    EdgeStressMap(
        restoredCamera = restoredCamera,
        // ...
    )
}
```

`MapCameraPosition` をそのまま `rememberSaveable` に入れるには `Saver` が必要です。緯度・経度・ズーム・ベアリング・チルトを `listSaver` で保存するのが現実的です。

## 本家 MapConductor への GitHub Issue テンプレート

以下をそのままコピーして使えます。`★` の付いた項目は、このテンプレートの「Summary」「Steps」「Expected」「Actual」を埋めるだけで Issue になります。

```markdown
---
name: Edge case / bug report
about: MapConductor のプロバイダ差・エッジケースを報告する
title: "[1.3.1] <short summary>"
labels: bug, needs-triage
---

## Summary

<!-- 1〜2 文で。例: MapLibre adapter returns Unknown for every capability even though controllers are implemented. -->

## Environment

- MapConductor version / BOM: 1.3.1
- Adapter: for-maplibre 1.3.1 / for-openmobilemaps 1.3.1
- Underlying SDK: MapLibre 13.4.1 / mapscore 4.0.0
- Android: API <level>, <device or emulator>
- Kotlin / AGP: 2.4.10 / 9.4.1
- Compose BOM: 2026.09.00

## Affected API

- `MapCapability.<name>` / `capabilityStatus()`
- `MarkerState` / `InfoBubble` / `HeatmapPoints` / `MapViewState`
- <!-- 該当するものに置き換え -->

## Steps to reproduce

1.
2.
3.

Minimal snippet:

```kotlin
// 10〜30 行程度の最小再現
```

## Expected behavior

<!-- 仕様としてどうなってほしいか。 -->

## Actual behavior

<!-- 実際のログ・スクショ・戻り値。 -->

```text
<!-- capabilityStatus, exception, logcat など -->
```

## Provider comparison

| Item | MapLibre | Open Mobile Maps |
|---|---|---|
| Reproduced | yes / no | yes / no |
| Declared capability | Unknown | Supported / Approximated / Unsupported |
| Visual difference | <!-- あり / なし --> | <!-- あり / なし --> |

## Workaround

<!-- アプリ側で回避できるなら書く。 -->

## Additional context

- Related demo: `EdgeCaseStressScreen.kt`（本リポジトリ）
- Related article: #2〜#26 の検証記事
- Screenshots / recordings:
```

### 報告時のチェックリスト

- [ ] MapConductor のバージョンとアダプタを書いた
- [ ] MapLibre / OMM の両方で試した（片方だけなら「未確認」と書く）
- [ ] `capabilityStatus()` の値と、実際の描画結果を分けて書いた
- [ ] 最小再現コードを 30 行以内にした
- [ ] 画面回転・プロセス復帰のどちらで起きたかを書いた
- [ ] 実機 / エミュレータの別を書いた（OMM は実機必須）
- [ ] スクショまたはログを添付した
- [ ] 回避策を書いた

## 回避策チートシート

| やりたいこと | 1.3.1 での正解 |
|---|---|
| Capability で分岐 | しない。実装クラス・戻り値・UiSettings で判定する |
| 吹き出しの投影可否 | `toScreenOffset()` が null かで判定する |
| 穴の中のタップ | 地図クリック側で Point-in-Polygon を自前実装する |
| 線・面のタップを透過 | `clickable = false` |
| 重ねた線の当たり判定 | 最寄りセグメントが勝つ。必要ならタップ側で切り替える |
| プロバイダ切替後のカメラ | 切替先の State に `moveCameraTo` する |
| 画面回転後の復元 | `rememberSaveable` + `key(generation)` + カメラ再適用 |
| オフライン制御 | MapConductor では不可。MapLibre SDK 直利用の別画面を作る |
| OMM のタイル URL | `{s}` / `{r}` を残さず、`a` など固定サブドメインにする |
| ヒートマップの点更新 | リストを差し替えるか `trackPointUpdates = true` |
| アニメーションの再落下 | `animation =` を付けず、`LaunchedEffect` から一度だけ `animate()` |
| 連続切替の検証 | 5 回 / 10 回を 300ms 間隔で回し、ヒープとカメラを同時に見る |

## 未検証・TODO

- [ ] 実機での 41 件の再現確認（特に OMM は OpenGL ES 3.2 対応端末が必要）
- [x] `EdgeCaseStressScreen` の代表スクリーンショット（MapLibre は `screenshots/demo-edge-case-stress.png`。OMM・大量オーバーレイ・±180°・極付近は実機撮影待ち）
- [ ] 連続切替 100 回・オーバーレイ着脱 50 回のヒープ推移グラフ
- [ ] `rememberSaveable` 対応を既存デモへ横展開する Issue の起票
- [ ] 本家 Issue への投稿（E-01 / E-24 / E-26 / E-35 を優先）
- [x] CatalogScreen への配線（全デモ登録済み。`EdgeCaseStressScreen` はデモ ID `edge-case-stress`）

## まとめ

- #2〜#26 の検証から、プロバイダ差・Capability 未宣言・タップ判定・ライフサイクル・ビルド環境まで **41 件** のエッジケースを整理しました。
- 特に危険なのは「未宣言を非対応と読み替える」「`clickable = true` が地図クリックを吸収する」「画面回転で `remember` の状態が消える」の 3 つです。
- 本家に出す価値が高いのは、Capability の未宣言、InfoBubble の同一マーカー衝突、`animation` の読み取り API、`mapViewHolder` の internal 固定です。
- ストレス画面と 15 件のテストで、連続切替・大量着脱・ヒープ・エッジ座標・回転復帰を再現できるようにしました。まずは手元で 5 回 / 10 回の切替と 860 枚の着脱を回し、ヒープが戻るかを見てください。

## 参考リンク

- [MapConductor（GitHub）](https://github.com/MapConductor)
- [MapConductor 日本語ドキュメント](https://docs-android.mapconductor.com/)
- [MapLibre Native](https://github.com/maplibre/maplibre-native)
- [Open Mobile Maps](https://github.com/openmobilemaps/maps-core)
- [本リポジトリの検証記事 #2〜#26](./)
