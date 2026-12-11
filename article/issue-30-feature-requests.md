<!--
タイトル: 【Android】MapConductor 1.3.1 に「これが標準で欲しい！」― 25ユースケースから洗い出した API ギャップ Top10 と Feature Request 集
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor
-->

# はじめに

MapConductor 1.3.1 を 25 本のユースケース（本リポジトリの Issue #2〜#26、デモ画面 25 本）で検証してきて、繰り返しぶつかったのが「動かない」ではなく **「動くけれど、毎回自作・回避・プロバイダ別の読み替えが必要」** という種類のギャップでした。

- `fitBounds` はアニメーションできないうえ、`padding` の意味がプロバイダで違う
- 座標変換（投影）は `MapViewState` 直下になく、準備完了を Compose が検知できない
- オフライン／タイルキャッシュの設定 API が公開されていない
- ダーク系のスタイルプリセットが両プロバイダとも無い
- 対応機能を知るための Capability 宣言が、MapLibre では 0/17 件しか無い

逆に言えば、GeoJSON のパース（#5）、ルート検索の通信（#18）、Exif の DMS 変換（#24）、スポット検索 UI（#19）のような **アプリ側の仕事はライブラリに要望しません**。本記事は「地図ライブラリとして標準で持つべきなのに、1.3.1 では足りなかったもの」だけを、出典 Issue 付きで Top 10 にまとめ、最後に本家へそのまま投稿できる Feature Request テンプレート集を付けたものです。

対象バージョンはすべて **MapConductor 1.3.1**（MapLibre 13.4.1 / Open Mobile Maps 4.0.0）。API シグネチャの提案はすべて「提案（未実装）」であり、既存 API の置き換えではなく互換性を保った追加を前提に書いています。

:::note info
このドラフトの位置づけ：検証は各 Issue 記事（`article/issue-*.md`）とデモ画面の実コードに基づきます。実機計測が未完了の項目（スクショ・フレーム時間など）は各出典記事の記録表が正本で、本記事では「ソース／AAR で確認できた事実」と「提案」を分けます。
:::

# 横断調査の方法と出典マップ

調査は次の 2 系統で行いました。

1. 記事横断：`article/issue-2-*.md` 〜 `article/issue-26-*.md` の全 25 本から、「自作した」「手動で転送した」「プロバイダごとに読み替えた」「既定値が違った」「公開 API から届かなかった」箇所を洗い出し
2. コード実測：デモ画面 25 本（`*Screen.kt`）を機械的に数えた定型の重複。たとえばプロバイダ切替時のカメラ引き継ぎ `LaunchedEffect(useOpenMobileMaps)` は 24 画面に同一文字列で存在し、残り 1 画面（`ProviderComparisonScreen.kt`）も `LaunchedEffect(provider)` という同趣旨の手書きです。全 25 画面が **State を 2 つ持ち、切替時にカメラをコピーする定型を手書き**しています

| Issue | ユースケース | 残ったギャップ（要約） | 本記事での扱い |
|---|---|---|---|
| #2 | バルクマーカー 1,000 件 | 進捗コールバック（`onAddProgress` 等）は 1.3.1 に無い。`MarkerState.id` 省略時の自動採番が衝突しうる | 次点（§12） |
| #3 | カスタムアイコン | `CircleIcon` のアンカーは左中央 `(0, 0.5)`。アイコンは最終的に Bitmap で、同一インスタンス再利用が前提。地域別グリフパックは BOM/Maven に無い | Top 8・9 |
| #4 | ヒートマップ | 点のその場更新は `trackPointUpdates = true` が必要（既定 false）。グラデーション色は Android `Color` の `Int` | 次点（§12） |
| #5 | GeoJSON レイヤー | クリックの自動登録が無く `processClick()` を手動転送。描画はラスター。`InfoBubble` は `MarkerState` 前提でフィーチャー単体に付けられない | Top 6 |
| #6 | GroundImage / RasterLayer | `tileSize` 既定 512 が地理院タイル（256）と合わない。`GroundImageState` に `visible` が無い | Top 8 |
| #7 | カメラとイベント | `fitBounds` に duration が無い。`padding` の単位がプロバイダで違う。カメライベントの発火仕様が非対称。`MapCameraPosition` の既定値は全て 0 | Top 2 |
| #8 | ドラッグと軌跡 | ドラッグは長押し開始（UI 側の明記が必要）。パラメータ版 `Polyline` は毎回新規 State になるため軌跡には State 版必須 | Top 8 |
| #9 | Polyline 詳細 | 便利版に `clickable` が無い。`onClick` 未設定でもタップを吸収する。タップ判定は `zIndex` でなく最近セグメント優先。`event.clicked` は線上の最近点で生タップ位置ではない | Top 6・8 |
| #10 | Polygon の穴 | 穴の中のタップは発火せず、分類（内／穴／外）は自前 Point-in-Polygon が必要。インライン版に `clickable` が無く `strokeWidth` 既定値が State 版と違う | Top 1・6・8 |
| #11 | Circle（ジオフェンス） | `Circle` の Capability 宣言が両プロバイダとも無い（Unknown）。`strokeWidth` 既定値が版によって違う。距離計算を自作 | Top 1・8・10 |
| #12 | InfoBubble | 同一マーカーへの複数登録は `marker.id` キーで潰し合う。枠パラメータは登録時固定。カスタム版に `GeoPoint` 版が無い | Top 6・次点 |
| #13 | クラスタリング | 標準モジュールは experimental で別依存。件数バッジに `CircleIcon`（ラベル無し）が使えない | Top 9・次点 |
| #14 | マーカーアニメーション | 標準は Drop / Bounce のみ。再生時間を変更できない。現在値は `getAnimation()` 関数。パルス・スムーズ移動は自作 | 次点（§12） |
| #15 | ダークモード | ダーク系プリセットが両プロバイダとも無い。定義の形が非対称。Open Mobile Maps 側テンプレートで `{s}` が置換されない | Top 5 |
| #16 | 投影オーバーレイ | 変換は `MapViewState` 直下になく `getMapViewHolder()` 経由。Holder は `State` ではないため準備完了で再コンポーズされない。例外／null の扱いがプロバイダで違う | Top 3 |
| #17 | 現在地追従 | 現在地レイヤーが無い。Fused → `LocationManager` フォールバック、権限 UI、精度円、追従解除を自作 | 次点（§12） |
| #18 | OSRM ルーティング | 通信・パース・フォールバックはアプリ側の仕事（要望しない）。ただし `fitBounds` の余白と `activeState` 選択は毎回書く | Top 2・7 |
| #19 | スポット検索シート | 検索 UI と状態コントローラはアプリ側の仕事（要望しない）。`remember` したコールバックの陳腐化に注意 | 次点（§12） |
| #20 | オフラインキャッシュ | キャッシュ／オフライン設定 API が非公開。`MapLibreMap` に届かない。Open Mobile Maps の 50 MiB は内部固定 | Top 4 |
| #21 | チルトとコンパス | コンパス描画と bearing 正規化は自作領域。擬似チルトは `Approximated` と正直に宣言されている（良い先例） | Top 1・10 |
| #22 | 計測ツール | ハバーサイン・球面面積・整形を自作。半径の定数が他画面と微妙に違う | Top 10 |
| #23 | 防災マップ | 最寄り探索はアプリ側の仕事（要望しない）。距離計算だけライブラリ共通化の対象 | Top 10 |
| #24 | フォトマップ | Exif DMS 変換はアプリ側の仕事（要望しない）。タイムライン総距離だけ距離計算を再利用 | Top 10 |
| #25 | プロバイダ比較 | Capability は MapLibre 0/17・OMM 8/17。スタイル入力とジェスチャー個別制御が非対称 | Top 1 |
| #26 | 再コンポーズ最適化 | `cameraPosition` を読む場所で再コンポーズ範囲が決まる。`MarkerState` やラムダの安定化を毎回手書き | Top 7・次点 |

# 欲しい機能 Top 10（優先度付き）

優先度の付け方：**P0** は「採用判断と正しさを左右する／公開 API からは実現できない」、**P1** は「ほぼ全画面で毎回書く定型・プロバイダ差で壊れる」、**P2** は「自作可能だが全利用者が同じ自作を繰り返す」です。

| 順位 | 要望 | 優先度 | 主な出典 |
|---|---|---|---|
| 1 | Capability 宣言を実装と一致させる（MapLibre 0/17 の解消） | P0 | #25 #10 #11 #12 #16 #8 |
| 2 | `fitBounds` の duration と padding 意味の統一 | P0 | #7 #13 #18 #22 #23 |
| 3 | 投影 API を `MapViewState` 直下へ＋地図準備完了を `State` 化 | P0 | #16 #12 |
| 4 | タイルキャッシュ／オフラインの抽象 API | P0 | #20 #25 |
| 5 | ダーク系スタイルプリセット標準搭載＋`{s}` テンプレート置換 | P1 | #15 |
| 6 | クリック配送の統一（レイヤー自動登録・生タップ位置・穴の分類） | P1 | #5 #9 #10 #11 |
| 7 | プロバイダ切替の統一コンポーネント＋Compose Preview 用 Fake State | P1 | 全 25 画面 #26 |
| 8 | インライン版と State 版の API パリティ（`clickable` / `visible` / 既定値） | P1 | #6 #9 #10 #11 |
| 9 | `CircleIcon` のラベル対応とアンカーの見直し | P2 | #13 #3 |
| 10 | ジオメトリ計算ユーティリティの core 公開（距離・方位・面積・内外判定） | P2 | #9 #10 #11 #17 #21 #22 #23 #24 #26 |

## 1. [P0] Capability 宣言を実装と一致させる

**出典**：#25（全面比較）、#10、#11、#12、#16、#8

**いま（1.3.1）**

- `MapCapability` は 17 種あるのに、MapLibre ドライバの宣言は **0/17**（全件 `Unknown`）、Open Mobile Maps は **8/17**（#25 で AAR の bytecode から実測）
- 実装はあるのに宣言が無い例：MapLibre の `PolygonHoles`（#10）、両プロバイダの `Circle`（#11）、MapLibre の `ScreenProjectionSync`（#12・#16）、MapLibre の `MarkerDrag`（#8 は OMM のみ宣言）
- コアの方針どおり `Unknown` は「非対応」と断定しないため、宣言を見て分岐するコードを書くと「動くはずの機能が消える」事故が起きます。結果、利用者は Capability を見ずに全プロバイダへ無条件で渡すか、プロバイダ名で分岐するしかなく、宣言 API の存在意義が薄れます

**理想の API（提案）**

```kotlin
// 1) 既存 17 Capability を、実装のあるドライバで全て宣言する（宣言 ≡ 実装のテストを CI に入れる）
// 2) 本記事の他項目で必要になる Capability を追加する
enum class MapCapability {
    // 既存 17 件 …（変更なし）
    MarkerAnimation,     // Drop/Bounce 等の再生可否（#14 の次点と連動）
    CameraAnimation,     // animateCamera の可否と方式（ネイティブ/自前補間）
    FitBoundsAnimation,  // fitBounds のアニメーション可否（Top 2）
    OfflineCache,        // キャッシュ制御・リージョン取得の可否（Top 4）
    TileCacheControl,    // ON/OFF・容量変更の可否（Top 4）
}
```

```kotlin
// 利用側は「既知の非対応」だけを分岐し、Unknown を非対応と混同しないヘルパーを公式提供する
val status = registry.capabilityStatus(MapCapability.CameraTilt)
if (status.isKnownUnsupported()) { /* 擬似表現にフォールバック */ }
// Unknown のときは「試して結果（戻り値）で判断」が公式推奨、とドキュメントに明記
```

**互換性・実装メモ**

- 宣言追加自体は後方互換です。既存実装に宣言を付ける作業が中心で、MapLibre 側は「宣言クラス（`OpenMobileMapsCapabilities` 相当）」の新設が要ります
- 受け入れ条件の提案：17 件 × 2 プロバイダのマトリクスをテストで固定し、Controller が存在するのに宣言が無いケースを fail させる。「宣言 reason 文字列」（#25 で確認した OMM の宣言には理由文がある）が両ドライバで読めること

## 2. [P0] `fitBounds` の duration と padding 意味の統一

**出典**：#7（本命）、#13、#18、#22、#23

**いま（1.3.1）**

```kotlin
// 1.3.1 の共通 API：アニメーション指定が無い
fun fitBounds(bounds: GeoRectBounds, padding: Int = 0)
```

- 両プロバイダとも即時フィットのみ。`moveCameraTo` には `durationMillis` があるのに、`fitBounds` だけアニメーションできない（#7）
- `padding: Int` の意味が違う：MapLibre は px そのまま、Open Mobile Maps はビューポート幅に対する割合へ変換し **上限 0.4 で頭打ち**（#7）。同じ `48` でも画面幅次第で余白が揃わない
- 利用側は「UI カードに隠れないよう 96px」など、プロバイダ差を前提にしたマジックナンバーを画面ごとに持つことになる（#18）

**理想の API（提案）**

```kotlin
// padding の解釈を全プロバイダで「px」に統一し、同一コードで同一の見た目にする
// （既存の MapPaddings 型を再利用し、左右上下を個別指定できる形にする）
fun fitBounds(
    bounds: GeoRectBounds,
    padding: MapPaddings = MapPaddings.Zero,
    durationMillis: Long = 0L,                 // 0 = 即時（既存挙動と互換）
    easing: CameraEasing = CameraEasing.EaseInOutCubic,
)

// 旧 Int 版は deprecated として残し、内部で px として委譲する
@Deprecated("Use fitBounds(bounds, padding: MapPaddings, durationMillis)")
fun fitBounds(bounds: GeoRectBounds, padding: Int = 0) =
    fitBounds(bounds, MapPaddings.all(px = padding))
```

**互換性・実装メモ**

- OMM 側は現行の `paddingPc` 変換を「px → 割合」へ内部変換するだけなので、公開意味を px に揃えても実装は可能。上限 0.4 の頭打ちは、仕様として残すなら上限を文書化し、超過時はクランプを明示する
- アニメーションは MapLibre のネイティブアニメーションと、OMM の自前フレーム補間（#7 で確認した方式）の両方に既存の受け口があるため、`animateCamera` 経路への相乗りで実現できます

## 3. [P0] 投影 API を `MapViewState` 直下へ＋地図準備完了を `State` 化

**出典**：#16（本命）、#12

**いま（1.3.1）**

- 緯度経度 ⇔ 画面座標の変換は `MapViewState` 直下には無く、`state.getMapViewHolder()` が返す Holder 経由でしか呼べない（#16）
- `getMapViewHolder()` はプロパティではなく **関数** で、`state.mapViewHolder` と書くとコンパイルエラーになる（実際に踏んだ、#16）
- Holder は `MutableState` ではないため、地図の非同期準備が終わっても Compose が検知できない。回避策として「Holder が現れるまで `withFrameNanos` で待って手動 tick を上げる」ループを書いた（#16）
- 失敗時の契約が非対称：MapLibre 実装は例外になり得る（`runCatching` なし）、OMM 実装は `null` を返す（#16）。利用側は両対応の `try/catch` を毎回書く
- 純数学フォールバック `WebMercatorScreenProjection` はチルトとパディングを無視する（#16）

**理想の API（提案）**

```kotlin
interface MapViewStateInterface<ActualMapView, ActualMap> {
    // 地図の準備完了を Compose State として公開する（再コンポーズのトリガーになる）
    val isMapReady: State<Boolean>

    // 変換を State 直下に公開し、失敗は全プロバイダで「例外でなく null」に統一する
    fun toScreenOffset(position: GeoPointInterface): Offset?
    fun fromScreenOffset(offset: Offset): GeoPoint?

    // 既存 Holder は内部実装として残し、公開面は State に一本化する
    val visibleRegion: VisibleRegion?   // 可視範囲も State 経由で読めると嬉しい
}
```

```kotlin
// 理想形の利用コード（クロスヘア中央の緯度経度、#16 のデモがこれだけで済む）
val camera = state.cameraPosition              // MutableState なので読むだけで追従
val ready = state.isMapReady.value             // 準備完了で自動再コンポーズ
val centre = centreOffset?.let { state.fromScreenOffset(it) }
```

**互換性・実装メモ**

- 既存の Holder 経由 API は deprecated として残せます。内部では State のメソッドが Holder へ委譲する形です
- `WebMercatorScreenProjection` のフォールバックは、チルト／パディング対応の有無を KDoc に明記するか、対応版の提供を検討してください（#16 の「その他の紛らわしい名前」表のような切り分け資料があると助かります）

## 4. [P0] タイルキャッシュ／オフラインの抽象 API

**出典**：#20（本命）、#25

**いま（1.3.1）**

- `MapViewState` の公開面にキャッシュ設定は無く、ON/OFF も容量変更もできない（#20）。生の `MapLibreMap` は `internal` 相当で届かない
- MapLibre SDK 側には `OfflineManager`、`setTileCacheEnabled`、ambient cache 上限変更など一式あるのに、MapConductor 経由では呼べない（#20）
- Open Mobile Maps 側は `DataLoader`（`cacheDir`、50 MiB）がコンポーザブル内部で固定生成され、容量変更の受け口が無い（#20）
- 擬似オフラインの `MapLibre.setConnected` も MapLibre 専用で、画面離脱時に必ず戻す処理を利用側が持つ必要がある（#20）

**理想の API（提案）**

```kotlin
// core に共通インターフェースを置き、プロバイダ側が実装する（未対応なら Capability で宣言）
interface TileCacheController {
    var isTileCacheEnabled: Boolean
    var maxCacheSizeBytes: Long                 // MapLibre=ambient cache、OMM=ディスク上限
    suspend fun clearCache()
    suspend fun currentCacheSizeBytes(): Long

    // オフラインリージョンの取得・進捗・キャンセル
    fun downloadRegion(
        bounds: GeoRectBounds,
        minZoom: Double,
        maxZoom: Double,
    ): Flow<OfflineDownloadProgress>
    suspend fun cancelDownload(regionId: String)
    suspend fun deleteRegion(regionId: String)

    // 強制接続状態（null = 自動検知）。未対応プロバイダでは Capability=Unsupported
    var forcedConnectionState: Boolean?
}

val state: MapViewStateInterface<*>
val cache: TileCacheController? = state.tileCacheController  // null は「このプロバイダ未対応」
```

**互換性・実装メモ**

- プロバイダ固有の既定値（MapLibre ambient cache 50MB / `filesDir`、OMM 50 MiB / `cacheDir`）は現行のまま初期値とし、公開 API は「変えられるようにする」ことだけが要求です（#20 の調査表がそのまま実装仕様になります）
- `LocalTileServer` はベースマップのキャッシュではない旨（#20）はドキュメントで明示すると、早合点の問い合わせを減らせます

## 5. [P1] ダーク系スタイルプリセット標準搭載＋`{s}` テンプレート置換

**出典**：#15（本命）

**いま（1.3.1）**

- MapLibre 9 プリセットは全てライト／モノクロ、Open Mobile Maps 3 プリセットは全てライト系で、**ダーク系がどちらにも無い**（#15）。ダークにするには利用者がプロバイダごとに別形式（GL スタイル JSON の URL／ラスタータイルテンプレート）でカスタム定義するしかない
- OMM のテンプレート置換は `{z}` `{x}` `{y}` のみで、`{s}`（サブドメイン）を含めるとそのままリクエストされて全タイルが 404 になる（#15）
- 「OS 連動でスタイルを変える」機能は無く、実効テーマの決定と両 State への適用、オーバーレイ配色の切替までアプリ側の責務（#15）

**理想の API（提案）**

```kotlin
// 1) 両プロバイダにダークプリセットを公式同梱する（帰属要件を満たす公開スタイルから選定）
MapLibreDesign.DarkMatter          // 例：CARTO dark-matter-gl-style
OpenMobileMapsDesign.DarkAll       // 例：CARTO dark_all（ラスター）

// 2) 全 Design に明暗区分を持たせる（テーマ連動のコードが分岐なしで書ける）
interface MapDesign {
    val id: String
    val isDark: Boolean
}

// 3) OMM テンプレートでサブドメインを展開できるようにする
OpenMobileMapsDesign(
    id = "dark-all",
    tileUrlTemplate = "https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
    subdomains = listOf("a", "b", "c", "d"),   // 追加フィールド、未指定時は従来動作
)
```

**互換性・実装メモ**

- プリセット追加と新フィールドは後方互換です。公開スタイルの URL と帰属表示（`attributionRules`）は利用規約の確認が前提になるため、選定根拠と帰属文言をドキュメントに残してください
- ローカル `asset://` スタイル JSON が読めるかどうかは #15 で未検証のままです。読めるなら仕様として明記し、読めないならその旨を明記してください

## 6. [P1] クリック配送の統一（レイヤー自動登録・生タップ位置・穴の分類）

**出典**：#5、#9、#10、#11、#12

**いま（1.3.1）**

- `MapView` のクリックスロットは 1 つしかなく、GeoJSON レイヤーのタップ判定は `GeoJSONLayerState.processClick()` を利用側が手動転送する前提（#5）。転送を忘れると何も起きない
- イベントで受け取れる位置は「線上の最近点」（`event.clicked`）であり、**タップされた生の緯度経度**ではない（#9）。しかもオーバーレイにヒットすると `onMapClick` は来ないため、両者を組み合わせられない
- ポリゴンの穴の中をタップしても `onClick` は発火せず、穴／内／外の分類は利用側が自前の Point-in-Polygon を書くしかない（#10）
- ヒット優先順は種別固定（マーカー → Circle → GroundImage → Polyline → Polygon）で、`zIndex` は描画順にしか効かない（#9）。円の内側タップを地図へ通すには `clickable = false` の回避策が要る（#11）
- `InfoBubble` は `MarkerState` 前提のため、GeoJSON フィーチャー単体には付けられず、ダミーマーカーを作るのが現実解（#5）。座標直接版にカスタム版が無い（#12）

**理想の API（提案）**

```kotlin
// レイヤー側にコールバックを渡すだけで自動登録され、手動転送が不要になる
GeoJSONLayer(
    state = layerState,
    features = features,
    onFeatureClick = { feature, event ->
        // event.rawTapPoint … 利用者が実際にタップした地点
        // event.hitPoint    … 判定に使われた線上の最近点など
    },
)

// オーバーレイのイベントに生タップ位置と判定位置の両方を持たせる
data class OverlayTapEvent(
    val rawTapPoint: GeoPoint,   // 追加
    val hitPoint: GeoPoint,      // 従来の clicked 相当を改名 or 併記
)

// 穴の中の判定を公式に提供する（Top 10 と連携）
enum class PolygonAreaResult { INSIDE, IN_HOLE, OUTSIDE }
fun PolygonState.classify(point: GeoPointInterface): PolygonAreaResult

// 座標直接のカスタム吹き出し（ダミーマーカー不要）
// 既存の InfoBubbleCustom(marker, ...) に加えて:
InfoBubbleCustom(position = geoPoint, tailOffset = ...) { /* content */ }
```

**互換性・実装メモ**

- 自動登録は既存の `processClick()` を内部で呼ぶ形にすれば互換性を保てます。手動転送コードはそのまま動き続けます
- ヒット優先順を変更する場合はオプション（例：`tapPriority = TapPriority.ByZIndex`）として追加し、既定は現行仕様のままにしてください

## 7. [P1] プロバイダ切替の統一コンポーネント＋Compose Preview 用 Fake State

**出典**：全 25 デモ画面の定型重複、#16（Holder の tick 回避策）、#26（安定化の手書き）、#20・#25（「@Preview から開く」運用）

**いま（1.3.1）**

- プロバイダ切替は「State を 2 つ `remember` ＋ `LaunchedEffect` でカメラコピー ＋ `if` で表示先切替」を全画面で手書きする定型。機械集計でも 25 画面すべてに同趣旨のコードがあり、`activeState` の選択も 13 画面で書き直している
- 切替時のカメラ引き継ぎは各画面の責務なので、書き忘れると中心が初期位置に戻る事故が起きやすい
- デモ画面 **25 本すべてに `@Preview` が無い**（執筆時点）。現在は 38 デモが `CatalogScreen` に登録済みだが、`@Preview` を備えるのは `PreviewSafeMapScreen` など一部だけで、「一時的にエントリを差し替える」運用が残っている。`MapView` 本体はネイティブ描画のため Preview には載らないとしても、**周囲の UI（パネル・吹き出し・凡例）を Preview で確認する手段が無い**

**理想の API（提案）**

```kotlin
// 1) プロバイダ切替とカメラ引き継ぎをライブラリが持つ統一コンポーネント
@Composable
fun MapConductorMapView(
    provider: MapProvider,                        // MAPLIBRE / OPEN_MOBILE_MAPS
    initialCamera: MapCameraPosition,
    modifier: Modifier = Modifier,
    onMapClick: (GeoPoint) -> Unit = {},
    content: @Composable MapViewScope.() -> Unit,
)

// 内部で両 State を保持し、provider 変更時にカメラを引き継ぐ（利用側の LaunchedEffect 不要に）

// 2) Preview / テスト用の Fake State（タイルは描かず、カメラ呼び出しと選択状態だけを記録する）
class FakeMapViewState(initialCamera: MapCameraPosition) : MapViewStateInterface<*> {
    var lastFitBounds: GeoRectBounds? = null
    var lastMoveCameraTo: MapCameraPosition? = null
    // toScreenOffset/fromScreenOffset は WebMercator 近似で返す（Top 3 と連携）
}

@Preview
@Composable
private fun MyScreenPreview() {
    MapPreview(initialCamera = INITIAL_CAMERA) { /* パネルや吹き出しだけを確認 */ }
}
```

**互換性・実装メモ**

- 既存の `MapLibreMapView` / `OpenMobileMapsMapView` はそのまま残し、統一コンポーネントは追加 API とします。プロバイダ固有のパラメータ（デザイン等)は `MapLibreMapView` 側に委譲する形で吸収してください
- Fake State は「地図タイルの描画」ではなく「周囲 UI のプレビューとカメラ命令の記録」が目的であることを明記してください。テストライブラリ（`debugImplementation` / preview artifact）としての提供も選択肢です

## 8. [P1] インライン版と State 版の API パリティ

**出典**：#6、#9、#10、#11、#3

**いま（1.3.1）**

| 図形 | 不一致の例 |
|---|---|
| Polyline | 便利版（points 版・bounds 版）に `clickable` 引数が無い。タップ制御したい場合は State 版必須（#9） |
| Polygon | インライン版に `clickable` が無い。`strokeWidth` の既定値がインライン版 1.dp と State 版 2.dp で違う（#10） |
| Circle | `strokeWidth` の既定値が State 版 1.dp とインライン版 2.dp で違う（#11） |
| GroundImage | `RasterLayerState` には `visible` があるのに `GroundImageState` に無い。表示切替は呼び出し自体の有無で行う（#6） |
| Marker | 現在値の読み取りがプロパティでなく `getAnimation()` 関数（#14） |

「同じ図形なのに、書き方で既定値と使えるパラメータが変わる」のは、ドキュメントと実際のコードの両方で混乱の元になります。軌跡のように毎フレーム更新する用途では State 版が必須なのに（#8）、初学者は便利版から入って壁に当たります。

**理想の API（提案）**

```kotlin
// 原則：インライン版のパラメータ集合と既定値は State 版と完全一致させる
Polyline(
    points = points,
    strokeColor = strokeColor,
    strokeWidth = strokeWidth,
    geodesic = geodesic,
    clickable = clickable,     // 追加：State 版と同一パラメータ
    zIndex = zIndex,
    id = id,
)
Polygon(points = points, holes = holes, clickable = clickable, /* …既定値は State 版に統一… */)
GroundImage(bounds = bounds, image = drawable, visible = visible, /* 追加 */)

// MarkerState の現在値もプロパティで読めるようにする（getAnimation() は互換のため残す）
val current: MarkerAnimation? = markerState.animation
```

**互換性・実装メモ**

- 既定値の統一は見た目が変わる破壊的変更になりうるため、次メジャーでの deprecation 経路を提案します。パラメータ追加自体は後方互換です
- 受け入れ条件の提案：「State 版の全パラメータがインライン版にも存在する」ことを API レビュー観点として明文化し、KDoc の既定値表を両版で共有する

## 9. [P2] `CircleIcon` のラベル対応とアンカーの見直し

**出典**：#13（本命）、#3

**いま（1.3.1）**

- `CircleIcon`（icons モジュール）にラベル指定が無いため、クラスタの件数バッジは円形のままでは作れず、ピンの `ColorDefaultIcon(label = …)` で代用するしかない（#13。標準の `marker-clustering` モジュールも同じ代用をしている）
- `CircleIcon` のアンカーは左中央 `(0, 0.5)` で、座標の右に寄って表示される。図形の位置ずれに見える（#3）

**理想の API（提案）**

```kotlin
CircleIcon(
    fillColor = Color.Red,
    strokeColor = Color.White,
    strokeWidth = 2.dp,
    iconSize = 48.dp,
    label = "42",                       // 追加：件数バッジ等に使う中央ラベル
    labelColor = Color.White,           // 追加
    labelTextSize = 14.sp,              // 追加
    anchor = Offset(0.5f, 0.5f),        // 追加：既定を「円の中心」に。旧挙動は deprecated コンストラクタに残す
)
```

**互換性・実装メモ**

- ラベル追加は後方互換です。アンカー既定値の変更は表示が変わるため、新コンストラクタの追加で対応し、旧コンストラクタは deprecated とする移行を提案します
- アイコン全般については、アンカーと `infoAnchor` の既定値一覧をドキュメント表として公開してください（#3 の表がそのまま仕様書になります）。プロパティのハッシュでキャッシュされるため、利用側は同一インスタンスの再利用が前提になる点も明記を（#3・#11）

## 10. [P2] ジオメトリ計算ユーティリティの core 公開

**出典**：#9、#10、#11、#17、#21、#22、#23、#24、#26

**いま（1.3.1）**

利用者が距離・方位・面積・内外判定を毎回自作しています。実コードの集計でも、ハバーサイン距離の実装が少なくとも 7 ファイル（`CircleGeofenceScreen.kt`、`CurrentLocationLogic.kt`、`DisasterMapLogic.kt`、`DragAndTrackScreen.kt`、`MeasureToolLogic.kt`、`OsrmRoutingScreen.kt`、`PolylineAdvancedScreen.kt`）に重複し、**地球半径の定数まで揃っていません**（6,371,000 / 6,371,008.8 / 6,378,137 m）。加えて:

- ライブラリ側に距離計算 API は確認できないため（内部の `DistanceResult` はヒット判定用）、表示用距離は自作になる（#9）
- ポリゴンの穴の分類（Top 6 と連携）、面積（球面過剰）、方位の正規化、経度のラップも各画面で自作（#10、#21、#22、#26）

**理想の API（提案）**

```kotlin
// core のジオメトリユーティリティ（Compose 非依存の純粋関数として公開）
fun GeoPointInterface.distanceTo(other: GeoPointInterface): Double        // 球面距離（m）、半径定数を文書化
fun GeoPointInterface.bearingTo(other: GeoPointInterface): Double         // 初期方位（度、0〜360）
fun GeoPointInterface.destination(distanceMeters: Double, bearingDegrees: Double): GeoPoint

fun normalizeBearingDegrees(degrees: Double): Double                      // 0〜360 へ
fun normalizeLongitudeDegrees(longitude: Double): Double                  // -180〜180 へ

// GeoRectBounds の生成を一手に担うファクトリ（空の箱＋extend の定型を解消）
GeoRectBounds.of(points: Collection<GeoPointInterface>): GeoRectBounds

// 面積と内外判定（Top 6 の classify と共通実装にする）
fun List<GeoPointInterface>.sphericalAreaSquareMeters(): Double
enum class PointInPolygonResult { INSIDE, IN_HOLE, OUTSIDE }
fun PolygonState.classify(point: GeoPointInterface): PointInPolygonResult
```

**互換性・実装メモ**

- すべて新規の純粋関数なので互換性リスクはありません。方式（球面近似／WGS84 測地線）の選択肢と既定値を KDoc に明記し、ライブラリ内部の判定（例：円のタップ判定や `geodesic` 補間）が使う方式と揃えることを推奨します
- 既存デモの自作実装はこの API へ寄せられるため、上記の重複 7 実装がその受け入れテストになります

# 次点（Top 10 の外だが出典のある要望）

優先度は Top 10 より低く、各 1 ユースケース中心のため独立 Issue で追えるものです。

### マーカーアニメーションの拡張（#14）

- 標準は Drop / Bounce の 2 種のみ。パルス・フェード・回転・座標補間移動は自作（パルスは `CircleState` リング、移動は `withFrameNanos`＋イージング）だった
- 再生時間は `MarkerState` から変更できず、既定は Drop 300ms / Bounce 2000ms。再生中は元のマーカーが隠れる。再登録で再再生される

```kotlin
// 理想形：アニメーション仕様を State ごとに指定できる
MarkerState(
    animation = MarkerAnimationSpec(
        type = MarkerAnimation.Pulse,   // Drop / Bounce / Pulse / Fade
        durationMillis = 600,
        repeatCount = -1,               // パルス等の繰り返し
    ),
)
markerState.animateTo(destination, durationMillis = 1_200, easing = Easing.EaseInOutCubic)
```

### InfoBubble のリアクティブ化（#12）

- 同一マーカーへの複数登録は `marker.id` キーで潰し合う。枠パラメータ（色・角丸等）は登録時に固定され、同じマーカーのまま変えても再登録されない
- カスタム版（`InfoBubbleCustom`）に座標直接版が無い（Top 6 で提案済み）

```kotlin
// 理想形：パラメータ変更で自動的に再登録される（登録キーは Composable の位置で管理）
InfoBubble(
    marker = marker,
    bubbleColor = bubbleColor,   // 変更がそのまま追随する
) { /* content は従来どおりライブ追随 */ }
```

### 現在地レイヤーの標準モジュール（#17）

- 位置取得は Fused → `LocationManager` フォールバック、権限ガイド、精度円（`CircleState`）、追従モードの解除判定を自作した
- 権限まわりはアプリ側の責任が大きいため、**オプトインの実験モジュール**として「取得結果を `State` に流すだけ」の形を提案します（権限 UI は持たない）

```kotlin
// 例：位置 fix を State に流す薄い層（精度円とマーカーは利用側が既存 State で描く）
val locationState = rememberCurrentLocationState(
    minTimeMillis = 2_000,
    fallbackToLocationManager = true,
)
val fix = locationState.currentFix   // 権限が無ければ null。アプリ側でガイドを出す
```

### カメライベント仕様の保証と Flow 化（#7）

- `onCameraMoveStart` / `onCameraMoveEnd` の発火元そのものがプロバイダで違い、プログラム移動では開始イベントが出ない、終了が二重に数えられうる、といった非対称がある（#7）
- `onCameraMove` の回数（OMM は 1 秒に 388 回通知を間引く実装）に依存する処理はプロバイダを替えると頻度が変わる前提が必要

```kotlin
// 理想形：開始/移動/終了の意味を保証した Flow を併せて提供する（コールバックは互換のため残す）
val cameraEvents: Flow<MapCameraEvent>   // Started / Moved / Ended（プログラム移動でも一貫して発生）
```

### バルク Markers の進捗コールバックと安定 id（#2）

- 最新資料にある `onAddStart` / `onAddProgress` / `onAddEnd` は 1.3.1 に無い（資料と版のずれ）。1,000 件追加の完了検知手段がログ頼みだった
- `MarkerState.id` を省略すると位置などのハッシュから自動採番され、同位置で衝突しうる。明示を推奨する根拠を KDoc に

### クラスタリングの安定版への昇格（#13）

- `marker-clustering` は experimental として案内される別モジュール。自作版で省いた要素（デバウンス／ヒステリシス、アニメーション、同一点展開）を標準版が持つことは確認済みのため、安定版としての API 凍結保証が欲しいところです

### GeoJSON／Heatmap のスタイル色を Compose `Color` で受け付ける（#5、#4）

- GeoJSON のスタイル解決と Heatmap グラデーションは Android `Color` の `Int`（ARGB）で渡す仕様。Compose 側の `Color` と型が合わず変換が毎回必要だった。オーバーロード追加で吸収できます

### 再コンポーズ最適化ヘルパー（#26、#19）

- `cameraPosition` を読む場所で再コンポーズ範囲が決まるため、リーフへの閉じ込め・`remember` による `MarkerState` 安定化・`derivedStateOf` でのズーム帯化を全画面で手書きした
- Top 7 の統一コンポーネントが「カメラコピーをライブラリ側に持つ」形になれば、この定型の多くは消えます。残る分については、公式ドキュメントに「カメラを読むのはリーフに閉じ込める」チェックリストを載せてください

# Feature Request テンプレート集

本家へ投稿する場合は、**1 要望 1 Issue** が原則です（Top 1 の Capability のようにモジュール横断のものは、起点リポジトリに投稿して他リポジトリへリンクする形が安全です）。テンプレートは英語版を正とし、日本語版はその鏡写しとして用意しました。

## 投稿前のチェック

- [ ] 対象バージョンを明記する（本記事の検証はすべて 1.3.1）
- [ ] 現在の挙動は「出典」付きで書く（本リポジトリなら Issue 番号と画面ファイル名、AAR／ソースの確認箇所）
- [ ] 提案 API は Kotlin のシグネチャで書く
- [ ] 自分のワークアラウンド（コード）を確認できる形で添える
- [ ] 互換性への影響（追加のみ／既定値変更／非推奨化）を一言書く

## 英語テンプレート（そのまま投稿用）

````markdown
## Summary

<One-sentence request. Example: "Add duration/animation support to fitBounds() and unify the meaning of padding across providers.">

## Motivation / use case

<What you are building and why the current API is not enough.
Link a demo or code if possible.>

## Current behavior (MapConductor 1.3.1)

- <Current signature and behavior, including any provider differences.>
- <Source of this finding: AAR / tagged source / demo screen, with links.>

## Proposed API

```kotlin
// <Proposed Kotlin signature. Keep existing overloads working where possible.>
```

## Workarounds tried

<What you wrote in your app instead, e.g. computing the target zoom yourself and calling moveCameraTo(durationMillis = …).>

## Compatibility

<Additive only / default-value change / deprecation path — state the impact.>

## Acceptance criteria

- [ ] <Observable behavior that proves the request is fulfilled, on both providers where relevant.>
- [ ] <KDoc / documentation updates needed.>

## References

- Demo implementation / investigation notes: <link>
````

## 日本語テンプレート（そのまま投稿用）

````markdown
## 概要

<1 文で要望を書く。例：「fitBounds に duration を追加し、padding の意味を両プロバイダで統一してほしい」>

## 動機・ユースケース

<何を作っていて、なぜ現行 API では足りないか。可能ならデモやコードへのリンクを付けます>

## 現在の挙動（MapConductor 1.3.1）

- <現在のシグネチャと挙動（プロバイダ間の違いがあれば併記）>
- <確認箇所：AAR／タグ付きソース／デモ画面とリンク>

## 提案する API

```kotlin
// <提案する Kotlin シグネチャ。既存オーバーロードは可能な限り活かします>
```

## 試したワークアラウンド

<代わりに書いたコードを添えます。例：目標ズームを自前計算して moveCameraTo(durationMillis = …) で代用>

## 互換性

<追加のみ／既定値変更／非推奨化のいずれかと影響範囲を書きます>

## 受け入れ条件

- [ ] <要望が満たされたことを示す観察可能な挙動（該当すれば両プロバイダで）>
- [ ] <必要な KDoc／ドキュメント更新>

## 参考

- デモ実装・調査メモ：<リンク>
````

## 記入済み例：Top 2「fitBounds の統一」（英語）

上記テンプレートに Top 2 の内容を入れた、投稿可能な形の例です。

````markdown
## Summary

Add `durationMillis` to `fitBounds()` and unify the meaning of `padding` across MapLibre and Open Mobile Maps.

## Motivation / use case

I build screens that show several points at once (saved spots, routes, measurements)
and call `fitBounds()` to frame them. Two problems appear every time:

1. The fit is always instant — I cannot animate it like `moveCameraTo()` calls.
2. The same `padding` value looks different per provider, so I keep per-provider magic numbers.

## Current behavior (MapConductor 1.3.1)

- `fitBounds(bounds: GeoRectBounds, padding: Int = 0)` — no duration parameter.
- MapLibre passes `padding` to `newLatLngBounds` as pixels.
- Open Mobile Maps converts it to a ratio of the viewport width, capped at 0.4:
  `paddingPc = (padding / viewportWidth).coerceIn(0f, 0.4f)`.

## Proposed API

```kotlin
fun fitBounds(
    bounds: GeoRectBounds,
    padding: MapPaddings = MapPaddings.Zero,
    durationMillis: Long = 0L,
    easing: CameraEasing = CameraEasing.EaseInOutCubic,
)
```

The existing `fitBounds(bounds, padding: Int)` can remain as a deprecated delegate
that treats the Int as pixels on both providers.

## Workarounds tried

Computing the target zoom from the bounds myself and using
`moveCameraTo(camera, durationMillis = 800)`, which loses the exact fit
behavior (padding, aspect ratio) of each provider's native fit.

## Compatibility

Additive if the Int overload is kept. Unifying `padding` to pixels changes the
visual result on Open Mobile Maps for existing callers, so it should be called
out in release notes (or the Int overload can keep its current meaning and the
new overload defines pixels explicitly).

## Acceptance criteria

- [ ] `fitBounds(bounds, padding = …, durationMillis = 800)` animates on both providers.
- [ ] The same padding produces the same visual margin on both providers.
- [ ] The unit and any clamping of `padding` are documented in KDoc.

## References

- Investigation: CameraEvents demo (Issue #7 family, four preset points inside one screen)
- Related screens reusing the same call: clustering "show all", route overview, measure tool "show all"
````

## Top 10 の投稿用タイトル案（英語／日本語）

1 要望 1 Issue で投稿する際のタイトル候補です。本文は上記テンプレートに各 Top 項目の「いま」「理想の API」「受け入れ条件」を転記してください。

| # | English | 日本語 |
|---|---|---|
| 1 | Declare all implemented capabilities on the MapLibre driver (currently 0/17) | MapLibre ドライバで実装済み Capability を全て宣言する（現在 0/17） |
| 2 | Add duration to fitBounds() and unify padding semantics across providers | fitBounds() に duration を追加し、padding の意味をプロバイダ間で統一する |
| 3 | Expose screen projection on MapViewState and publish map-ready as Compose State | 座標変換を MapViewState 直下へ公開し、地図準備完了を Compose State として公開する |
| 4 | Add a common tile cache / offline region API (cache size, download, forced connection) | タイルキャッシュ／オフラインリージョンの共通 API（容量・取得・強制接続状態）を追加する |
| 5 | Ship dark style presets for both providers and support {s} subdomain expansion in tile templates | 両プロバイダ向けダークプリセットを標準搭載し、テンプレートで {s} サブドメイン展開に対応する |
| 6 | Unify tap dispatch: auto-register layer clicks, expose the raw tap point, and provide hole classification | クリック配送を統一する（レイヤーの自動登録、生タップ位置の公開、穴の内外分類の提供） |
| 7 | Provide a provider-switching MapView composable with automatic camera handover, plus a Preview fake state | カメラ引き継ぎ付きのプロバイダ切替コンポーネントと Preview 用 Fake State を提供する |
| 8 | Align inline composables with State classes (clickable, visible, and default values) | インライン版と State 版の API を揃える（clickable、visible、既定値） |
| 9 | Add label support and center anchoring to CircleIcon | CircleIcon にラベル対応と中心アンカーを追加する |
| 10 | Publish geometry utilities in core (distance, bearing, area, point-in-polygon) | 距離・方位・面積・内外判定などのジオメトリユーティリティを core に公開する |

# まとめ

- 25 本の検証で繰り返し出たギャップは「機能が無い」より **「プロバイダ間で意味が違う」「公開面の置き場所が分かりにくい」「同じ定型を全画面で書く」** の 3 種類でした。Top 10 はこの順に効きます
- 最優先で投稿すべきは Top 1〜4 です。Capability の一致（1）は他の分岐コードの前提になり、`fitBounds` の統一（2）と投影の直下公開（3）は全画面のカメラ／オーバーレイコードに効き、オフライン抽象化（4）は公開 API からは実現できない唯一のブロックです
- 逆に、ルーティング（#18）・Exif 変換（#24）・検索 UI （#19）のようなアプリ側の仕事は要望しませんでした。「ライブラリに寄せる価値がある定型かどうか」で線を引いています
- 提案シグネチャはすべて互換性を保った追加を前提にしています。既定値の意味が変わるもの（Top 2 の padding、Top 8 の既定値統一、Top 9 のアンカー）は、非推奨化の経路で段階的に移す形を各項目に明記しました

# 動作確認

本記事はドキュメントのみの変更です（コードの編集なし）。

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
```

- 追加したファイル：`article/issue-30-feature-requests.md`（本ファイル）
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 出典：`article/issue-2-bulk-markers.md` 〜 `article/issue-26-recomposition-opt.md` の全 25 本、および `app/src/main/java/com/example/mapconductorprc/demos/` 配下のデモ画面 25 本の実コード集計

# 参考

- 本リポジトリの各 Issue 記事：`article/issue-*.md`（#2〜#26、各記事の末尾に 1.3.1 ソース／AAR の確認箇所を出典として記載）
- MapConductor（GitHub 組織）：https://github.com/MapConductor
- MapConductor 日本語ドキュメント：https://mapconductor.com/ja/get-started/
- MapLibre Native：https://github.com/maplibre/maplibre-native
- Open Mobile Maps：https://github.com/openmobilemaps/maps-core
