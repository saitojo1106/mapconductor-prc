<!--
タイトル: 【Raspberry Pi × Android】USB GPS の NMEA 0183 を Kotlin でパースして自作サイクルコンピュータを作る ― MapConductor キオスク端末
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, NMEA, RaspberryPi, LineageOS
-->

# はじめに

Raspberry Pi に Android（LineageOS）を入れて、自転車のハンドルに付ける**専用サイクルコンピュータ／ナビ端末**を作りました。GPS は Android の `LocationManager` ではなく、USB 接続の NMEA 0183 出力 GPS モジュールから**生のセンテンスを直接読む**構成です。

この記事で扱うのは、MapConductor 1.3.1 のデモ画面として実装した次の 2 ファイルです。

- `NmeaCycleComputerLogic.kt` — NMEA 0183（`$GPRMC` / `$GPGGA`）のチェックサム検証・パース・走行距離積算を**純粋 Kotlin** で実装
- `NmeaCycleComputerScreen.kt` — 速度・距離・高度・衛星数を出す**サイコン風 HUD**、走行軌跡 `Polyline`、疑似 NMEA ストリーム再生、MapLibre ↔ Open Mobile Maps 切り替え、Lock Task Mode（キオスク）ボタン

一周の流れはこうです。

1. USB GPS（u-blox 系）が 1 秒ごとに `$GPRMC` と `$GPGGA` を吐く
2. アプリがシリアルを読み、1 行ずつ `NmeaCycleComputer.acceptRaw()` に渡す
3. チェックサムを検証し、緯度経度・速度（ノット→km/h）・方位・高度・衛星数を取り出す
4. 直前のフィックスとのハバサイン距離を積算して走行距離を出し、軌跡を `Polyline` に伸ばす
5. HUD と地図を更新し、カメラを進行方向に向ける

<!-- スクリーンショット: 代表カットは screenshots/demo-nmea-cycle-computer.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![サイコン HUD の初期表示（NO FIX・疑似 NMEA 待ち・エミュレータ撮影）](screenshots/demo-nmea-cycle-computer.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

[▶ 動作動画（MP4）](screenshots/demo-nmea-cycle-computer.mp4)

> 📷 未撮影（実機撮影待ち）: 同じ画面を Open Mobile Maps に切り替えたところ （予定ファイル: `screenshots/issue-44-nmea-cycle-omm.png`）

完成コード: https://github.com/saitojo1106/mapconductor-prc

- 画面: `app/src/main/java/com/example/mapconductorprc/demos/NmeaCycleComputerScreen.kt`
- ロジック: `app/src/main/java/com/example/mapconductorprc/demos/NmeaCycleComputerLogic.kt`
- テスト: `app/src/test/java/com/example/mapconductorprc/demos/NmeaCycleComputerLogicTest.kt`（21 ケース）

:::note info
代表スクリーンショットはヘッドレスエミュレータで撮影済みです（実機のサイコン表示は未撮影）。`:app:testDebugUnitTest`（本記事の新規 21 ケースを含む全 376 件成功）と `:app:assembleDebug` の成功は確認していますが、Raspberry Pi + LineageOS 実機での USB GPS 読み取り・Lock Task Mode の挙動は未検証です。デモは**ハードウェア無しでも動くよう疑似 NMEA ストリーム再生**を既定にしており、USB シリアルのアダプタコードはリポジトリに含めていません（後述の参考実装のみ）。本画面は `CatalogScreen` に登録済みです（デモ ID: `nmea-cycle-computer`）。
:::

# なぜ Android の位置情報 API を使わないのか

Raspberry Pi 向けの LineageOS には、スマートフォンのような GPS HAL がありません。USB GPS を挿しても `FusedLocationProviderClient` や `LocationManager.getLastKnownLocation()` は空のままです。

そこで、GPS モジュールが吐く NMEA 0183 のテキストを**自分で読んでパース**します。メリットは次のとおりです。

- 速度・方位・高度・HDOP・衛星数など、`Location` より細かい情報がそのまま取れる
- GPS の更新タイミングと UI 更新を 1:1 にできる（1Hz の生データをそのまま反映）
- パーサが純粋関数なので、JVM のユニットテストで固定できる
- デモでは疑似ストリームに差し替えられるので、実機が無くても UI を確認できる

# ハードウェア構成

| パーツ | 例 | メモ |
|---|---|---|
| SBC | Raspberry Pi 4B 4GB / Pi 5 | LineageOS は KonstaKANG 氏の非公式ビルドを使用 |
| OS | LineageOS 21 / 22（Android 14 / 15 相当） | GApps 無し。Google Play に依存しない構成 |
| ディスプレイ | 公式 7 インチタッチスクリーン（800×480） | 直射日光対策でアンチグレアフィルム |
| GPS | VK-162（u-blox 7, USB）または NEO-6M + USB シリアル | USB のほうが Android では扱いやすい |
| 電源 | 12V→5V 3A 級 DC-DC（USB-C PD トリガ） | 自転車用ならモバイルバッテリーでも可 |
| 取り付け | シリコン結束バンド + 防水ケース | 振動で USB が抜けないよう L 字コネクタ推奨 |

## UART 直結より USB を推す理由

NEO-6M などの UART モジュールは、Raspberry Pi の GPIO 14/15（`/dev/ttyS0` や `/dev/serial0`）に直結できます。ただし Android 上ではシリアルコンソールの無効化、`/dev/ttyS0` のパーミッション、`init` の設定が必要で、素の LineageOS ではかなり面倒です。

USB タイプ（CDC-ACM の `/dev/ttyACM0`、CP210x/CH340 の `/dev/ttyUSB0`）なら、Android の USB Host API と [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) で吸収できます。本デモも USB を前提にしています。

## 実機接続の参考実装（リポジトリ未収録）

アプリ側は、シリアルから 1 行読めたら `NmeaCycleComputer.acceptRaw(line)` に渡すだけです。以下は `usb-serial-for-android` を使う場合の最小形です。

```kotlin
// 参考: 実機用アダプタ。デモ本体には含めず、ハード無しでもビルドできるようにしている。
private fun openGps(usbManager: UsbManager): UsbSerialPort? {
    val driver = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager).firstOrNull()
        ?: return null
    val connection = usbManager.openDevice(driver.device) ?: return null
    val port = driver.ports.first()
    port.open(connection)
    port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
    return port
}

// 読み取りスレッド側（SerialInputOutputManager.Listener）
override fun onNewData(data: ByteArray) {
    buffer.append(String(data, Charsets.US_ASCII))
    while (true) {
        val line = buffer.substringBefore('\n', missingDelimiterValue = "")
        if (line.isEmpty()) break
        buffer.delete(0, buffer.indexOf('\n') + 1)
        val snapshot = computer.acceptRaw(line.trim())
        latest.value = snapshot
    }
}
```

USB の利用許可は `UsbManager.requestPermission()` + `PendingIntent` の BroadcastReceiver で取得します。GPS は 9600bps・8N1 が一般的です。

# NMEA 0183 の最小知識

NMEA 0183 のセンテンスは 1 行 1 文で、次の形をしています。

```
$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47
```

- `$` から `*` の前までがボディ
- `*` の後ろ 2 桁が**チェックサム**（ボディ全文字の XOR を 16 進 2 桁で表したもの）
- フィールドはカンマ区切り。空フィールドは「データなし」

トーカー ID は `GP`（GPS）、`GN`（複数 GNSS 統合）、`GL`（GLONASS）などがあります。本実装はトーカーを限定せず、後ろ 3 文字が `GGA` / `RMC` なら受け付けます。

## チェックサム検証

```kotlin
internal fun nmeaChecksum(body: String): Int {
    var checksum = 0
    body.forEach { checksum = checksum xor it.code }
    return checksum and 0xFF
}

internal fun nmeaHasValidChecksum(sentence: String): Boolean {
    val trimmed = sentence.trim()
    if (!trimmed.startsWith('$')) return false
    val star = trimmed.lastIndexOf('*')
    if (star <= 1) return false
    val expected = trimmed.substring(star + 1).trim()
    if (expected.length != 2) return false
    if (expected.any { it.digitToIntOrNull(16) == null }) return false
    return nmeaChecksum(trimmed.substring(1, star)) == expected.toInt(16)
}
```

チェックサムが合わない行は**捨てる**のが基本です。本実装では捨てた回数を `checksumFailures` として HUD に出し、ケーブル不良やボーレート違いに気づけるようにしました。

## GGA（位置・高度・衛星数）

`$GPGGA` の主なフィールドは次のとおりです。

| index | 内容 | 例 |
|---|---|---|
| 1 | UTC 時刻 `hhmmss.sss` | `123519` |
| 2 | 緯度 `ddmm.mmmm` | `4807.038` |
| 3 | 緯度半球 `N` / `S` | `N` |
| 4 | 経度 `dddmm.mmmm` | `01131.000` |
| 5 | 経度半球 `E` / `W` | `E` |
| 6 | フィックス品質（0=無効, 1=GPS, 2=DGPS, 4=RTK Fixed, 5=RTK Float…） | `1` |
| 7 | 衛星数 | `08` |
| 8 | HDOP | `0.9` |
| 9 | 楕円体高（MSL） | `545.4` |
| 11 | ジオイド差 | `46.9` |

**品質 0 のときは緯度経度を採用しない**のが重要です。電源投入直後は `$GPGGA,,,,,,0,00,,,M,,M,,*...` のような「フィックス無し」が延々と流れます。

```kotlin
val fixQuality = NmeaFixQuality.fromCode(fields[6].trim().toIntOrNull() ?: 0)
val position = if (fixQuality == NmeaFixQuality.INVALID) {
    null
} else {
    parseNmeaPosition(fields[2], fields[3], fields[4], fields[5])
}
```

## RMC（速度・方位・日付）

`$GPRMC` は移動体向けの推奨センテンスで、速度と方位が入ります。

| index | 内容 | 例 |
|---|---|---|
| 1 | UTC 時刻 | `123519` |
| 2 | ステータス `A`（有効）/ `V`（無効） | `A` |
| 3–6 | 緯度・半球・経度・半球 | `4807.038,N,01131.000,E` |
| 7 | 対地速度（**ノット**） | `022.4` |
| 8 | 対地方位（真北基準・度） | `084.4` |
| 9 | 日付 `ddmmyy` | `230394` |
| 10–11 | 磁気偏角と `E`/`W` | `003.1,W` |

`status = V` のときは位置も速度も信用しません。本実装では速度 0・`fix = false` に落とします。

```kotlin
val active = fields[2].trim() == "A"
val position = if (active) {
    parseNmeaPosition(fields[3], fields[4], fields[5], fields[6])
} else {
    null
}
```

## 速度はノット、距離はメートル

RMC の速度はノットです。サイコンの表示は km/h なので `1 kn = 1.852 km/h` で変換します。

```kotlin
internal const val NMEA_KNOTS_TO_KMH = 1.852

internal fun knotsToKmh(knots: Double): Double = knots * NMEA_KNOTS_TO_KMH
```

`022.4` ノットなら `41.48 km/h` です。ロードバイクのダウンヒルとしては妥当ですが、通勤用バイクだと出ない値なので、疑似ストリームでは 0〜22 km/h に抑えています。

## `ddmm.mmmm` → 10 進度

NMEA の座標は「度 + 分」の連結表記です。`4807.038` は 48 度 7.038 分であり、`48.07038` ではありません。

```kotlin
internal fun parseNmeaCoordinate(rawValue: String, hemisphere: String): Double? {
    if (rawValue.isBlank()) return null
    val value = rawValue.trim().toDoubleOrNull() ?: return null
    if (!value.isFinite() || value < 0.0) return null
    val degrees = floor(value / 100.0)
    val minutes = value - degrees * 100.0
    if (minutes >= 60.0) return null          // 分が 60 以上は壊れたデータ
    val decimal = degrees + minutes / 60.0
    return when (hemisphere.trim().uppercase()) {
        "N", "E" -> decimal
        "S", "W" -> -decimal
        else -> null
    }
}
```

- `4807.038, N` → `48 + 7.038/60 = 48.1173`
- `01131.000, E` → `11 + 31/60 = 11.516666…`
- `3348.000, S` → `-33.8`
- `07036.000, W` → `-70.6`

緯度は 90 度、経度は 180 度を超えたら不正として弾きます。半球記号の取り違え（緯度に E/W が来るなど）も拒否します。

# 走行距離の積算と GPS の揺れ対策

走行距離は、連続する 2 つのフィックスのハバサイン距離を足し上げます。

```kotlin
internal fun nmeaDistanceMeters(from: NmeaLocation, to: NmeaLocation): Double {
    val dLat = Math.toRadians(to.latitude - from.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * 6_371_000.0 * atan2(sqrt(a), sqrt(1 - a))
}
```

ただし生の差分をそのまま足すと、停止中でも 1m 前後の揺れで距離が増え続けます。そこで次の 2 つを入れています。

- **0.5m 未満の移動は無視**（停止中のジッタ対策）
- **1km 超の移動は無視**（トンネル明けや GPS の飛び対策）

```kotlin
if (moved >= minMovementMeters && moved <= NMEA_MAX_ACCEPTED_JUMP_METERS) {
    distance += moved
}
```

また、走行軌跡は「前回の軌跡点から 0.5m 以上動いたときだけ」追加し、`trackCapacity`（デモでは 800 点）で古い点を落とします。1Hz で 800 点＝約 13 分ぶんの軌跡です。

# サイコン風 HUD の実装

HUD は黒地に緑の等幅数字で、車載端末らしい見た目にしました。上から順に次の情報を出します。

| 要素 | 内容 |
|---|---|
| メイン速度 | 現在速度 km/h（64sp・等幅） |
| 方位 | `084° E` のような 16 方位付き表示 |
| FIX バッジ | フィックス有無（`FIX 3D` / `NO FIX`） |
| DIST | 積算距離 km（小数 2 桁） |
| ALT | 高度 m（GGA の MSL） |
| SAT | 衛星数（2 桁ゼロ埋め） |
| NMEA | 受信センテンス数（チェックサム失敗時は警告色） |
| 座標 / UTC | 現在地と GPS 時刻 |
| 生センテンス | 直近の NMEA を 1 行表示 |
| 進捗バー | 疑似ストリームの再生位置 |

速度は `CycleComputerSnapshot.speedKmh` をそのまま表示するだけです。

```kotlin
Text(
    text = String.format(Locale.US, "%.1f", snapshot.speedKmh),
    color = NMEA_ACCENT,
    fontSize = 64.sp,
    fontFamily = FontFamily.Monospace,
)
```

方位は数値だけだと直感的でないので、16 方位へ丸めます。

```kotlin
private fun formatNmeaBearing(degrees: Double): String {
    val directions = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val normalized = nmeaNormalizeDegrees(degrees)
    val direction = directions[((normalized + 22.5) / 45.0).toInt() % directions.size]
    return String.format(Locale.US, "%03.0f° %s", normalized, direction)
}
```

# 地図：軌跡 Polyline と追従カメラ

地図は MapConductor の `MapLibreMapView` と `OpenMobileMapsMapView` を用意し、`if` で切り替えます。どちらにも同じ `mapContent` を渡すので、軌跡と自転車マーカーの定義は 1 か所です。

```kotlin
val mapContent: @Composable MapViewScope.() -> Unit = {
    if (trackState.points.size >= 2) {
        Polyline(trackState)
    }
    Marker(bikeMarker)
}
```

軌跡は `PolylineState` の `points` を差し替えるだけで伸びます。

```kotlin
LaunchedEffect(snapshot) {
    if (snapshot.track.isEmpty()) return@LaunchedEffect
    trackState.points = snapshot.track.map { GeoPoint(it.latitude, it.longitude) }
    snapshot.position?.let { position ->
        bikeMarker.position = GeoPoint(position.latitude, position.longitude)
    }
    moveCamera(snapshot.position, snapshot.bearingDegrees)
}
```

カメラは進行方向を上にし、チルト 50 度で少し先を見るナビ視点にしています。

```kotlin
val target = MapCameraPosition(
    position = position,
    zoom = 17.0,
    tilt = 50.0,
    bearing = nmeaNormalizeDegrees(bearing ?: 0.0),
)
activeState.moveCameraTo(target, durationMillis = 300L)
```

`bearing` は RMC の対地方位をそのまま使います。RMC に方位が無い場合は、直前の点との初期方位を計算して補います。

```kotlin
internal fun nmeaInitialBearing(from: NmeaLocation, to: NmeaLocation): Double {
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val dLon = Math.toRadians(to.longitude - from.longitude)
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return nmeaNormalizeDegrees(Math.toDegrees(atan2(y, x)))
}
```

プロバイダを切り替えるときは、いま見ているカメラをそのまま引き継ぎます。MapLibre と Open Mobile Maps ではチルトの表現が違いますが、位置・ズーム・方位は共通の `MapCameraPosition` で渡せます。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    val source = if (useOpenMobileMaps) {
        mapLibreState.cameraPosition
    } else {
        openMobileMapsState.cameraPosition
    }
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(source)
    } else {
        mapLibreState.moveCameraTo(source)
    }
}
```

なお Open Mobile Maps は OpenGL ES 3.2 対応の実機が必要です。エミュレータでは真っ白になることがあるため、比較スクショは実機前提です。

# 疑似 NMEA ストリーム再生

実機が無くても HUD と軌跡を確認できるよう、東京駅 → 皇居外苑 → 半蔵門 → 北の丸公園 → 神田 → 東京駅の周回（約 4.3km）を 10 ウェイポイントで定義し、区間ごとに 10 サンプルへ線形補間して NMEA を生成しています。

```kotlin
private val NMEA_SIMULATION_WAYPOINTS = listOf(
    NmeaSimulationWaypoint(NmeaLocation(35.68124, 139.76712), 0.0, 4.0),
    NmeaSimulationWaypoint(NmeaLocation(35.67900, 139.76200), 12.0, 3.5),
    // …
)
```

生成するセンテンスも**本物と同じチェックサム計算**を通します。テスト側でも全 180 行のチェックサムを検証しているので、パーサの回帰テストとデモのデータ生成を兼ねています。

```kotlin
internal fun simulatedNmeaStream(): List<String> {
    val sentences = ArrayList<String>()
    NMEA_SIMULATION_WAYPOINTS.zipWithNext().forEach { (from, to) ->
        val course = nmeaInitialBearing(from.location, to.location)
        for (step in 0 until NMEA_SIMULATION_STEPS_PER_SEGMENT) {
            // 位置・速度・高度を補間して GGA と RMC を 1 行ずつ追加
            sentences += nmeaSentenceWithChecksum(buildGgaBody(/* … */))
            sentences += nmeaSentenceWithChecksum(buildRmcBody(/* … */))
        }
    }
    return sentences
}
```

再生は `150ms` 間隔で 1 行ずつ `acceptRaw()` に流すだけです。1 秒に 1 回の実機より速く、デモとして軌跡が伸びる様子を確認しやすくしています。

```kotlin
LaunchedEffect(playing, resetToken) {
    if (!playing) return@LaunchedEffect
    while (playing && index < stream.size) {
        snapshot = computer.acceptRaw(stream[index])
        index += 1
        delay(NMEA_PLAYBACK_INTERVAL_MS)
    }
    if (index >= stream.size) playing = false
}
```

# Lock Task Mode（キオスク）で専用端末にする

自転車のハンドルに付ける端末は、ホームに戻られたり通知を触られたりすると困ります。Android の **Lock Task Mode**（画面ピン留めの強化版）で 1 アプリに固定します。

## 画面ピン留めと Device Owner の違い

| 方式 | 設定 | 挙動 |
|---|---|---|
| 画面ピン留め | ユーザーが「ピン留め」を選ぶ、または `startLockTask()` | 確認ダイアログが出る。ホーム・戻るで解除できる |
| Device Owner + Lock Task | `dpm set-device-owner` で端末を管理下に置き、対象パッケージを許可 | ダイアログ無しで固定。ステータスバーやキーガードも無効化できる |

本デモの「画面ピン留め」ボタンは `Activity.startLockTask()` を呼ぶだけです。

```kotlin
kioskMessage = runCatching {
    activity.startLockTask()
    "Lock Task を要求しました（Device Owner / ピン留め設定が必要）"
}.getOrElse { error ->
    "Lock Task 不可: ${error.javaClass.simpleName}"
}
```

Device Owner が設定されていない一般端末では、確認ダイアログが出るか、ポリシーによっては例外になります。デモでは結果を HUD に表示して、失敗してもアプリが落ちないようにしています。

## 本物のキオスクにする手順

Raspberry Pi の LineageOS を初期化直後の状態で用意し、次のように設定します。

1. Device Admin Receiver を実装したうえで、ADB から Device Owner にする

```sh
adb shell dpm set-device-owner \
  com.example.mapconductorprc/.kiosk.CycleDeviceAdminReceiver
```

2. アプリ側で対象パッケージを Lock Task 許可にし、ステータスバーを無効化する

```kotlin
val dpm = context.getSystemService(DevicePolicyManager::class.java)
dpm.setLockTaskPackages(admin, arrayOf(context.packageName))
dpm.setStatusBarDisabled(admin, true)
dpm.setKeyguardDisabled(admin, true)
activity.startLockTask()
```

3. `AndroidManifest.xml` の Activity に属性を付ける

```xml
<activity
    android:name=".MainActivity"
    android:lockTaskMode="if_whitelisted"
    android:screenOrientation="landscape"
    android:keepScreenOn="true" />
```

4. 画面の消灯・スリープを止める

```sh
adb shell settings put system screen_off_timeout 2147483647
adb shell svc power stayon true
```

5. 必要ならホームアプリ化して起動時に自動で開く（`HOME` カテゴリの Intent Filter）

LineageOS は GApps 無しでも動くので、キオスク端末としてはむしろ好都合です。ただし **Device Owner は端末の初期化直後でないと設定できない**（既存アカウントがあると失敗する）ので、SD カードへ書き込んだ直後に済ませてください。

:::note warn
`setLockTaskPackages` / `setStatusBarDisabled` は Device Owner 権限が必要です。個人のスマホで試すと「端末が管理されています」状態になるため、必ず検証用端末で行ってください。
:::

# テスト

パーサと積算ロジックは Android に依存しないので、JVM の JUnit4 で 21 ケースを固定しました。

- チェックサム：既知の `$GPGGA…*47` / `$GPRMC…*6A` を受理、1 文字改変・`$` 欠落・16 進でない値を拒否
- センテンス生成：ボディから組み立てた文字列が既知のセンテンスと一致
- GGA：緯度 `48.1173`、経度 `11.516666…`、高度 `545.4`、ジオイド差 `46.9`、衛星数 8、HDOP 0.9
- RMC：速度 `22.4kn`、方位 `84.4°`、日付、磁気偏角 `W` を負値として解釈
- 南半球・西経（`33°48'S`, `70°36'W`）、分 60 以上、未知の半球記号、緯度 90 度超を拒否
- 品質 0 の GGA、ステータス V の RMC は位置を捨てる
- ノット→km/h、角度の 0〜360 正規化、ハバサイン距離（緯度 1 度 ≒ 1111.95m）、初期方位（北 0°・東 90°）
- 疑似ストリーム 180 行の全チェックサム検証、GGA/RMC の交互性
- ストリーム再生で距離が 4.0〜4.5km、軌跡 80 点超、衛星数 11
- 不正チェックサムで `checksumFailures` が増え、状態が変わらない
- ノーフィックスで速度 0・`fix = false`
- 軌跡の容量上限（10 点）と `reset()` の初期化

```sh
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

# ハマりどころ

- **チェックサムを省かない。** USB シリアルの文字化けやボーレート違いは、チェックサム不正として現れます。捨てた回数を画面に出すと原因切り分けが早いです。
- **GGA の品質 0 を位置として扱わない。** 起動直後は `0,00` のセンテンスが流れます。ここを通すと東京駅からいきなり 0,0 へ飛びます。
- **RMC の速度はノット。** km/h と混同すると 1.852 倍ずれます。
- **磁気偏角の `W` は負値。** `003.1,W` は `-3.1` 度です。本デモでは表示に使いませんが、パース結果には符号を付けています。
- **`ddmm.mmmm` をそのまま 10 進度にしない。** 分を 60 で割るのを忘れると、緯度が 48.07038 のような値になります。
- **停止中のジッタで距離が伸びる。** 0.5m 未満を捨てる、1km 超の飛びを捨てる、の 2 段階が効きます。
- **Lock Task は Device Owner 前提。** 一般端末では確認ダイアログ止まりです。検証は初期化直後の端末で。
- **Open Mobile Maps は GLES 3.2 必須。** エミュレータでは描画されないことがあります。
- **カタログ登録は別コミット。** 本画面は `CatalogScreen.kt` を触らない制約で実装しているため、一覧への追加はカタログ側で行います。

# スクショ差し込みリスト

- [x] `screenshots/demo-nmea-cycle-computer.png` — 疑似ストリーム再生中の HUD（速度・距離・高度・衛星数）（エミュレータ撮影済み）
- [ ] `screenshots/issue-44-nmea-cycle-track.png` — 周回後の走行軌跡 Polyline と追従カメラ
- [ ] `screenshots/issue-44-nmea-cycle-omm.png` — Open Mobile Maps に切り替えた同一画面
- [ ] `screenshots/issue-44-nmea-cycle-kiosk.png` — 画面ピン留め後のキオスク表示
- [ ] `screenshots/issue-44-nmea-cycle-device.png` — Raspberry Pi + 7 インチ画面 + USB GPS の実機

# 実機での記録表（未計測）

| 項目 | 構成 | 結果 | メモ |
|---|---|---|---|
| USB GPS 認識 | VK-162 / Pi 4B | TODO | `/dev/ttyACM0` か確認 |
| ボーレート | 9600bps 8N1 | TODO | u-blox は 9600 が多い |
| フィックス時間 | 屋外・コールドスタート | TODO | 30 秒〜数分 |
| 速度精度 | 実走 | TODO | RMC のノットと車速を比較 |
| 距離精度 | 既知の周回コース | TODO | ハバサイン積算と実距離を比較 |
| Lock Task | Device Owner 設定後 | TODO | 再起動後も維持されるか |
| 消費電力 | 5V 入力 | TODO | 画面常時点灯時の電流 |

# まとめ

- Android に GPS HAL が無い環境（Raspberry Pi + LineageOS）でも、USB GPS の NMEA 0183 を直接パースすれば速度・方位・高度・衛星数まで取れます。
- チェックサム XOR、`ddmm.mmmm` の度分変換、ノット→km/h、品質 0 / ステータス V の除外がパーサの要点です。
- 走行距離はハバサイン積算に「0.5m 未満を捨てる」「1km 超を捨てる」を入れると、停止中やトンネル明けでも破綻しません。
- MapConductor の `PolylineState` と `MapCameraPosition` を使えば、軌跡描画と進行方向への追従カメラは数十行で書けます。
- 専用端末化は Lock Task Mode + Device Owner が本命。デモのボタンは `startLockTask()` の入口として置いています。

# 参考

- [MapConductor](https://github.com/MapConductor)
- [NMEA 0183 のセンテンス一覧（gpsinformation.org）](https://gpsinformation.org/dale/nmea.htm)
- [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android)
- [Android Developers: Lock task mode](https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode)
- [KonstaKANG: LineageOS for Raspberry Pi](https://konstakang.com/devices/rpi4/LineageOS21/)
