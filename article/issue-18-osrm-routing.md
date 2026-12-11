<!--
タイトル: 【Android】API キー不要の OSRM でルート検索して MapConductor にナビ風表示する
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, OSRM
-->

# はじめに

「2地点の経路を地図に出したい」だけなら、API キーの登録なしで試せる OSRM（Open Source Routing Machine）の公開デモサーバーが便利です。この記事では `router.project-osrm.org` に `HttpURLConnection` で問い合わせ、返ってきた GeoJSON のポリライン・距離・所要時間を MapConductor 1.3.1 の `Polyline` / `Marker` で描くサンプルを作りました。

画面 `OsrmRoutingScreen.kt` の内容は次のとおりです。

- **プリセット経路**: 東京駅→渋谷駅、東京駅→浅草寺、渋谷駅→新宿駅
- **地図タップ指定**: 「出発地をタップ」「目的地をタップ」を押してから地図をタップすると、任意の2地点で再検索
- **ナビ風の表示**: 白い縁取り＋青い本線のポリライン、出発（緑・「発」）／到着（赤・「着」）マーカー、距離・所要時間カード、Bounds フィット
- **フォールバック**: 通信できないときは直線補間の概算経路を表示し、取得元とエラー理由を画面上に出す
- MapLibre ↔ Open Mobile Maps の切り替えとカメラ位置の引き継ぎ

<!-- スクリーンショット: 代表カットは screenshots/demo-osrm-routing.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![東京駅→渋谷駅のルート表示（MapLibre・エミュレータ撮影）](screenshots/demo-osrm-routing.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

:::note warn
OSRM の公開デモサーバーは「とりあえず試す」ためのものです。SLA はなく、IP 単位のレート制限や予告ない停止があり得ます。本番・業務利用では自前ホスト（または SLA のあるルーティングサービス）に切り替えてください。この記事のコードもデモ用途です。
:::

:::note info
このドラフトの時点で、ビルドとユニットテスト（URL 組み立て・JSON パース・表示フォーマット・フォールバック）の成功は確認済みですが、実機でのスクショと、公開サーバーの応答を使った表示確認は未実施です。末尾の記録表を埋めてから公開してください。
:::

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/OsrmRoutingScreen.kt`
テスト: `app/src/test/java/com/example/mapconductorprc/demos/OsrmRouteParserTest.kt`

# OSRM の Route API とは

OSRM は OpenStreetMap のデータから経路探索するオープンソースのエンジンです。HTTP API は次の形で叩きます。

```text
GET https://router.project-osrm.org/route/v1/driving/{lon},{lat};{lon},{lat}?overview=full&geometries=geojson
```

押さえておきたい点は3つです。

1. **座標は `lon,lat` の順**。GeoJSON と同じ順序で、緯度経度の逆順ではありません。日本なら `139.767125,35.681236` のように経度が先です
2. **地点はセミコロン区切り**。2地点なら `{lon},{lat};{lon},{lat}`。3地点以上を渡すと、その順に経由する経路になります
3. **プロファイルは URL に入る**。公開デモサーバーは `driving` が基本です（`walking` / `cycling` は自前ホストでデータを用意した場合のもの）

## クエリパラメータ

この画面で使っているのは次の4つです。

| パラメータ | 値 | 意味 |
|---|---|---|
| `overview` | `full` | 経路全体のポリラインを返す（`simplified` は簡略化、`false` は返さない） |
| `geometries` | `geojson` | ジオメトリを `[lon, lat]` の配列で返す（`polyline` にすると Google 形式のエンコード文字列） |
| `alternatives` | `false` | 代替ルートを返さない（レスポンスを小さくする） |
| `steps` | `false` | 区間ごとの曲がり角ナビゲーションを返さない（今回は不要） |

`overview=full` でも OSRM 側で道路形状に沿う程度に間引かれます。ナビのターンバイターンが必要になったら `steps=true` を足し、`legs[].steps[]` を読むことになります。

## レスポンスの形

`geometries=geojson` の場合、必要な情報は `routes[0]` にまとまっています。

```json
{
  "code": "Ok",
  "routes": [
    {
      "geometry": {
        "type": "LineString",
        "coordinates": [
          [139.767125, 35.681236],
          [139.750000, 35.670000],
          [139.701636, 35.658034]
        ]
      },
      "distance": 8234.5,
      "duration": 1020.8
    }
  ]
}
```

- `distance`: メートル
- `duration`: 秒
- `coordinates`: `[経度, 緯度]` の配列

経路が見つからないときは HTTP 200 のまま `code` が `NoRoute` などになり、`message` が入ります。HTTP ステータスだけを見て成功判定すると、このケースを取りこぼします。

# パースをどう書くか（org.json を避けた理由）

Android なら `org.json.JSONObject` を使うのが最短ですが、**ユニットテスト（`testDebugUnitTest`）では android.jar の `org.json` がスタブ**になり、実行時に `RuntimeException: Stub!` になります。`testOptions.unitTests.isReturnDefaultValues = true` にしても、値が空で返るだけでパースの検証には使えません。

選択肢は3つあります。

1. `testImplementation("org.json:json:...")` を足して本物の実装をテスト側だけに入れる
2. kotlinx.serialization などを追加する
3. 今回のレスポンス構造に絞った小さな JSON リーダーを自前で持つ

このリポジトリは「依存を増やさない」方針で記事を積み上げているので、3 を選びました。`OsrmRoutingScreen.kt` の中に、オブジェクト・配列・文字列・数値・真偽値・null だけを扱う再帰下降パーサーを約150行で置いています（`private class JsonReader`）。汎用パーサーではありませんが、OSRM のレスポンスを読むには十分で、テストからそのまま呼べます。

```kotlin:demos/OsrmRoutingScreen.kt
internal fun parseOsrmRouteResponse(body: String): OsrmParseResult {
    val root = try {
        JsonReader(body).parse()
    } catch (e: Exception) {
        return OsrmParseResult.Failure("InvalidResponse", e.message ?: "JSON を読めませんでした")
    }
    val json = root as? Map<*, *>
        ?: return OsrmParseResult.Failure("InvalidResponse", "レスポンスが JSON オブジェクトではありません")
    val code = json["code"] as? String
        ?: return OsrmParseResult.Failure("InvalidResponse", "code フィールドがありません")
    if (code != "Ok") {
        return OsrmParseResult.Failure(code, json["message"] as? String)
    }
    // routes[0].geometry.coordinates を [lon, lat] として読み、LatLon(lat, lon) に詰め替える
    ...
}
```

返り値は sealed interface にしました。画面側で「成功」「OSRM が経路なしと答えた」「通信・パース失敗」を区別して表示するためです。

```kotlin
internal sealed interface OsrmParseResult {
    data class Success(val route: OsrmRoute) : OsrmParseResult
    data class Failure(val code: String, val message: String?) : OsrmParseResult
}
```

`LatLon` という独自の型を挟んでいるのも意図があります。`GeoPoint(latitude, longitude)` に直接詰めると、GeoJSON の `[lon, lat]` を読むときに順序を間違えてもコンパイルが通り、地図がアフリカ沖に飛ぶまで気づけません。パース層では `lat` / `lon` を名前付きで扱い、最後に `toGeoPoints()` で `GeoPoint` に変換しています。

# 通信まわり：HttpURLConnection + Dispatchers.IO

リクエストは `HttpURLConnection` で組み立てます。タイムアウトを明示し、公開サーバーへの配慮として `User-Agent` を付けています。

```kotlin
internal fun fetchOsrmRoute(from: LatLon, to: LatLon, timeoutMillis: Int = 8_000): OsrmParseResult {
    val connection = (URL(buildOsrmRouteUrl(from, to)).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = timeoutMillis
        readTimeout = timeoutMillis
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "MapConductorPrc-OSRM-Demo/1.0 (educational sample)")
    }
    return try {
        val status = connection.responseCode
        if (status in 200..299) {
            connection.inputStream.bufferedReader().use { parseOsrmRouteResponse(it.readText()) }
        } else {
            OsrmParseResult.Failure("Http$status", /* errorStream の先頭160文字 */)
        }
    } catch (e: Exception) {
        OsrmParseResult.Failure("NetworkError", e.message ?: e.javaClass.simpleName)
    } finally {
        connection.disconnect()
    }
}
```

画面側は `LaunchedEffect(requestSeq)` の中で `withContext(Dispatchers.IO)` に逃がします。`requestSeq` を増やすと再検索が走る、という単純なトリガー方式です。

```kotlin
LaunchedEffect(requestSeq) {
    val requestedFrom = origin
    val requestedTo = destination
    loadState = RouteLoadState.Loading
    val parsed = withContext(Dispatchers.IO) {
        runCatching { fetchOsrmRoute(requestedFrom, requestedTo) }
            .getOrElse { OsrmParseResult.Failure("NetworkError", it.message ?: it.javaClass.simpleName) }
    }
    val resolved = when (parsed) {
        is OsrmParseResult.Success -> { loadState = RouteLoadState.Live; parsed.route }
        is OsrmParseResult.Failure -> {
            loadState = RouteLoadState.Fallback("${parsed.code}: ${parsed.message ?: "経路を取得できませんでした"}")
            fallbackRoute(requestedFrom, requestedTo)
        }
    }
    route = resolved
    routeCasing.points = resolved.toGeoPoints()
    routeLine.points = resolved.toGeoPoints()
    fitBoundsOf(resolved.points)
}
```

`INTERNET` 権限は既存の `AndroidManifest.xml` に付いていたので、マニフェストは編集していません。

# フォールバック経路の作り方

通信できないときに地図が空のままだと、何が起きたのか分かりません。そこで「2地点を等間隔に12分割した直線」を経路として描き、距離と所要時間を概算します。

```kotlin
val straight = haversineMeters(from, to)
val distance = straight * 1.2                    // 道路の迂回率
val duration = distance / 11.1                   // 市街地 約40km/h
```

- 距離はハバサイン公式の直線距離に 1.2 を掛けた概算です。実際の道路距離とは一致しません
- 所要時間は 11.1 m/s（約40km/h）で割っただけです。信号待ちや渋滞は考慮していません
- 画面上では取得元を「フォールバック経路（NetworkError: ...）」と明示し、あくまで代替表示だと分かるようにしています

本番でオフライン対応が必要なら、プリセット区間だけ手作りの道路座標を持たせる、または直線ではなく主要道路のウェイポイントを埋め込む、といった作りにしてください。

# MapConductor への描画

描画は既存デモと同じく、`PolylineState` と `MarkerState` をプロバイダ非依存で作り、両方の `MapView` に同じ `content` を渡します。

```kotlin
val routeCasing = remember {
    PolylineState(
        points = route.toGeoPoints(),
        id = "osrm-route-casing",
        strokeColor = Color.White,
        strokeWidth = 9.dp,
        zIndex = 1,
    )
}
val routeLine = remember {
    PolylineState(
        points = route.toGeoPoints(),
        id = "osrm-route",
        strokeColor = Color(0xFF1E88E5),
        strokeWidth = 6.dp,
        zIndex = 2,
        clickable = true,
        onClick = { event -> tappedPoint = LatLon(event.clicked.latitude, event.clicked.longitude) },
    )
}
```

ポイントは3つです。

- **白い縁取りを下に敷く**。`zIndex = 1` の白線（9dp）の上に青線（6dp）を重ねると、地図スタイルが明るくても暗くてもルートが読みやすくなります
- **`points` は生成後に差し替えられる**。`PolylineState.points` は setter を持つので、検索結果が返ってきたらそのまま書き換えます。`PolylineFingerPrint` に `points` が含まれるため、地図側に変更が伝わります
- **`geodesic = false`（既定）のまま**。OSRM の座標列は道路形状に沿って密に入っているので、測地線補間は不要です

マーカーは `ColorDefaultIcon` の `label` に「発」「着」を入れて色で区別します。

```kotlin
MarkerState(
    position = GeoPoint(origin.latitude, origin.longitude),
    id = "osrm-start",
    icon = ColorDefaultIcon(
        fillColor = Color(0xFF2E7D32),
        strokeColor = Color.White,
        strokeWidth = 2.dp,
        label = "発",
        labelTextColor = Color.White,
        labelTextSize = 13.sp,
    ),
)
```

経路が決まったら `fitBounds` で全体を画面に収めます。上下の操作カードに隠れないよう、パディングは 96px にしました。

```kotlin
fun fitBoundsOf(points: List<LatLon>) {
    val bounds = GeoRectBounds()
    points.forEach { bounds.extend(GeoPoint(it.latitude, it.longitude)) }
    activeState.fitBounds(bounds, padding = 96)
}
```

`fitBounds` は表示中のプロバイダの State に送る必要があります。`useOpenMobileMaps` に応じて `activeState` を切り替え、プロバイダ切替時は既存デモと同じ `LaunchedEffect` でカメラ位置をコピーしています。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

# 地図タップで出発地・目的地を変える

タップ指定は「今どちらを選ぶモードか」を状態で持つだけです。

```kotlin
private enum class PickTarget { START, END }

fun handleMapClick(point: GeoPoint) {
    val target = pickTarget ?: return
    val picked = LatLon(point.latitude, point.longitude)
    when (target) {
        PickTarget.START -> {
            origin = picked
            pickTarget = PickTarget.END        // 続けて目的地を選べる
        }
        PickTarget.END -> {
            destination = picked
            pickTarget = null
            requestSeq += 1                     // ここで再検索
        }
    }
}
```

出発地を選んだ時点では検索せず、目的地を選んだら検索します。モードが `null` のときのタップは無視するので、地図を眺めているだけで勝手に経路が変わることはありません。モード中は「次に何をすればいいか」を下部カードに文章で出しています。

# ハマりどころ

- **座標順は `lon,lat`**。URL も GeoJSON も経度が先です。`GeoPoint(latitude, longitude)` に詰め替えるときに逆にしないよう、パース層で名前付きの型を挟むのが安全です
- **HTTP 200 でも失敗がある**。`code` が `Ok` 以外なら経路なしです。ステータスコードだけで成功判定しないでください
- **`org.json` はユニットテストで使えない**。スタブのため、パースのテストを書くなら本物の実装をテスト依存に足すか、今回のように自前で読むかです
- **公開デモサーバーに連打しない**。`LaunchedEffect` のキーを増やしすぎると、画面の再生成や状態変化のたびにリクエストが飛びます。この画面は `requestSeq` を明示的に増やしたときだけ検索します
- **`HttpURLConnection` は必ず `disconnect()`**。`finally` で閉じ、`inputStream` / `errorStream` も `use` で閉じます
- **`fitBounds` は表示中の State に送る**。切り替え前の State に送っても、見えている地図は動きません
- **この画面は `CatalogScreen` に登録済みです**（デモ ID: `osrm-routing`）。カタログ一覧から開けます。
- **Open Mobile Maps は OpenGL ES 3.2 対応の実機が必要**。Mac のエミュレータでは真っ白になることがあります

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# OsrmRouteParserTest: 13 tests, 0 failures
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

テストしている範囲は次のとおりです。

| テスト | 内容 |
|---|---|
| `urlUsesLonLatOrderAndGeoJsonOverview` | URL が `lon,lat;lon,lat` とクエリ4つになること |
| `parsesSuccessfulRoute` | `code=Ok` の距離・所要時間・点数 |
| `parsedCoordinatesAreLatLonNotLonLat` | GeoJSON の `[lon, lat]` を `LatLon(lat, lon)` に正しく詰め替えること |
| `noRouteCodeBecomesFailure` | `code=NoRoute` を失敗として扱い、message を保持すること |
| `malformedJsonBecomesInvalidResponse` | 壊れた JSON で例外を投げず失敗を返すこと |
| `emptyRoutesBecomesNoRoute` / `geometryWithLessThanTwoPointsBecomesFailure` | 経路なし・座標不足の扱い |
| `skippedInvalidCoordinatesStillParse` | 壊れた座標だけを捨てて残りを読むこと |
| `formatRouteDistanceSwitchesUnits` | m / km の切り替え |
| `formatRouteDurationHandlesSecondsMinutesAndHours` | 秒・分・時間の表記 |
| `fallbackRouteInterpolatesEndpointsAndEstimatesDistance` | フォールバックの端点・距離・所要時間 |
| `fallbackRouteHandlesIdenticalPoints` | 同一地点でも 0 除算しないこと |

- 追加したファイル：`app/src/main/java/com/example/mapconductorprc/demos/OsrmRoutingScreen.kt`、`app/src/test/java/com/example/mapconductorprc/demos/OsrmRouteParserTest.kt`、本記事ドラフト
- 編集したファイル：なし
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`
- 追加した依存：なし（既存の `core` / `compose` / `for-maplibre` / `for-openmobilemaps` と junit のみ）

# スクショ差し込みリスト

- [x] `screenshots/demo-osrm-routing.png` — 東京駅→渋谷駅のルート全体（MapLibre）。白縁取り＋青線、発/着マーカー、距離・時間カード（エミュレータ撮影済み）
- [ ] `screenshots/issue-18-osrm-routing-asakusa.png` — 東京駅→浅草寺。長めの経路で Bounds フィットの余白を確認
- [ ] `screenshots/issue-18-osrm-routing-fallback.png` — 機内モードで起動したときのフォールバック表示（赤い取得元メッセージ）
- [ ] `screenshots/issue-18-osrm-routing-tap.png` — 地図タップで目的地を指定した直後の再検索
- [ ] `screenshots/issue-18-osrm-routing-openmobilemaps.png` — 同じ経路を Open Mobile Maps で表示（実機必須）

<!-- TODO: 実機で撮影し、screenshots/ へ置いてから URL を raw.githubusercontent.com 形式に差し替える -->

# 実機での記録表（未計測）

| 操作 | 期待される結果 | 実測 | 備考 |
|---|---|---|---|
| 画面を開く（オンライン） | 東京駅→渋谷駅が自動検索され、ルートと発/着マーカーが出る | TODO | 取得元が「OSRM 公開 API」になること |
| 「東京→浅草」 | 浅草寺までのルートに更新され、全体が収まる | TODO | 距離・時間が現実的な値か |
| 「渋谷→新宿」 | 短距離ルートに更新される | TODO | 前のルートが残らないこと |
| 「出発地をタップ」→地図タップ | 出発マーカーが移動し、モードが目的地選択に変わる | TODO | 続けて目的地を選ぶと検索されること |
| 「目的地をタップ」→地図タップ | 目的地が移動して再検索される | TODO | ローディング表示が出ること |
| 「再検索」 | 同じ2地点で再取得される | TODO | 連打時にリクエストが重複しないこと |
| 機内モードで起動 | フォールバック経路とエラー理由が表示される | TODO | 直線でもマーカーとカードは出ること |
| ルート上の線をタップ | タップ座標が画面上部に出る | TODO | 端末によってタップ判定のしきい値を確認 |
| MapLibre → Open Mobile Maps | カメラ位置とルートが引き継がれる | TODO | 実機（OpenGL ES 3.2）で確認 |
| Open Mobile Maps → MapLibre | 同上 | TODO | 線の太さ・色の見え方の差も記録 |

# まとめ

- OSRM の公開デモサーバーは API キーなしで試せます。URL は `route/v1/driving/{lon},{lat};{lon},{lat}` で、`overview=full&geometries=geojson` を付けると GeoJSON の座標列・距離・所要時間が返ります
- 座標順は `lon,lat`。パース層で `LatLon(latitude, longitude)` に名前付きで詰め替えると取り違えを防げます
- 成功判定は HTTP ステータスだけでなく `code == "Ok"` で行います。`NoRoute` は HTTP 200 で返ります
- 通信失敗時は直線補間＋迂回率・平均速度の概算でフォールバックし、取得元を画面に明示します
- `PolylineState.points` の差し替えと `fitBounds`、`Marker` の `ColorDefaultIcon` だけで、ナビ風のルート表示は MapConductor の標準 API の範囲で作れます

# 参考リンク

- [OSRM 公式サイト](https://project-osrm.org/)
- [OSRM HTTP API ドキュメント](https://project-osrm.org/docs/v5.24.0/api/)
- [OSRM デモサーバーの利用について（Project OSRM）](https://github.com/Project-OSRM/osrm-backend/wiki/Demo-server)
- [MapConductor（GitHub）](https://github.com/MapConductor)
- [MapConductor 日本語ドキュメント](https://mapconductor.com/ja/get-started/)
