<!--
タイトル: 【Android】M5Stack ｽﾀｯｸﾁｬﾝ × MapConductor でおさんぽマップ ― BLE/WebSocket の JSON テレメトリを顔マーカー・吹き出し・軌跡で可視化
タグ: Android, Kotlin, JetpackCompose, M5Stack, ESP32, MapLibre, MapConductor, BLE, WebSocket
-->

# はじめに

M5Stack（ｽﾀｯｸﾁｬﾝ）に GPS ユニットを付けて外を歩かせ、その現在地・方位・機嫌・セリフを Android の地図にリアルタイム表示できたら楽しそうです。本記事では、MapConductor 1.3.1 のデモ画面として次を作った記録をまとめます。

- M5Stack → BLE / WebSocket で 1 秒ごとに 1 行 JSON を送るファームウェア
- Android 側で JSON を検証し、地図の状態へ畳み込む純粋ロジック
- 機嫌ごとに表情が変わる **顔 Bitmap マーカー**
- セリフを出す **`InfoBubble`** と、歩いた道を残す **`Polyline`**
- 実機がなくても動きを確認できる **おさんぽシミュレーション再生**
- MapLibre ↔ Open Mobile Maps の切り替えとカメラ引き継ぎ

<!-- スクリーンショット: 代表カットは screenshots/demo-stackchan-walk.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![おさんぽ画面の初期表示（シミュレーション待機中・エミュレータ撮影）](screenshots/demo-stackchan-walk.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

[▶ 動作動画（MP4）](screenshots/demo-stackchan-walk.mp4)

> 📷 未撮影（実機撮影待ち）: 再生中の軌跡と機嫌ごとの表情変化 （予定ファイル: `screenshots/issue-41-stackchan-walk-playing.png`）

> 📷 未撮影（実機撮影待ち）: JSON 貼り付けダイアログで受信した状態 （予定ファイル: `screenshots/issue-41-stackchan-walk-json.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc

| 役割 | ファイル |
|---|---|
| 画面 | `app/src/main/java/com/example/mapconductorprc/demos/StackChanWalkScreen.kt` |
| 純粋ロジック（パース・状態・シミュレーション） | `app/src/main/java/com/example/mapconductorprc/demos/StackChanWalkLogic.kt` |
| ユニットテスト | `app/src/test/java/com/example/mapconductorprc/demos/StackChanWalkLogicTest.kt` |
| ファームウェア | `firmware/stackchan_gps_walk/stackchan_gps_walk.ino` |
| 配線メモ | `firmware/stackchan_gps_walk/README.md` |

:::note info
このドラフトの時点で、`:app:testDebugUnitTest` と `:app:assembleDebug` は成功しています（全 378 件、新規 23 件）。ただし実機 M5Stack・実機 Android・BLE/WebSocket の実接続とスクリーンショットは未検証です。記事では「コードで固定したこと」と「実機で確かめること」を分けて書きます。
:::

# できあがったもの

| 機能 | 実装 |
|---|---|
| テレメトリ受信 | `lat` / `lng` / `heading` / `mood` / `speech` / `battery` の 1 行 JSON。BLE と WebSocket の両対応を想定 |
| 顔マーカー | 192px の `Bitmap` を `android.graphics.Canvas` で生成し `ImageIcon` で表示。6 種類の機嫌で目・口・頬が変わる |
| 方位表示 | マーカー回転 API に頼らず、進行方向の三角を Bitmap に焼き込む（MapLibre / OMM で同じ見た目） |
| 吹き出し | マーカータップで `InfoBubble`。セリフ・機嫌・電池・方位・座標・累計距離を表示 |
| 軌跡 | 受信点を `PolylineState` に追記。1.2m 未満の揺れは点を増やさず終端だけ更新 |
| 状態管理 | 受信数・破棄数・距離・軌跡点数・警告・最後のエラーを 1 つの `StackChanWalkState` に集約 |
| シミュレーション | 東京駅→皇居の周回路を約 8m 刻みで歩く 159 フレームを内蔵。再生・一時停止・1 ステップ・速度 ×1/×2/×4 |
| JSON 手動受信 | ダイアログにパケットを貼り付けて同じパイプラインへ投入。ファームウェアなしでパースを確認できる |
| プロバイダ切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ |

この画面は `CatalogScreen` に登録済みです（デモ ID: `stackchan-walk`）。カタログ一覧から開けます。

# パケット仕様

ファームウェアとアプリの契約はこれだけです。

```json
{"lat":35.681200,"lng":139.767100,"heading":72.5,"mood":"happy","speech":"おさんぽ行こう！","battery":78}
```

| キー | 型 | 必須 | 内容 |
|---|---|---|---|
| `lat` | number | ○ | 緯度（-90〜90）。範囲外はパケットごと破棄 |
| `lng` | number | ○ | 経度（-180〜180）。範囲外はパケットごと破棄 |
| `heading` | number | - | 進行方位。0〜360 の外は正規化して警告 |
| `mood` | string | - | `happy` / `excited` / `calm` / `sleepy` / `tired` / `surprised` |
| `speech` | string | - | セリフ。60 文字を超えたら切り詰め |
| `battery` | number | - | 0〜100。外は丸めて警告、欠落は `null` |

「受信できるが一部が怪しい」パケットは捨てずに **警告付きで受理** し、緯度・経度だけは壊れたら捨てる方針にしました。地図に間違った位置を出すほうが、セリフが欠けるより困るためです。

# 依存を増やさない JSON パーサ

Android の `org.json` は JVM ユニットテストで動かず、`kotlinx.serialization` を足すほどでもありません。パケットはフラットなオブジェクト 1 つなので、小さなスキャナを自前で持ちました。

対応するのは、文字列（エスケープ・`\uXXXX` を含む）、数値、`true` / `false` / `null` だけです。ネストしたオブジェクトや配列は「未対応」として拒否します。中途半端に読むより、はっきり失敗したほうがデバッグしやすいからです。

```kotlin:StackChanWalkLogic.kt
internal fun parseStackChanPacket(json: String): StackChanPacketResult {
    val fields = FlatJsonScanner(json).parseTopLevelObject()
        ?: return StackChanPacketResult.Rejected("JSON オブジェクトとして解析できません")

    val warnings = mutableListOf<String>()

    val latitude = fields.numberOrNull("lat")
        ?: return StackChanPacketResult.Rejected("lat が数値ではありません")
    if (latitude !in -90.0..90.0) {
        return StackChanPacketResult.Rejected("lat が範囲外です（$latitude）")
    }

    val longitude = fields.numberOrNull("lng")
        ?: return StackChanPacketResult.Rejected("lng が数値ではありません")
    if (longitude !in -180.0..180.0) {
        return StackChanPacketResult.Rejected("lng が範囲外です（$longitude）")
    }

    val rawHeading = fields.numberOrNull("heading")
    val heading = when {
        rawHeading == null -> 0.0
        rawHeading !in 0.0..360.0 -> normalizeHeading(rawHeading)
        else -> normalizeHeading(rawHeading)
    }

    val speech = fields.textOrNull("speech")?.trim().orEmpty()

    val rawBattery = fields.numberOrNull("battery")
    val battery = rawBattery?.roundToInt()?.coerceIn(0, 100)

    val mood = stackChanMoodFromKey(fields.textOrNull("mood"))
        ?: StackChanMood.CALM

    return StackChanPacketResult.Accepted(
        telemetry = StackChanTelemetry(
            position = GeoPoint(latitude, longitude),
            headingDegrees = heading,
            mood = effectiveMood(mood, battery),
            speech = speech.take(STACK_CHAN_MAX_SPEECH_LENGTH),
            batteryPercent = battery,
        ),
        warnings = warnings,
    )
}
```

実際のコードでは、欠落・正規化・切り詰め・丸めのたびに `warnings` へ日本語の説明を積み、画面の上部に「⚠ …」として出しています。パース結果は `Accepted` / `Rejected` の sealed interface なので、呼び出し側は `when` で網羅できます。

## 電池が少ないと眠くなる

`mood` が `happy` でも、電池が 12% 以下なら表情は `sleepy` に上書きします。

```kotlin
internal fun effectiveMood(mood: StackChanMood, batteryPercent: Int?): StackChanMood =
    if (batteryPercent != null && batteryPercent <= STACK_CHAN_LOW_BATTERY_PERCENT) {
        StackChanMood.SLEEPY
    } else {
        mood
    }
```

ファームウェア側も同じ閾値で `sleepy` を送りますが、受信側でも守ることで、古いファームウェアや手動パケットでも破綻しません。

# 状態は reducer に集約する

`StackChanWalkState` はイミュータブルな data class で、受信のたびに新しい値を返します。

```kotlin
internal data class StackChanWalkState(
    val telemetry: StackChanTelemetry? = null,
    val displayedHeading: Double = 0.0,
    val track: List<GeoPoint> = emptyList(),
    val acceptedPackets: Int = 0,
    val rejectedPackets: Int = 0,
    val droppedTrackPoints: Int = 0,
    val distanceMeters: Double = 0.0,
    val simulationIndex: Int = -1,
    val isSimulating: Boolean = false,
    val lastWarnings: List<String> = emptyList(),
    val lastRejection: String? = null,
)
```

受信処理で気をつけたのは 3 点です。

1. **1.2m 未満の移動では点を増やさない**。GPS の静止時ノイズで軌跡が団子にならず、終端だけ最新へ寄せられます。
2. **軌跡は最大 240 点**。長時間歩いてもメモリと描画負荷が増え続けません。溢れた点数は `droppedTrackPoints` に記録します。
3. **方位は最短差分で補間**。359° → 0° をまたぐときに逆回転しないよう、差分を -180〜180° に畳んでから混ぜます。

```kotlin
internal fun shortestHeadingDelta(from: Double, to: Double): Double {
    val normalizedFrom = normalizeHeading(from)
    return ((normalizeHeading(to) - normalizedFrom + 540.0) % 360.0) - 180.0
}

internal fun smoothHeading(previous: Double?, next: Double, factor: Double = 0.45): Double {
    if (previous == null || !previous.isFinite()) return normalizeHeading(next)
    return normalizeHeading(previous + shortestHeadingDelta(previous, next) * factor.coerceIn(0.0, 1.0))
}
```

距離は既存の `distanceMetersBetween`（Haversine）を再利用しています。地図ライブラリの距離 API に依存しないので、JVM テストでそのまま検証できます。

# 機嫌が伝わる顔マーカー

`MarkerState` のアイコンには `ImageIcon` を使い、`BitmapDrawable` で包んだ Bitmap を渡します。表情は `android.graphics.Canvas` で描きます。

```kotlin
val markerState = remember {
    MarkerState(
        position = STACK_CHAN_SIMULATION_START,
        id = "stackchan-walk",
        icon = faceIcon(StackChanMood.CALM, 315.0, null),
        zIndex = 10,
        onClick = { showBubble = !showBubble },
    )
}
```

`faceIcon()` は 192px の Bitmap を作り、`iconSize = 64.dp`、`anchor = (0.5, 0.5)`、`infoAnchor = (0.5, 0)` で `ImageIcon` にします。GPS の点が顔の中心に来て、吹き出しは顔の上に出ます。

表情の描き分けは次のとおりです。

| 機嫌 | 目 | 口 | 追加 |
|---|---|---|---|
| `happy` | 閉じた弧（∩） | 笑顔の弧 | 頬の赤み |
| `excited` | 大きい丸目＋ハイライト | 開いた口 | 頬の赤み |
| `calm` | 小さい丸目 | 小さめの笑顔 | |
| `sleepy` | 横線 | 短い横線 | 「z z」 |
| `tired` | 細い線＋下の点 | 波線 | |
| `surprised` | 特大の丸目 | 小さい丸口 | |

外周のリング色は機嫌ごとに変え、顔の下には電池残量の小さなバッテリー計を描きます（緑→橙→赤）。暗い地図タイルでも読めるよう、電池計の下地には半透明の濃色を敷いています。

方位は回転 API ではなく、顔の上に **進行方向の三角** を焼き込みました。0° = 北（画面上）基準で、`canvas.rotate(heading, center, center)` してから三角を描くだけです。マーカーの回転に対応していないプロバイダでも同じ見た目になります。

```kotlin
canvas.save()
canvas.rotate(normalizeHeading(headingDegrees).toFloat(), center, center)
val arrow = android.graphics.Path().apply {
    moveTo(center, unit * 0.015f)
    lineTo(center - unit * 0.065f, unit * 0.145f)
    lineTo(center + unit * 0.065f, unit * 0.145f)
    close()
}
canvas.drawPath(arrow, paint)
canvas.restore()
```

# 吹き出しと軌跡

吹き出しは `InfoBubble(marker = markerState)` に `Column` を渡すだけです。マーカーをタップすると開閉し、地図の状態が更新されると中身も追随します。

```kotlin
InfoBubble(
    marker = markerState,
    bubbleColor = Color.White,
    borderColor = moodColor,
    borderWidth = 2.dp,
    cornerRadius = 16.dp,
    tailSize = 10.dp,
) {
    Column(modifier = Modifier.width(230.dp)) {
        Text(stackChanSpeech(telemetry), fontWeight = FontWeight.Bold)
        Text("${telemetry.mood.emoji} ${telemetry.mood.label} / 電池 ${stackChanBatteryLabel(telemetry.batteryPercent)}")
        Text("方位 ${telemetry.headingDegrees.roundToInt()}° / ${formatStackChanCoordinate(telemetry)}")
        Text("受信 ${walkState.acceptedPackets} 件 / ${formatStackChanDistance(walkState.distanceMeters)}")
    }
}
```

`speech` が空のパケットでも無言にならないよう、機嫌ごとのセリフ集から座標をシードにして 1 つ選びます。

軌跡は `PolylineState` の `points` を更新するだけです。`PolylineState` は snapshot state を持つため、`points` を書き換えると `fingerPrint` 経由で地図へ反映されます。

```kotlin
LaunchedEffect(walkState.telemetry, walkState.track, walkState.displayedHeading) {
    val telemetry = walkState.telemetry ?: return@LaunchedEffect
    markerState.position = telemetry.position
    markerState.icon = faceIcon(
        mood = telemetry.mood,
        headingDegrees = walkState.displayedHeading,
        batteryPercent = telemetry.batteryPercent,
    )
    trackState.points = walkState.track.ifEmpty { listOf(telemetry.position) }
}
```

# 実機なしで試すシミュレーション

「M5Stack を買って、GPS を外に出して、Fix を待つ」を毎回やるのは大変なので、東京駅から皇居の外周をなぞる周回路を内蔵しました。

- 方位と距離から次の点を作る `destinationPoint` を再利用
- 1 フレーム約 8m、全 159 フレーム（約 1.2km）
- 方位に ±5° の揺れ、電池は 4 フレームごとに 1% 減
- 区間ごとに `excited` → `happy` → `calm` → `tired` → `sleepy` と機嫌が変化
- 最後まで行ったら先頭へループ

再生は `LaunchedEffect(isPlaying, speed)` の `while (true) { delay(...) }` で回し、`advanceSimulation()` が「次フレームを受信した」のと同じ reducer を通します。つまりシミュレーションと実受信は完全に同じ経路です。

```kotlin
internal fun advanceSimulation(state: StackChanWalkState): StackChanWalkState {
    val nextIndex = state.simulationIndex + 1
    return state.receiveTelemetry(simulationFrame(nextIndex)).copy(
        simulationIndex = nextIndex,
        isSimulating = true,
    )
}
```

再生中は `followCameraTarget` で現在地を追従します。追従 ON/OFF と速度 ×1/×2/×4 は下部パネルで切り替えられます。

# ファームウェア側

`firmware/stackchan_gps_walk/stackchan_gps_walk.ino` は M5Stack Core2 + GPS Unit のリファレンスです。ライブラリは M5Unified / TinyGPSPlus / WebSockets の 3 つで、BLE は ESP32 コア同梱の `BLEDevice` を使います。

## 配線

| GPS Unit | M5Stack Core2 | 備考 |
|---|---|---|
| TX | GPIO13（Port C RX） | `GPS_RX_PIN` |
| RX | GPIO14（Port C TX） | `GPS_TX_PIN` |
| 5V / GND | Port C | |

Basic / Gray の Port C は GPIO16/17 です。GPS Unit の UART は 9600bps 固定なので、`Serial2.begin(9600, SERIAL_8N1, 13, 14)` で読みます。

## 測位と方位

TinyGPSPlus で NMEA を読み、Fix が取れたときだけ送ります。停止中は `gps.course` が 0° や不定になるため、前回位置との差分から方位を計算しています。

```cpp
double heading = lastHeading;
if (hasFix && distanceMeters(lastLat, lastLng, lat, lng) > 1.0) {
  heading = bearingDegrees(lastLat, lastLng, lat, lng);
} else if (gps.course.isValid() && speed > 0.4) {
  heading = gps.course.deg();
}
```

1 秒ごとに JSON を組み立て、BLE の Notify と WebSocket の両方へ流します。JSON のセリフは引用符・バックスラッシュ・制御文字だけエスケープします。

## BLE の MTU と分割

Nordic UART Service 互換の UUID を使い、デバイス名は `StackChan-Walk` です。`BLEDevice::setMTU(517)` を呼んでいますが、環境によっては Notify が 20 バイト単位に分割されます。20 バイト境界は UTF-8 の途中に落ちることもあるため、ファームウェア側で文字境界に合わせて分割し、受信側も **バイト列のまま連結してから UTF-8 デコード** します。

```kotlin
private val receiveBuffer = ByteArrayOutputStream()

fun onNotify(bytes: ByteArray) {
    receiveBuffer.write(bytes)
    val buffered = receiveBuffer.toByteArray()
    // '}' は ASCII なので、バイト列のまま終端を探してよい。
    val end = buffered.indexOf('}'.code.toByte())
    if (end < 0) return
    val packet = buffered.copyOfRange(0, end + 1).toString(Charsets.UTF_8)
    receiveBuffer.reset()
    receiveBuffer.write(buffered, end + 1, buffered.size - end - 1)
    val result = parseStackChanPacket(packet)
    // result を StackChanWalkState.receive(...) へ
}
```

日本語は UTF-8 で複数バイトに分かれるため、Notify ごとに `String` へ変換すると置換文字（U+FFFD）になり、JSON パースが失敗します。`StringBuilder` に文字列として足す実装も同じ理由で避けてください。

## 機嫌の決め方

ファームウェア側は、電池・速度・歩行時間から機嫌を選びます。

- 電池 12% 以下 → `sleepy`
- 1.25m/s 以上 → `excited`
- 20 分経過 → `tired`
- ほぼ停止 → `calm`
- それ以外 → `happy`

セリフは 8 秒ごとに切り替えます。Android 側の `effectiveMood` と同じ閾値にしてあるため、どちらか片方が欠けても破綻しません。

# 受信部分をアプリへ繋ぐ

このデモでは、BLE / WebSocket のクライアント実装そのものは入れていません。理由は 2 つあります。

- BLE は Android 12 以降の `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` 権限とスキャン処理が必要で、デモ画面の本質ではない
- WebSocket は OkHttp などを足さずに `java.net.Socket` で書くと、ハンドシェイクとフレーム処理が記事の主題を食う

代わりに、**受信した文字列をそのまま投入できる経路** を 2 つ用意しました。

1. シミュレーション再生（実機不要）
2. 「JSON 受信」ダイアログに貼り付けて `parseStackChanPacket()` へ渡す

BLE / WebSocket を実装するときは、Notify やメッセージ受信のコールバックで次の 1 行を呼ぶだけです。

```kotlin
walkState = walkState.receive(parseStackChanPacket(packetText))
```

パースと状態遷移が純粋関数なので、通信層は「文字列を渡す」責務に閉じられます。

# プロバイダ切り替え

MapLibre と Open Mobile Maps の両方に同じ `mapContent` を渡し、切り替え時にカメラを引き継ぎます。これは既存デモと同じパターンです。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

追従中は新しいフレームが来るたびに `moveCameraTo` するため、切り替え直後に一瞬だけ前のカメラへ戻っても、次の受信で現在地へ寄ります。

# テスト

`StackChanWalkLogicTest.kt` に 23 ケースを追加しました。通信も Android API も使わないため、JVM テストで高速に回ります。

- 正常パケットの全フィールド
- 必須フィールド欠落・緯度経度の範囲外・型違い
- `heading` の負値・360° 超えの正規化
- 電池の丸めと 12% 以下での `sleepy` 上書き
- 不明な `mood` のフォールバック
- セリフの切り詰めと JSON エスケープ（`\"` / `\n`）
- 壊れた JSON・ネスト・配列・末尾ゴミの拒否
- 359° → 0° をまたぐ方位補間
- 軌跡の追記・微小移動の間引き・上限と破棄数
- 破棄パケットが直前の状態を壊さないこと
- シミュレーションの連続性・電池の単調減少・ループ
- セリフのフォールバックと距離表示

実行コマンドと結果です。

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

**BUILD SUCCESSFUL**、ユニットテストは既存分を含む **378 件すべて成功**（新規 23 件、失敗 0）でした。

# つまずいたところ

- **`Marshal` 的な JSON 依存**: `org.json` はユニットテストで `Stub!` になるため使えませんでした。フラット JSON 限定のスキャナにしたことで、テストと本番が同じコードを通ります。
- **停止中の方位**: GPS の `course` は停止時に 0° を返すことがあり、顔が北を向いて固まります。前回位置との差分（1m 以上）を優先しました。
- **BLE の分割**: `setMTU(517)` だけでは足りず、20 バイト分割を想定した連結が必要です。日本語の途中分割もあるため、ファームウェア側で UTF-8 の文字境界に合わせて分割し、受信側もバイト列で受けてから UTF-8 デコードします。
- **JSON の切り詰め**: `snprintf` はバッファ不足でも書き込んだ分だけ返すため、戻り値が `sizeof(jsonPacket)` 以上なら送信を中止します。閉じ波括弧の無い JSON は受信側で必ず失敗します。
- **`InfoBubble` の更新**: マーカーの位置だけでなく `walkState` をキーにした `LaunchedEffect` でアイコンと軌跡を更新しないと、表情が古いまま残ります。
- **軌跡の団子**: 静止時の GPS ノイズをそのまま積むと、1 点に数百点が重なります。1.2m 閾値と「終端だけ更新」で解決しました。

# 制約と今後

- 実機 M5Stack / Android での BLE・WebSocket 接続は未検証です。ファームウェアも Arduino IDE でのビルドは未確認で、リファレンスとして置いています。
- 代表スクリーンショットはヘッドレスエミュレータで撮影済みです。実機 M5Stack と接続したカット、Open Mobile Maps 版は未撮影です。
- 通信クライアントは未実装で、シミュレーションと JSON 貼り付けのみです。実装する場合は BLE の権限フローと、WebSocket の再接続・バックオフを追加してください。
- 軌跡はメモリ上のみで、永続化していません。長距離を歩くなら間引き（Douglas-Peucker など）とファイル保存が必要です。
- 本画面は `CatalogScreen` に登録済みです（デモ ID: `stackchan-walk`）。カタログ一覧から開けます。
- 顔 Bitmap は毎受信で作り直しています。1 秒間隔なら問題ありませんが、高頻度化するなら機嫌・方位 15° 刻み・電池 10% 刻みでキャッシュしてください。

# まとめ

ｽﾀｯｸﾁｬﾝのおさんぽマップは、次の 4 つに分けると見通しよく作れました。

1. **通信は文字列だけ**。BLE / WebSocket の違いを受信層に閉じ込める
2. **パースと状態遷移は純粋関数**。警告付きで受理し、位置だけは厳格に検証する
3. **見た目は Bitmap に焼き込む**。機嫌・方位・電池を 1 枚の顔にまとめ、プロバイダ差を吸収する
4. **シミュレーションを同じ reducer に通す**。実機がなくても軌跡・吹き出し・表情を確認できる

MapConductor の `MarkerState` / `PolylineState` は snapshot state を持つため、通信で受け取った値をそのまま書き換えるだけで地図へ反映されます。ｽﾀｯｸﾁｬﾝの機嫌が地図の上で変わるのを見ると、ただの現在地表示より少しだけ愛着が湧きます。M5Stack と Android を繋ぐ小さなデモとして、参考になれば幸いです。
