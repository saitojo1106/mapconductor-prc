<!--
タイトル: MapConductor 1.3.1 を Kotlin Multiplatform 視点で解剖する ― core / compose の依存境界と共有モデル設計
タグ: Android, Kotlin, KotlinMultiplatform, JetpackCompose, MapConductor
-->

# はじめに

MapConductor は MapLibre / Google Maps / Open Mobile Maps などを同じ API で扱える Android 向けの地図抽象化ライブラリです。この記事では **1.3.1 の `core` と `compose`、各プロバイダ AAR** を Kotlin Multiplatform（以下 KMP）視点で読み、次の 3 つを整理します。

1. どのクラスがすでに `commonMain` へ持っていけるのか
2. Android SDK に固定されている境界はどこか
3. その境界を壊さずに、アプリ側で共有モデルを設計するにはどうするか

対象リポジトリは、MapConductor の各機能をデモする Android アプリです。Issue #35 として、共有モデルとアダプタのサンプル実装、変換ロジックのユニットテスト、この記事を追加しました。

- サンプル: `app/src/main/java/com/example/mapconductorprc/demos/KmpSharedModelDemo.kt`
- テスト: `app/src/test/java/com/example/mapconductorprc/demos/KmpSharedModelDemoTest.kt`
- 検証環境: Kotlin 2.4.10 / AGP 9.4.1 / MapConductor BOM 1.3.1

:::note info
この記事の分類は **1.3.1 の AAR と Maven Central の sources jar を静的解析した結果**です。iOS / Desktop での実ビルドや、KMP 版 MapConductor の存在を確認したものではありません。数値は「その AAR のそのバージョン」での実測です。
:::

# 先に結論

依存境界を 4 層に分けると、次のようになります。

| 層 | 代表的な型 | KMP への距離 | 主なブロッカー |
|---|---|---|---|
| 値オブジェクト・数理 | `GeoPoint` / `GeoRectBounds` / `MapCameraPosition` / `spherical` / `geometry` / `zoom` | **近い**。ほぼ純粋 Kotlin | `java.io.Serializable`、一部の `Offset` / `Dp` |
| 状態モデル | `MarkerState` / `MapViewState` / `*State` | **近いが要改造** | Compose Runtime の `MutableState`、`extra: Serializable` |
| 描画・アイコン | `MarkerIconInterface` / `ColorDefaultIcon` / `MarkerTileRenderer` | **遠い** | `android.graphics.Bitmap` / `Canvas` / `Typeface` / `Drawable` |
| 画面ホスト | `MapViewBase` / `BaseMapViewSaver` / 各プロバイダ | **プラットフォーム固有** | `AndroidView` / `Context` / `Bundle` / 各地図 SDK の View |

いちばん重要な発見は、**`core` の値オブジェクトと数理計算はかなり KMP に近い一方、`compose` は Android Compose そのもの**だということです。`compose` は「Compose Multiplatform でそのまま動く UI 層」ではなく、`AndroidView` と `Context` に強く依存した Android 専用ホストです。ここを混同すると、KMP 化の見積もりを大きく外します。

# 調査方法

Maven Central から AAR と sources jar を取得し、クラス一覧・`javap`・ソースの import を突き合わせました。

```bash
# AAR
unzip -l core-1.3.1.aar
unzip -p core-1.3.1.aar classes.jar > core-classes.jar
jar tf core-classes.jar | grep '\.class$' | wc -l

# sources jar（Maven Central に公開されている）
curl -sSLO https://repo1.maven.org/maven2/com/mapconductor/core/1.3.1/core-1.3.1-sources.jar
curl -sSLO https://repo1.maven.org/maven2/com/mapconductor/compose/1.3.1/compose-1.3.1-sources.jar
```

## 実測値

| モジュール | class ファイル | `.kt` ソース | `android.*` import を含むソース | `java.*` import を含むソース | `androidx.compose.*` import を含むソース |
|---|---:|---:|---:|---:|---:|
| `core` | 432 | 152 | 25 | 26 | 31 |
| `compose` | 66 | 23 | 6 | 6 | 23 |

`core` の 152 ファイルのうち **97 ファイル（約 64%）は `android.*` / `java.*` / `androidx.compose.*` を直接 import していません**。ただし「直接 import がない = そのまま commonMain でコンパイルできる」ではありません。参照先の型が Android 依存だったり、`java.util.concurrent` を間接的に使っていたりするためです。それでも「どこから切るか」の当たりを付けるには十分なシグナルです。

## AAR 自体が Android を要求する

`core` の `AndroidManifest.xml` は次の宣言を持っています。

```xml
<uses-sdk android:minSdkVersion="26" />
<uses-feature android:glEsVersion="0x00030000" android:required="true" />
<application android:largeHeap="true" />
```

`core` のバイナリ成果物は AAR で、KMP の `klib` や `*-metadata` は公開されていません。まずこの事実を出発点にします。

# 依存境界マップ

## `core` のパッケージ別マップ

ソースの import を基準にした分類です。「Android」は `android.*`、「JVM」は `java.*`、「Compose」は `androidx.compose.*` を直接 import しているファイル数を表します。

| パッケージ | ファイル数 | Android | JVM | Compose | 代表型 | 評価 |
|---|---:|---:|---:|---:|---|---|
| `core.features` | 2 | 0 | 2 | 0 | `GeoPoint`, `GeoRectBounds` | `Serializable` を外せば共有可 |
| `core.spherical` | 14 | 0 | 0 | 1 | `Spherical`, `WGS84Geodesic` | ほぼ純粋。`Offset` 1 箇所だけ要注意 |
| `core.geometry` | 4 | 0 | 0 | 0 | `OverlayGeometry`, `PolygonRings` | **そのまま共有候補** |
| `core.zoom` | 2 | 0 | 0 | 0 | `WebMercatorZoomAltitudeConverter` | **そのまま共有候補** |
| `core.projection` | 5 | 0 | 0 | 4 | `WebMercator`, `WGS84` | 数理は共有可。`Offset` が API に露出 |
| `core.map` | 17 | 4 | 3 | 6 | `MapCameraPosition`, `MapViewState` | カメラは共有可。View ホストは不可 |
| `core.marker` | 32 | 12 | 3 | 10 | `MarkerState`, `MarkerIconInterface` | 状態は共有可。アイコンが Android 固定 |
| `core.circle` | 8 | 0 | 2 | 1 | `CircleState`, `CircleController` | 状態は共有可。Controller は抽象 |
| `core.polygon` | 15 | 0 | 2 | 1 | `PolygonState`, `PolygonHoleSplit` | 穴分割は共有候補 |
| `core.polyline` | 8 | 1 | 2 | 1 | `PolylineState` | 状態は共有可 |
| `core.raster` | 9 | 1 | 3 | 1 | `RasterLayerState` | 状態は共有可。タイル取得は JVM |
| `core.groundimage` | 9 | 2 | 3 | 1 | `GroundImageState` | 画像処理が Android |
| `core.tileserver` | 4 | 2 | 2 | 0 | `LocalTileServer` | `Socket` / `Context` で JVM / Android |
| `core.geocell` | 4 | 0 | 2 | 2 | `HexGeocell`, `KDTree` | 数理は共有可。`java.util` 依存 |
| `settings` | 1 | 0 | 0 | 1 | `Settings`, `MarkerIconSize` | `Dp` が API に露出 |

この表で面白いのは、**`core.features` の 2 ファイルが `java.io.Serializable` のためだけに JVM 扱いになっている**ことです。

```kotlin
// core/features/GeoPoint.kt（1.3.1）
data class GeoPoint(
    override val latitude: Double,
    override val longitude: Double,
    override val altitude: Double = 0.0,
) : GeoPointInterface,
    Serializable {
    // ...
}
```

`GeoPointInterface` 自体は純粋です。

```kotlin
interface GeoPointInterface {
    fun wrap(): GeoPointInterface
    val latitude: Double
    val longitude: Double
    val altitude: Double?
}
```

`GeoPoint` から `Serializable` を外し、`altitude` の null 許容を揃えるだけで、この型はかなり commonMain に近づきます。

## `MapCameraPosition` はほぼ純粋

```kotlin
class MapCameraPosition(
    position: GeoPointInterface,
    override val zoom: Double = 0.0,
    override val bearing: Double = 0.0,
    override val tilt: Double = 0.0,
    override val paddings: MapPaddingsInterface? = MapPaddings.Zeros,
    override val visibleRegion: VisibleRegion? = null,
) : MapCameraPositionInterface {
    override val position: GeoPoint = GeoPoint.from(position)
    // ...
}
```

`MapCameraPosition` 自身は Android 型を使いません。`GeoPoint` の `Serializable` と、Compose コンパイラが付ける `$stable` 注釈だけが JVM / Compose 側の痕跡です。カメラは KMP 共有モデルの中心に置きやすい型です。

## `MarkerState` は「状態」と「描画」が同じファイルにある

```kotlin
class MarkerState(
    position: GeoPointInterface,
    id: String? = null,
    var extra: Serializable? = null,
    icon: MarkerIconInterface? = null,
    animation: MarkerAnimation? = null,
    zIndex: Int? = null,
    clickable: Boolean = true,
    draggable: Boolean = false,
    // onClick / onDrag / onAnimate ...
) : ComponentState {
    var icon by mutableStateOf<MarkerIconInterface?>(icon)
    var position: GeoPointInterface
        get() = currentPosition.value
        set(value) { currentPosition.value = value }
    // ...
}
```

`MarkerState` 本体は `android.graphics.Bitmap` を使っていません。依存は Compose Runtime の `mutableStateOf` と、`extra: java.io.Serializable?` です。ところが同じ `Marker.kt` には `BitmapIcon` が定義されています。

```kotlin
data class BitmapIcon(
    val bitmap: Bitmap,
    val anchor: Offset,
    val size: Size,
) {
    fun toByteArray(): ByteArray { /* Bitmap.compress */ }
}
```

そのため「マーカーの状態だけ commonMain に置く」ことは可能でも、「マーカーアイコンも commonMain に置く」ことはできません。`MapDriverConformance` のコメントも、この境界をはっきり認めています。

> マーカーの描画は `BitmapIcon`（`android.graphics.Bitmap`）を通るため、素の JVM では動かない。

これは KMP 化の優先順位を決めるうえで非常に重要な情報です。**状態とアイコンを分離できるか**が最初の設計判断になります。

## `MapViewState` は Compose Runtime 依存だが Android ではない

```kotlin
interface MapViewStateInterface<ActualMapDesignType> {
    val id: String
    val cameraPosition: MapCameraPosition
    var mapDesignType: ActualMapDesignType
    val serviceRegistry: MutableMapServiceRegistry
    var uiSettings: MapUISettings

    fun moveCameraTo(cameraPosition: MapCameraPosition, durationMillis: Long? = 0)
    fun moveCameraTo(position: GeoPoint, durationMillis: Long? = 0)
    fun fitBounds(bounds: GeoRectBounds, padding: Int = 0)
    fun getMapViewHolder(): MapViewHolderInterface<*, *>?
}

abstract class MapViewState<ActualMapDesignType>(
    initialCameraPosition: MapCameraPosition = MapCameraPosition.Default,
    private val optimisticCameraUpdate: Boolean = false,
) : MapViewStateInterface<ActualMapDesignType> {
    override var uiSettings: MapUISettings by mutableStateOf(MapUISettings.Default)
    private var _cameraPosition: MapCameraPosition by mutableStateOf(initialCameraPosition)
    override val cameraPosition: MapCameraPosition get() = _cameraPosition
    // ...
}
```

`MapViewState` は `android.*` を import していません。Compose Runtime の `mutableStateOf` に依存しているだけです。Compose Runtime は Compose Multiplatform でも共通化されているため、**状態層は CMP の Runtime を許容するなら共有できる**という読み方ができます。

ただし `MapViewHolderStoreBaseAsync` は `Context` を要求します。

```kotlin
abstract class MapViewHolderStoreBaseAsync<TMapView, TMap, TOptions> :
    StaticHolder<MapViewHolderInterface<TMapView, TMap>>() {
    abstract suspend fun getOrCreate(
        context: Context,
        id: String,
        options: TOptions,
    ): MapViewHolderInterface<TMapView, TMap>
}
```

「状態は共有、View の生成はプラットフォーム」という分離が、すでに部分的にできているとも言えます。

## `compose` は Android Compose のホスト層

`compose` の 23 ファイルはすべて `androidx.compose.*` を import しています。さらに 6 ファイルが `android.*`、6 ファイルが `java.*` を使っています。

| ファイル | Android / JVM 依存 | 役割 |
|---|---|---|
| `map/MapViewBase.kt` | `Log`, `View`, `ViewGroup`, `LocalContext`, `AndroidView` | 地図 View のライフサイクルとレイアウト |
| `map/BaseMapViewSaver.kt` | `Bundle`, `Saver` | カメラ・デザインの保存復元 |
| `map/MapAttributionOverlay.kt` | `Color`, `Html`, `LinkMovementMethod`, `Gravity`, `TextView` | 著作権表示 |
| `marker/MarkerAnimationLayer.kt` | `BounceInterpolator`, `LinearInterpolator` | マーカーアニメーション |
| `marker/MarkerCompose.kt` | `SystemClock`, `Log`, `Serializable` | マーカー合成とイベント |
| `groundimage/GroundImageComponent.kt` | `Drawable`, `Serializable` | GroundImage 合成 |

`MapViewBase` のシグネチャを見ると、Android View が型引数として露出しています。

```kotlin
@Composable
fun <
    SpecificState : MapViewStateInterface<*>,
    SpecificController : BaseMapViewController,
    ActualMapView : View,
    ActualMap : Any,
    SpecificScope : MapViewScope,
    SpecificHolder : MapViewHolderInterface<ActualMapView, ActualMap>,
> MapViewBase(
    state: SpecificState,
    cameraState: MutableState<MapCameraPositionInterface?>,
    modifier: Modifier = Modifier,
    viewProvider: @Composable () -> ActualMapView,
    // ...
)
```

`ActualMapView : View` が Android 固定です。ここを CMP 対応にするには、`AndroidView` / `UIKitView` / Desktop のホストを `expect` / `actual` で分ける必要があります。

## プロバイダ AAR はすべて Android

参考までに、主要プロバイダの AAR も同じ方法で見ました。

| モジュール | class ファイル | 主な Android 依存 |
|---|---:|---|
| `for-maplibre` | 117 | `android.camera.*`, `android.geometry.LatLng`, `Context`, `Activity` |
| `for-googlemaps` | 116 | `com.google.android.gms.maps.*`, `Context`, `Activity` |
| `for-openmobilemaps` | 75 | `Bitmap`, `Canvas`, `Paint`, `Bundle`, `Context` |
| `icons` | 15 | `Bitmap`, `Canvas`, `Path`, `Drawable` |
| `geojson` | 61 | `Bitmap`, `Canvas`, `Paint`, `android.util.JsonReader` |

プロバイダ層は「各地図 SDK の View と Controller を MapConductor のインターフェースに合わせるアダプタ」です。ここを commonMain に移すのではなく、**インターフェースを commonMain、実装を各プラットフォームの source set に置く**のが自然です。

# 共有モデル設計サンプル

ここからは、アプリ側で「KMP に持っていけるモデル」と「MapConductor へのアダプタ」を分けた実装を紹介します。完全なコードは `KmpSharedModelDemo.kt` にあります。

## 設計方針

1. `Kmp*` モデルは Kotlin 標準ライブラリだけに依存させる
2. モデルはイミュータブルにし、更新は純粋関数で表現する
3. MapConductor の型へ変換するアダプタは別関数に切る
4. `Bitmap` / `Context` / `Dp` / `Color` / `Serializable` をモデルに漏らさない

## 値オブジェクトとカメラ

```kotlin
internal data class KmpGeoPoint(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double? = null,
) {
    init {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite())
        require(altitude == null || altitude.isFinite())
    }

    fun normalized(): KmpGeoPoint =
        copy(
            latitude = latitude.coerceIn(-90.0, 90.0),
            longitude = normalizeKmpLongitude(longitude),
        )
}

internal data class KmpCamera(
    val center: KmpGeoPoint,
    val zoom: Double = 0.0,
    val bearing: Double = 0.0,
    val tilt: Double = 0.0,
) {
    fun normalized(): KmpCamera =
        copy(
            center = center.normalized(),
            zoom = zoom.coerceIn(KMP_MIN_ZOOM, KMP_MAX_ZOOM),
            bearing = normalizeKmpBearing(bearing),
            tilt = tilt.coerceIn(0.0, KMP_MAX_TILT),
        )

    fun zoomedBy(delta: Double): KmpCamera = copy(zoom = zoom + delta).normalized()
    fun rotatedBy(delta: Double): KmpCamera = copy(bearing = bearing + delta).normalized()
    fun tiltedBy(delta: Double): KmpCamera = copy(tilt = tilt + delta).normalized()
}
```

`normalizeKmpLongitude` は日付変更線をまたぐ値を `-180..180` に丸めます。MapConductor の `GeoPointInterface.normalize()` と同じ式にしておくと、アダプタ往復で値がずれません。

```kotlin
internal fun normalizeKmpLongitude(degrees: Double): Double {
    if (!degrees.isFinite()) return 0.0
    return (degrees + 180.0).mod(360.0) - 180.0
}
```

## マーカーとマップ状態

```kotlin
internal data class KmpMarker(
    val id: String,
    val position: KmpGeoPoint,
    val title: String? = null,
    val draggable: Boolean = false,
    val zIndex: Int = 0,
) {
    init { require(id.isNotBlank()) }
}

internal data class KmpMapState(
    val camera: KmpCamera = KmpCamera(KmpGeoPoint(0.0, 0.0)),
    val markers: List<KmpMarker> = emptyList(),
    val selectedMarkerId: String? = null,
) {
    val selectedMarker: KmpMarker?
        get() = markers.firstOrNull { it.id == selectedMarkerId }

    fun zoomBy(delta: Double): KmpMapState = copy(camera = camera.zoomedBy(delta))
    fun rotateBy(delta: Double): KmpMapState = copy(camera = camera.rotatedBy(delta))
    fun tiltBy(delta: Double): KmpMapState = copy(camera = camera.tiltedBy(delta))

    fun selectMarker(id: String?): KmpMapState {
        val exists = id == null || markers.any { it.id == id }
        return copy(selectedMarkerId = if (exists) id else null)
    }

    fun moveMarker(id: String, position: KmpGeoPoint): KmpMapState =
        copy(markers = markers.map { if (it.id == id) it.copy(position = position) else it })

    fun removeMarker(id: String): KmpMapState =
        copy(
            markers = markers.filterNot { it.id == id },
            selectedMarkerId = selectedMarkerId.takeUnless { it == id },
        )
}
```

`KmpMapState` は Compose の `State` を持ちません。UI 側で `mutableStateOf<KmpMapState>` に入れれば、Compose と CMP のどちらでも同じモデルを使えます。ViewModel に持たせるなら `StateFlow<KmpMapState>` でも構いません。

## MapConductor へのアダプタ

```kotlin
internal fun KmpGeoPoint.toMapConductorGeoPoint(): GeoPoint =
    GeoPoint(
        latitude = latitude,
        longitude = longitude,
        altitude = altitude ?: 0.0,
    )

internal fun GeoPointInterface.toKmpGeoPoint(): KmpGeoPoint =
    KmpGeoPoint(
        latitude = latitude.coerceIn(-90.0, 90.0),
        longitude = longitude.takeIf { it.isFinite() } ?: 0.0,
        altitude = altitude?.takeIf { it.isFinite() },
    )

internal fun KmpCamera.toMapConductorCamera(): MapCameraPosition =
    MapCameraPosition(
        position = center.toMapConductorGeoPoint(),
        zoom = zoom,
        bearing = bearing,
        tilt = tilt,
    )

internal fun MapCameraPosition.toKmpCamera(): KmpCamera =
    KmpCamera(
        center = position.toKmpGeoPoint(),
        zoom = zoom.coerceIn(KMP_MIN_ZOOM, KMP_MAX_ZOOM),
        bearing = normalizeKmpBearing(bearing),
        tilt = tilt.coerceIn(0.0, KMP_MAX_TILT),
    )

internal fun KmpMarker.toMapConductorMarkerState(): MarkerState =
    MarkerState(
        position = position.toMapConductorGeoPoint(),
        id = id,
        extra = id,
        zIndex = zIndex,
        draggable = draggable,
    )
```

ここで `extra = id` にしているのは、MapConductor の `MarkerState.extra` が `java.io.Serializable?` だからです。共有モデルの `KmpMarker` をそのまま渡すと `commonMain` に `java.io` が漏れるため、JVM 側で解釈できる最小限の値だけを渡します。`title` のように MapConductor 側に対応するフィールドがない情報は、アダプタでは落ちます。共有モデルを正とし、表示に必要な情報は UI 側で `id` から引く設計が安全です。

# テストで固定したこと

`KmpSharedModelDemoTest` では 21 件のテストで次を固定しています。

- 経度のラップ（190° → -170°、-190° → 170°、180° → -180°）
- bearing の 0..360 正規化
- tilt / zoom のクランプ
- イミュータブル更新（元のカメラが変わらない）
- マーカー選択・移動・削除・upsert
- 重複 ID の拒否
- MapConductor とのカメラ・座標・マーカーの往復変換
- プロバイダ由来の範囲外値をアダプタで正規化できること
- `NaN` / 無限大が来たときのフォールバック

```kotlin
@Test
fun cameraAdapterRoundTripsThroughMapConductor() {
    val original = KmpCamera(
        center = KmpGeoPoint(35.6812, 139.7671, altitude = 0.0),
        zoom = 15.5,
        bearing = 30.0,
        tilt = 45.0,
    )

    val converted = original.toMapConductorCamera()

    assertEquals(original.center.latitude, converted.position.latitude, 1e-9)
    assertEquals(original.zoom, converted.zoom, 1e-9)
    assertEquals(original, converted.toKmpCamera())
}
```

テストを書いていて気づいた落とし穴が 2 つあります。

## `MapCameraPosition` の `equals` は `Any.equals` ではない

`MapCameraPosition` は次の `equals` を持ちますが、`Any.equals(other: Any?)` のオーバーライドではありません。

```kotlin
fun equals(other: MapCameraPositionInterface): Boolean = ...
```

そのため、JUnit の `assertEquals(expected, actual)` は参照比較になり得ます。フィールドごとに比較するか、`equals(MapCameraPositionInterface)` を明示的に呼ぶ必要があります。共有モデル側は `data class` の `equals` を持っているので、往復テストは「KmpCamera に戻して比較」が安全です。

## `GeoPoint.altitude` は interface では nullable、実装では非 null

```kotlin
interface GeoPointInterface { val altitude: Double? }
data class GeoPoint(..., override val altitude: Double = 0.0)
```

`GeoPointInterface` を実装する別クラスが `altitude = null` を返すと、`GeoPoint` への変換時に `0.0` になります。共有モデルで `Double?` を維持するなら、この差はアダプタのテストで明示的に固定しておくのがおすすめです。

# KMP 化ロードマップ

ここからは「MapConductor を実際に KMP 化するなら、どの順で切るか」の考察です。1.3.1 の構造から見て、次の 5 段階が現実的だと考えます。

## Phase 0: アプリ側で共有モデルを分離する

まず MapConductor 本体に手を入れず、アプリの `commonMain` 候補を作ります。今回の `KmpSharedModelDemo.kt` がその例です。

- `KmpGeoPoint` / `KmpCamera` / `KmpMarker` / `KmpMapState`
- MapConductor へのアダプタは `androidMain` に置く
- 変換テストは `commonTest` に置く

この段階のメリットは、**MapConductor のバージョンを上げても共有モデルが壊れにくい**ことです。地図 SDK の都合（カメライベントの順序、`altitude` の有無、 tilt の上限）はアダプタに閉じ込められます。

## Phase 1: `core` を `core-model` と `core-android` に割る

最初に移すべきは、依存の少ない数理・値オブジェクトです。

```text
core-model (KMP commonMain)
  ├─ features      GeoPoint / GeoRectBounds
  ├─ geometry      OverlayGeometry / PolygonRings
  ├─ spherical     Spherical / WGS84Geodesic
  ├─ zoom          ZoomAltitudeConverter
  ├─ projection    WebMercator / WGS84（Offset を自前型へ）
  └─ map           MapCameraPosition / MapPaddings / VisibleRegion

core-android (Android)
  ├─ marker icons  BitmapIcon / ColorDefaultIcon / DrawableDefaultIcon
  ├─ diagnostics   android.util.Log
  ├─ tileserver    ServerSocket / Context
  └─ map holder    MapViewHolderStore（Context）
```

このときの具体的な作業は次のとおりです。

| ブロッカー | 対応 |
|---|---|
| `java.io.Serializable` | `@Serializable` へ置換、または永続化要件から外す |
| `android.graphics.Bitmap` / `Canvas` | アイコン生成を `IconRenderer` として `expect` / `actual` に分離 |
| `androidx.compose.ui.geometry.Offset` | CMP の `ui-geometry` を使う、または `KmpOffset` を定義 |
| `androidx.compose.ui.unit.Dp` | `Dp` を CMP で使う、または数値 + 単位型に置換 |
| `android.util.Log` | `expect` の logger、または `MapDiagnostics.Sink` に注入 |
| `java.util.concurrent.*` | `kotlinx.coroutines` / `atomicfu` / `Mutex` へ |
| `java.net.Socket` / `URL` | `LocalTileServer` を JVM / Android 専用に残す、または Ktor へ |

`spherical` は 14 ファイル中 13 ファイルが依存なしです。`geometry` と `zoom` は 4 + 2 ファイルすべてが依存なしです。ここから切るのが最短です。

## Phase 2: 状態層を CMP に寄せる

`MarkerState` と `MapViewState` は Compose Runtime の `MutableState` を使っています。Compose Multiplatform を採用するなら、このまま commonMain へ移せる可能性があります。ただし次の選択が必要です。

### 選択肢 A: 状態も Compose Runtime に依存させる

- 長所: 既存コードをほぼそのまま移せる。Compose の再コンポーズと相性がよい
- 短所: ドメイン層が Compose に依存する。サーバーサイドや CLI から使えない

### 選択肢 B: 状態は `StateFlow`、Compose との橋渡しを `core-compose` に置く

- 長所: ドメインが UI フレームワークから独立する。KMP 以外の UI にも使える
- 短所: 既存の `MarkerState` 利用箇所を書き換える必要がある

1.3.1 の `MarkerState` は `position` / `icon` / `zIndex` などを個別の `MutableState` で持っているため、そのまま `StateFlow` にすると細かい更新の粒度が変わります。まずは A で移し、後から B へリファクタリングするのが現実的でしょう。

## Phase 3: `MapViewBase` を `expect` / `actual` に分ける

`compose` の最大のブロッカーは `MapViewBase` です。

- `AndroidView`
- `LocalContext`
- `ActualMapView : View`
- `Saver<T, Bundle>`
- `MapViewHolderStore` の `Context`

KMP 化するなら、たとえば次のような形になります（疑似コード）。

```kotlin
// commonMain
@Composable
expect fun PlatformMapHost(
    state: MapViewStateInterface<*>,
    modifier: Modifier,
    content: @Composable () -> Unit,
)

// androidMain
@Composable
actual fun PlatformMapHost(...) {
    AndroidView(factory = { context -> createMapView(context, state) })
}

// iosMain
@Composable
actual fun PlatformMapHost(...) {
    UIKitView(factory = { createMapView(state) })
}
```

`Saver` の `Bundle` もプラットフォーム固有です。カメラとデザインをプリミティブな `Map<String, Any>` に落とし、保存先だけ `expect` / `actual` にする方法があります。

`MapAttributionOverlay` の `TextView` / `Html` は CMP の `BasicText` と `AnnotatedString` に置き換えられます。`MarkerAnimationLayer` の `BounceInterpolator` は Compose の `Easing` / `Animatable` に置き換えられます。このあたりは「Android API を Compose API に寄せる」だけで済む部分です。

## Phase 4: プロバイダをプラットフォーム別に実装する

`for-maplibre` / `for-googlemaps` / `for-openmobilemaps` は Android SDK の View をラップしています。KMP 化しても、この層は共通化できません。

```text
commonMain
  └─ 各 CapableInterface / MapCapability / MapDriverConformance

androidMain
  ├─ MapLibreAndroidProvider
  ├─ GoogleMapsAndroidProvider
  └─ OpenMobileMapsProvider

iosMain
  ├─ MapLibreIosProvider
  └─ GoogleMapsIosProvider

desktopMain
  └─ （MapLibre Native / 代替実装。1.3.1 には存在しない）
```

プロバイダごとの機能差は `MapCapability` で表現する設計がすでにあります。`Supported` / `Approximated` / `Degraded` / `Unsupported` / `Unknown` を分けているので、KMP 化しても「このプラットフォームでは tilt が近似」「この SDK では click passthrough ができない」を同じ語彙で扱えます。これは KMP と相性のよい設計です。

## Phase 5: テスト戦略

KMP 化すると、テストは次の 3 層に分かれます。

| 層 | 場所 | 内容 |
|---|---|---|
| 共有ロジック | `commonTest` | 座標変換、ズーム換算、ヒットテスト、状態遷移 |
| アダプタ | `androidUnitTest` / `iosTest` | MapConductor 型との往復、SDK 型との変換 |
| 実機 | 各プラットフォーム | View のライフサイクル、ジェスチャ、描画 |

`MapDriverConformance` は JUnit に依存しない設計なので、KMP の `commonTest` からも呼べます。ズーム換算の単調性や往復誤差を共通テストで固定できるのは大きな利点です。一方、マーカーの描画は `BitmapIcon` に依存するため、共有テストではカバーできません。この線引きは KMP 化後も変わりません。

# つまずきやすいポイント

## 1. `compose` を「CMP 対応済み」と誤解する

`compose` は `androidx.compose.*` を使っていますが、実際には `AndroidView` と `Context` に依存しています。Compose Multiplatform の UI コードに似ているだけで、そのまま iOS で動くわけではありません。

## 2. `GeoPoint` の `Serializable` を軽視する

`Serializable` は一見小さな依存ですが、commonMain では `java.io` が使えません。`GeoPoint` は至る所で使われる型なので、ここが詰まると全体が止まります。最初に `@Serializable` か独自のシリアライズ契約へ置き換えるべきです。

## 3. アイコンと状態を一緒に移そうとする

`MarkerState` は共有できても、`ColorDefaultIcon` は `Canvas` / `Paint` / `Typeface` を使います。状態と描画を分離しないと、`core` 全体が Android に引き戻されます。

## 4. カメラの「要求値」と「確定値」を混同する

`MapViewState` には `optimisticCameraUpdate` があります。WebView ブリッジ系のプロバイダでは、要求直後にカメラを読むと古い値が返るため、あえて要求値を先に反映します。共有モデルでカメラを持つ場合も、**要求値と SDK からの確定値を別フィールドにする**か、更新の出所を明示しないと、プロバイダごとの挙動差がモデルに漏れます。

## 5. `Dp` を共有モデルに入れる

`Settings` や `MarkerIconSize` は `Dp` を公開しています。`Dp` は CMP でも使えますが、ドメインモデルに UI 単位を持ち込むと、Desktop / iOS で同じ値を使う前提が崩れます。共有モデルでは「密度非依存の数値」と「プラットフォーム側の単位変換」を分けるのが安全です。

# まとめ

MapConductor 1.3.1 を KMP 視点で見ると、次のように整理できます。

- **すでに共通化に近い**: `GeoPoint` / `GeoRectBounds` / `MapCameraPosition` / `spherical` / `geometry` / `zoom` / `MapCapability`
- **小さな改造で共通化できる**: `MarkerState` / `MapViewState` / 各 `*State`（Compose Runtime と `Serializable` の扱いが鍵）
- **プラットフォーム固有として残す**: アイコン描画、`MapViewBase`、`Saver`、各プロバイダの View 実装

今回のサンプルのように、**共有モデルをイミュータブルにし、MapConductor への変換をアダプタに閉じ込める**だけでも、アプリ側は KMP へ移行しやすくなります。MapConductor 本体を KMP 化する場合も、`core` の数理・状態と `compose` のホスト層を分けて考えるのが第一歩です。

「全部を commonMain に置く」のではなく、**どこまでが地図 SDK の都合で、どこからがアプリのドメインか**を線引きする。それが KMP 化でいちばん効く設計判断だと感じました。

# 参考

- MapConductor Core 1.3.1 sources: `com.mapconductor:core:1.3.1`（Maven Central）
- MapConductor Compose 1.3.1 sources: `com.mapconductor:compose:1.3.1`（Maven Central）
- サンプル実装: `app/src/main/java/com/example/mapconductorprc/demos/KmpSharedModelDemo.kt`
- テスト: `app/src/test/java/com/example/mapconductorprc/demos/KmpSharedModelDemoTest.kt`
- 関連記事: `article/issue-37-bom-upgrade-guide.md`（MapConductor BOM のアップグレード検証）
- 関連記事: `article/issue-25-provider-comparison.md`（プロバイダ比較）

```bash
# この記事の検証に使ったコマンド例
curl -sSLO https://repo1.maven.org/maven2/com/mapconductor/core/1.3.1/core-1.3.1-sources.jar
unzip -q core-1.3.1-sources.jar -d core-src

grep -rl '^import android\.' core-src | wc -l
grep -rl '^import java\.' core-src | wc -l
grep -rl '^import androidx\.compose' core-src | wc -l
find core-src -name '*.kt' -exec grep -L '^import android\.\|^import java\.\|^import androidx\.compose' {} + | wc -l
```
