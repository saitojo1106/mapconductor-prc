<!--
タイトル: 【Android】MapConductor で現在地追従モードを作る ― FusedLocationProvider と精度円・追従ON/OFF・エミュレータ位置モック
タグ: Android, Kotlin, JetpackCompose, MapLibre, MapConductor, 位置情報
-->

# はじめに

地図アプリの最初の一歩は「現在地を出す」ことです。ただし実際に作ると、次のような細かい要件が一気に増えます。

- 位置情報の権限が無いときのガイドと再要求
- 現在地マーカーに加えて、精度（accuracy）を表す `Circle`
- 「現在地に追従（Follow Mode）」の ON/OFF。ユーザーが地図をパンしたら自動解除
- 実機・エミュレータで位置が取れないときの代替手段
- MapLibre と Open Mobile Maps の切り替えとカメラ引き継ぎ

今回は MapConductor 1.3.1 の `MarkerState` / `CircleState` と、Android の位置情報 API（FusedLocationProvider + LocationManager フォールバック）を組み合わせて、これを1画面にまとめました。実装は `CurrentLocationScreen.kt` です。

<!-- スクリーンショット: 代表カットは screenshots/demo-current-location.png（ヘッドレスエミュレータ）。Open Mobile Maps と未撮影カットは実機撮影待ち。 -->
![現在地デモの初期表示（位置情報の権限案内と操作パネル・エミュレータ撮影）](screenshots/demo-current-location.png)

> このスクリーンショットはヘッドレスエミュレータ（MapLibre）で撮影しました。Open Mobile Maps 版と未撮影カットは OpenGL ES 3.2 対応の実機で撮影してください。

完成コード: https://github.com/saitojo1106/mapconductor-prc
画面本体: `app/src/main/java/com/example/mapconductorprc/demos/CurrentLocationScreen.kt`
位置情報ラッパー: `app/src/main/java/com/example/mapconductorprc/location/DeviceLocationSource.kt`
純粋ロジック: `app/src/main/java/com/example/mapconductorprc/demos/CurrentLocationLogic.kt`

:::note info
このドラフトの時点で、`:app:testDebugUnitTest`（新規7件を含む全テスト）と `:app:assembleDebug` の成功までは確認済みです。代表スクリーンショットはヘッドレスエミュレータで撮影済みです。実機での位置取得・権限ダイアログ・OMM 表示は未取得のため、確認項目として残しています。特に Open Mobile Maps 側は OpenGL ES 3.2 対応の実機で確認してください。
:::

# できあがったもの

| 機能 | 実装 |
|---|---|
| 権限リクエスト | `rememberLauncherForActivityResult` + `ACCESS_FINE/COARSE_LOCATION`。未許可時は中央にガイドカード |
| 現在地取得 | `FusedLocationProviderClient`（`PRIORITY_HIGH_ACCURACY`、2秒間隔）。Play Services が無い／開始に失敗したら `LocationManager` へフォールバック |
| 現在地マーカー | `MarkerState`（`ColorDefaultIcon`、ラベル「現在地」） |
| 精度円 | `CircleState`。`location.accuracy` を 5〜80m に丸めて `radiusMeters` に反映 |
| 追従モード | 新しい fix が来たら現在地を画面中心へ。`onCameraMoveStart` でユーザー操作を検知して自動 OFF |
| 疑似現在地 | 東京駅を中心に半径約35mを1秒1歩で周回するシミュレーション。権限が無くても動作確認できる |
| プロバイダ切替 | MapLibre ↔ Open Mobile Maps。切替時にカメラ位置を引き継ぎ |

# 依存と Manifest

`FusedLocationProviderClient` を使うため、Play Services の location だけ追加しました。MapLibre / OpenMobileMaps の BOM は既存のままです。

```toml:gradle/libs.versions.toml
playServicesLocation = "21.3.0"

play-services-location = { group = "com.google.android.gms", name = "play-services-location", version.ref = "playServicesLocation" }
```

```kotlin:app/build.gradle.kts
implementation(libs.play.services.location)
```

```xml:app/src/main/AndroidManifest.xml
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
```

`minSdk = 26` なので、実行時権限は `checkSelfPermission` と Activity Result API で扱えます。

# 位置情報の取得：Fused を優先して LocationManager へ落とす

`FusedLocationProviderClient` は Google Play Services が入っていない端末では使えません。また、権限や設定の状態によっては `requestLocationUpdates` が失敗します。そこで薄いラッパーを作り、**Fused が使えなければ自動で `LocationManager` に切り替える**形にしました。

```kotlin:location/DeviceLocationSource.kt
class DeviceLocationSource(context: Context) {
    private val fusedClient by lazy {
        LocationServices.getFusedLocationProviderClient(appContext)
    }
    private val locationManager by lazy {
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    fun start(onFix: (LocationFix) -> Unit, onUnavailable: (String) -> Unit) {
        if (started) return
        started = true
        if (playServicesAvailable()) {
            startFused(onFix) { reason -> startPlatform(onFix, onUnavailable, reason) }
        } else {
            startPlatform(onFix, onUnavailable, "Google Play Services が利用できません")
        }
    }
}
```

Fused 側のリクエストはこうです。精度優先・2秒間隔・1m 以上の移動で通知します。

```kotlin
val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_000L)
    .setMinUpdateIntervalMillis(1_000L)
    .setMinUpdateDistanceMeters(1f)
    .build()
fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
    .addOnFailureListener { error ->
        stop()
        onFailure(error.message ?: "FusedLocationProvider を開始できませんでした")
    }
```

`LocationManager` 側は GPS と NETWORK の有効なプロバイダだけを登録し、`getLastKnownLocation` があれば先に1件流します。最後に取得結果を UI 用のデータクラスへ正規化します。

```kotlin
data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double?,
    val bearingDegrees: Double?,
    val backend: LocationBackend,
    val timestampMillis: Long,
)
```

`Location.hasAccuracy()` / `hasBearing()` が false のときは `null` にしておき、UI 側で既定値に丸めます。ここを `0.0` で埋めると精度円が消えて「壊れた」ように見えるので注意してください。

# 権限 UI：未許可ならガイド、許可後は自動で測位開始

Compose では `ActivityResultContracts.RequestMultiplePermissions` を使います。FINE と COARSE を同時に要求し、どちらかが許可されれば測位を開始します（Android 12 以降は COARSE のみ許可されるケースがあるため）。

```kotlin
val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions(),
) { result ->
    val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
        result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
        hasLocationPermission(context)
    permissionGranted = granted
    if (!granted) {
        statusMessage = "権限が拒否されました。「疑似現在地」で動作を確認できます"
    }
}
```

測位の開始・停止は `DisposableEffect` にまとめます。画面を離れたら必ず `stop()` し、疑似モードに切り替えたら端末の測位を止めます。

```kotlin
DisposableEffect(permissionGranted, simulationEnabled) {
    val source = DeviceLocationSource(context)
    if (permissionGranted && !simulationEnabled) {
        source.start(
            onFix = { fix -> latestFix = fix },
            onUnavailable = { reason -> statusMessage = "$reason（疑似現在地で試せます）" },
        )
    }
    onDispose { source.stop() }
}
```

# 精度円は「そのまま」ではなく丸める

`location.accuracy` は 3m のこともあれば、屋内で 100m を超えることもあります。そのまま `CircleState.radiusMeters` に入れると、良いときは点にしか見えず、悪いときは画面全体が青くなります。そこで 5〜80m にクランプし、`null` は 30m とみなします。

```kotlin
internal fun accuracyRadiusMeters(accuracyMeters: Double?): Double =
    (accuracyMeters ?: DEFAULT_ACCURACY_METERS).coerceIn(MIN_ACCURACY_METERS, MAX_ACCURACY_METERS)
```

```kotlin
val accuracyCircle = remember {
    CircleState(
        center = INITIAL_CAMERA.position,
        radiusMeters = DEFAULT_ACCURACY_METERS,
        fillColor = LOCATION_BLUE.copy(alpha = 0.10f),
        strokeColor = LOCATION_BLUE.copy(alpha = 0.45f),
        strokeWidth = 2.dp,
        clickable = false,
        zIndex = 0,
    )
}
```

`MarkerState` と `CircleState` はどちらもプロパティが `MutableState` 裏付けなので、位置更新のたびに `position` / `center` / `radiusMeters` を書き換えるだけで両プロバイダが追従します。地図を描き直す必要はありません。

# 追従モードの設計

## 新しい fix で現在地を中心へ

追従中はカメラの中心を現在地へ移します。ズームはユーザーの操作を尊重しつつ、引いていきすぎている場合だけ 16 倍へ引き上げます。

```kotlin
internal fun followCameraTarget(
    current: MapCameraPosition,
    position: GeoPointInterface,
): MapCameraPosition = current.copy(
    position = GeoPoint(position.latitude, position.longitude),
    zoom = current.zoom.coerceAtLeast(FOLLOW_MIN_ZOOM),
)
```

```kotlin
LaunchedEffect(latestFix) {
    val fix = latestFix ?: return@LaunchedEffect
    val point = GeoPoint(fix.latitude, fix.longitude)
    if (!shouldAcceptFix(appliedPosition, point)) return@LaunchedEffect
    appliedPosition = point
    markerState.position = point
    accuracyCircle.center = point
    accuracyCircle.radiusMeters = accuracyRadiusMeters(fix.accuracyMeters)
    if (followEnabled) centerCameraOn(point)
}
```

## ユーザーのパンで自動解除する

MapConductor の `MapView` は `onCameraMoveStart` / `onCameraMove` / `onCameraMoveEnd` を出します。ただし**自分のプログラム移動でも同じイベントが来る**ため、そのまま「動いたら追従OFF」にすると、位置更新のたびに追従が切れてしまいます。

そこで「プログラム移動を開始した時刻」を覚えておき、600ms 以内のカメラ移動はプログラム発とみなします。

```kotlin
fun centerCameraOn(position: GeoPoint) {
    lastProgrammaticMoveAt = SystemClock.elapsedRealtime()
    activeState.moveCameraTo(
        followCameraTarget(activeState.cameraPosition, position),
        durationMillis = 350L,
    )
}

fun handleCameraMoveStart() {
    val isProgrammatic =
        SystemClock.elapsedRealtime() - lastProgrammaticMoveAt < 600L
    if (!shouldKeepFollowMode(followEnabled, isProgrammatic)) {
        followEnabled = false
    }
}
```

```kotlin
internal fun shouldKeepFollowMode(followEnabled: Boolean, isProgrammaticMove: Boolean): Boolean =
    followEnabled && isProgrammaticMove
```

`onCameraMoveEnd` のリセットに頼らないのは、プロバイダや操作によっては move end が来ないことがあるためです。時刻ウィンドウ方式なら、ユーザーがパンした瞬間に確実に解除できます。

## GPS の揺れを消す

停止中でも GPS は 1〜2m 揺れます。毎フレーム反映するとマーカーが震えるので、前回反映位置から 1.5m 以上動いたときだけ更新します。

```kotlin
internal fun shouldAcceptFix(
    previous: GeoPointInterface?,
    next: GeoPointInterface,
    minMeters: Double = LOCATION_MIN_MOVE_METERS,
): Boolean = previous == null || distanceMetersBetween(previous, next) >= minMeters
```

# 疑似現在地シミュレーション

エミュレータの位置モックは便利ですが、設定を忘れると「動かない画面」に見えます。そこで**アプリ内に疑似現在地**を用意しました。東京駅を中心に半径約35mを30歩で1周し、精度も 8〜16m の範囲で揺らします。

```kotlin
internal fun simulatedFixAt(center: GeoPointInterface, tick: Int): SimulatedFix {
    val step = ((tick % 30) + 30) % 30
    val bearing = step * (360.0 / 30)
    val radius = 35.0 + 8.0 * sin(step * 2.0 * Math.PI / 10.0)
    val accuracy = 12.0 + 4.0 * sin(step * 2.0 * Math.PI / 15.0)
    return SimulatedFix(
        position = destinationPoint(center, bearing, radius),
        accuracyMeters = accuracy,
        bearingDegrees = bearing,
    )
}
```

```kotlin
LaunchedEffect(simulationEnabled) {
    if (!simulationEnabled) return@LaunchedEffect
    while (true) {
        val fix = simulatedFixAt(SIMULATION_CENTER, simulationTick)
        latestFix = LocationFix(...)
        simulationTick += 1
        delay(1_000L)
    }
}
```

半径・精度の揺れは「1周＝30歩」で割り切れる周期にしてあります。こうしておくと `tick = 0` と `tick = 30` が同じ座標になり、「1周したら開始点へ戻る」ことをユニットテストで検証できます。

`destinationPoint` は球面近似（haversine の逆算）で、緯度経度から方位・距離で次の点を出します。テストでは北へ100m進めた点の距離が 100m ± 0.5m になることを確認しています。

# プロバイダ切り替えとカメラ引き継ぎ

既存のサンプルと同じく、両方の `MapViewState` を作っておき、表示だけを切り替えます。切り替え時は今見ているカメラを移します。

```kotlin
LaunchedEffect(useOpenMobileMaps) {
    if (useOpenMobileMaps) {
        openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
    } else {
        mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
    }
}
```

マーカーと精度円は `MapViewScope` の共通コンテンツとして一度だけ定義し、どちらの `MapView` にも同じものを渡します。

```kotlin
val mapContent: @Composable MapViewScope.() -> Unit = {
    Circle(accuracyCircle)
    Marker(markerState)
}
```

# エミュレータで位置をモックする手順

疑似現在地ボタンがあるので必須ではありませんが、Fused 経路を試すときはエミュレータの位置を使います。

## Android Studio の Extended Controls から

1. エミュレータ右側の `…`（Extended Controls）→ **Location**
2. 地図上をクリックするか、緯度・経度を入力して **Set Location**
3. 単発の位置はこれで反映されます（東京駅なら `35.6812, 139.7671`）

## adb から直接流し込む

```bash
# 経度→緯度の順であることに注意
adb emu geo fix 139.7671 35.6812

# 周回させたい場合はシェルで回す
for i in $(seq 0 29); do
  adb emu geo fix $(python3 -c "import math;print(139.7671+0.0004*math.cos($i*math.pi/15))") \
                   $(python3 -c "import math;print(35.6812+0.0004*math.sin($i*math.pi/15))")
  sleep 1
done
```

## GPX / KML のルート再生

Extended Controls → Location → **Routes** で GPX/KML を読み込むと、移動しながらの追従を確認できます。東京駅周辺の短い GPX を用意するのが手軽です。

:::note warn
`adb emu geo fix` は「エミュレータの位置を変える」だけで、アプリ側の権限が無いと何も表示されません。まずアプリ内の権限ダイアログを許可してください。
:::

# 動作確認

```bash
ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:testDebugUnitTest
# CurrentLocationLogicTest 7 tests / 既存テスト含め BUILD SUCCESSFUL

ANDROID_HOME=/Users/saitoujou/Library/Android/sdk ./gradlew :app:assembleDebug
# BUILD SUCCESSFUL
```

- 追加したファイル：
  - `app/src/main/java/com/example/mapconductorprc/demos/CurrentLocationScreen.kt`
  - `app/src/main/java/com/example/mapconductorprc/demos/CurrentLocationLogic.kt`
  - `app/src/main/java/com/example/mapconductorprc/location/DeviceLocationSource.kt`
  - `app/src/test/java/com/example/mapconductorprc/demos/CurrentLocationLogicTest.kt`
  - 本記事ドラフト
- 編集したファイル：`AndroidManifest.xml`（位置情報権限）、`gradle/libs.versions.toml` / `app/build.gradle.kts`（play-services-location）
- 編集していないファイル：`CatalogScreen.kt`、`MainActivity.kt`、`HelloMapScreen.kt`

# 実機での記録表（未計測）

| 操作 | 期待される結果 | 実測 | 備考 |
|---|---|---|---|
| 初回起動（権限未許可） | 中央にガイドカード、背景は東京駅の地図 | TODO | |
| 「位置情報を許可する」→ 許可 | ダイアログ後に測位開始、マーカーと精度円が出る | TODO | Android 12+ は COARSE のみ選択も試す |
| 許可を拒否 → 「疑似現在地で試す」 | 東京駅周辺を周回、追従ONでカメラが追う | TODO | |
| 地図をパン | 追従が自動で OFF、ステータスが「追従: OFF」 | TODO | プログラム移動では切れないこと |
| 「現在地へ」 | 追従ONに戻り現在地が中心 | TODO | |
| 「追従: ON」を押す | 現在地が中心、以後の fix で追従 | TODO | |
| プロバイダ切替（追従ON中） | カメラ位置維持、マーカー・円も維持 | TODO | |
| 疑似OFF → 端末測位へ復帰 | Fused の fix に切り替わる | TODO | |
| 機内モード + 疑似OFF | 測位不可メッセージ、疑似の案内 | TODO | |
| Open Mobile Maps で表示 | 精度円が同じ半径で描画される | TODO | OpenGL ES 3.2 実機必須 |

# スクショ差し込みリスト

- [x] `screenshots/demo-current-location.png` — 権限未許可のガイドカード（エミュレータ撮影済み）
- [ ] `screenshots/issue-17-current-location-follow-on.png` — 現在地マーカー＋精度円、追従ON
- [ ] `screenshots/issue-17-current-location-follow-off.png` — パン後の追従OFF状態
- [ ] `screenshots/issue-17-current-location-simulation.png` — 疑似現在地で周回中
- [ ] `screenshots/issue-17-current-location-openmobilemaps.png` — Open Mobile Maps 側の同一表示
- [ ] `screenshots/issue-17-current-location-emulator-location.png` — Extended Controls の Location 設定画面

# まとめ

- 位置情報は `FusedLocationProviderClient` を優先し、Play Services が無い／失敗したら `LocationManager` へ落とすと、エミュレータを含む環境差を吸収できます
- `MarkerState` と `CircleState` はプロパティ書き換えだけで両プロバイダが追従するため、現在地表示は「fix を1つの State に集約 → 描画側で反映」の一方向にすると壊れにくいです
- 追従モードは「プログラム移動の時刻ウィンドウ」でユーザー操作と区別するのが実装しやすく、`onCameraMoveEnd` が来ないプロバイダでも安全に解除できます
- 疑似現在地をアプリ内に持っておくと、権限拒否・測位失敗・エミュレータ設定忘れのすべてを同じ画面で検証できます

# 参考リンク

- [Android Developers: FusedLocationProviderClient](https://developer.android.com/develop/sensors-and-location/location/change-location-settings)
- [Android Developers: 位置情報の権限](https://developer.android.com/develop/sensors-and-location/location/permissions)
- [Android Developers: エミュレータで位置を設定する](https://developer.android.com/studio/run/emulator#location)
- [MapConductor: android-for-maplibre（tag 1.3.1）](https://github.com/MapConductor/android-for-maplibre/tree/1.3.1)
- [MapConductor: android-for-openmobilemaps（tag 1.3.1）](https://github.com/MapConductor/android-for-openmobilemaps/tree/1.3.1)
