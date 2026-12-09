package com.example.mapconductorprc.demos

import java.util.Locale

// Issue #25 の比較ロジック。AAR / .so の実測値と MapConductor 1.3.1 の
// Capability 宣言だけを持ち、Compose / Android API には依存させない。

internal enum class MapProvider(
    val label: String,
    val shortLabel: String,
    val adapterArtifact: String,
    val sdkArtifact: String,
) {
    MAPLIBRE(
        label = "MapLibre",
        shortLabel = "MapLibre",
        adapterArtifact = "com.mapconductor:for-maplibre:1.3.1",
        sdkArtifact = "org.maplibre.gl:android-sdk:13.4.1",
    ),
    OPEN_MOBILE_MAPS(
        label = "Open Mobile Maps",
        shortLabel = "OMM",
        adapterArtifact = "com.mapconductor:for-openmobilemaps:1.3.1",
        sdkArtifact = "io.openmobilemaps:mapscore:4.0.0",
    ),
    ;

    val other: MapProvider
        get() = if (this == MAPLIBRE) OPEN_MOBILE_MAPS else MAPLIBRE
}

internal data class ProviderFootprint(
    val provider: MapProvider,
    val adapterAarBytes: Long,
    val sdkAarBytes: Long,
    val transitiveArtifactBytes: Long,
    val sdkClassesJarBytes: Long,
) {
    val artifactBytes: Long
        get() = adapterAarBytes + sdkAarBytes + transitiveArtifactBytes
}

internal val MAPLIBRE_FOOTPRINT = ProviderFootprint(
    provider = MapProvider.MAPLIBRE,
    adapterAarBytes = 250_360L,
    sdkAarBytes = 196_007_799L,
    transitiveArtifactBytes = 225_136L,
    sdkClassesJarBytes = 765_031L,
)

internal val OPEN_MOBILE_MAPS_FOOTPRINT = ProviderFootprint(
    provider = MapProvider.OPEN_MOBILE_MAPS,
    adapterAarBytes = 168_518L,
    sdkAarBytes = 126_759_436L,
    transitiveArtifactBytes = 18_262L,
    sdkClassesJarBytes = 929_268L,
)

internal fun footprintFor(provider: MapProvider): ProviderFootprint = when (provider) {
    MapProvider.MAPLIBRE -> MAPLIBRE_FOOTPRINT
    MapProvider.OPEN_MOBILE_MAPS -> OPEN_MOBILE_MAPS_FOOTPRINT
}

internal data class ArtifactLine(
    val label: String,
    val bytes: Long,
)

internal fun artifactLines(provider: MapProvider): List<ArtifactLine> = when (provider) {
    MapProvider.MAPLIBRE -> listOf(
        ArtifactLine("for-maplibre 1.3.1 (AAR)", 250_360L),
        ArtifactLine("android-sdk 13.4.1 (AAR)", 196_007_799L),
        ArtifactLine("annotation-v9 3.0.2 (AAR)", 84_117L),
        ArtifactLine("maplibre-android-gestures 0.0.4 (AAR)", 42_725L),
        ArtifactLine("android-sdk-geojson 6.0.1 (JAR)", 70_349L),
        ArtifactLine("android-sdk-turf 6.0.1 (JAR)", 27_945L),
    )

    MapProvider.OPEN_MOBILE_MAPS -> listOf(
        ArtifactLine("for-openmobilemaps 1.3.1 (AAR)", 168_518L),
        ArtifactLine("mapscore 4.0.0 (AAR)", 126_759_436L),
        ArtifactLine("djinni-support-lib 1.4.0 (AAR)", 18_262L),
    )
}

internal data class AbiFootprint(
    val abi: String,
    val maplibreBytes: Long,
    val openMobileMapsBytes: Long,
) {
    fun bytesFor(provider: MapProvider): Long = when (provider) {
        MapProvider.MAPLIBRE -> maplibreBytes
        MapProvider.OPEN_MOBILE_MAPS -> openMobileMapsBytes
    }

    fun savingsPercent(): Double {
        if (maplibreBytes == 0L) return 0.0
        return (maplibreBytes - openMobileMapsBytes).toDouble() / maplibreBytes * 100.0
    }
}

internal val abiFootprints = listOf(
    AbiFootprint("arm64-v8a", 12_742_752L, 8_493_224L),
    AbiFootprint("armeabi-v7a", 9_406_240L, 6_253_380L),
    AbiFootprint("x86", 13_110_180L, 8_824_584L),
    AbiFootprint("x86_64", 13_303_672L, 8_766_624L),
)

internal fun abiFootprintFor(abi: String): AbiFootprint =
    abiFootprints.first { it.abi == abi }

internal val ProviderFootprint.nativeBytes: Long
    get() = abiFootprints.sumOf { it.bytesFor(provider) }

internal fun nativeSizeDeltaBytes(): Long =
    footprintFor(MapProvider.MAPLIBRE).nativeBytes - footprintFor(MapProvider.OPEN_MOBILE_MAPS).nativeBytes

internal fun nativeSavingsPercent(): Double =
    nativeSizeDeltaBytes().toDouble() / footprintFor(MapProvider.MAPLIBRE).nativeBytes * 100.0

internal fun smallerFootprintProvider(): MapProvider =
    if (footprintFor(MapProvider.MAPLIBRE).artifactBytes <=
        footprintFor(MapProvider.OPEN_MOBILE_MAPS).artifactBytes
    ) {
        MapProvider.MAPLIBRE
    } else {
        MapProvider.OPEN_MOBILE_MAPS
    }

internal fun artifactSizeRatio(): Double =
    footprintFor(MapProvider.MAPLIBRE).artifactBytes.toDouble() /
        footprintFor(MapProvider.OPEN_MOBILE_MAPS).artifactBytes

internal fun artifactSizeDifferencePercent(): Double {
    val maplibre = footprintFor(MapProvider.MAPLIBRE).artifactBytes
    val openMobileMaps = footprintFor(MapProvider.OPEN_MOBILE_MAPS).artifactBytes
    if (maplibre == 0L) return 0.0
    return (maplibre - openMobileMaps).toDouble() / maplibre * 100.0
}

internal enum class CapabilityStatus(val symbol: String, val label: String) {
    SUPPORTED("○", "対応"),
    APPROXIMATED("△", "近似"),
    UNSUPPORTED("×", "非対応"),
    UNDECLARED("—", "未宣言"),
}

internal data class CapabilityRow(
    val capability: String,
    val maplibre: CapabilityStatus,
    val openMobileMaps: CapabilityStatus,
    val note: String,
)

internal val capabilityMatrix = listOf(
    CapabilityRow(
        capability = "Marker",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "両者とも MarkerController を実装。宣言はなし。",
    ),
    CapabilityRow(
        capability = "Polyline",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "両者とも PolylineController を実装。宣言はなし。",
    ),
    CapabilityRow(
        capability = "Polygon",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "両者とも PolygonController を実装。宣言はなし。",
    ),
    CapabilityRow(
        capability = "Circle",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "両者とも CircleController を実装。宣言はなし。",
    ),
    CapabilityRow(
        capability = "GroundImage",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "両者とも GroundImageController を実装。宣言はなし。",
    ),
    CapabilityRow(
        capability = "RasterLayer",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "両者とも RasterLayerController を実装。宣言はなし。",
    ),
    CapabilityRow(
        capability = "PolygonHoles",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.SUPPORTED,
        note = "OMM は Supported を宣言。MapLibre は core の穴分割を利用するが宣言なし。",
    ),
    CapabilityRow(
        capability = "ClickPassthrough",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.SUPPORTED,
        note = "OMM は Supported。MapLibre は overlay 優先のタップ解決のみで宣言なし。",
    ),
    CapabilityRow(
        capability = "MarkerDrag",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.SUPPORTED,
        note = "OMM は Supported。MapLibre は drag layer 実装ありだが宣言なし。",
    ),
    CapabilityRow(
        capability = "CameraTilt",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.APPROXIMATED,
        note = "OMM は 2D カメラの回転とターゲット移動で疑似再現。MapLibre はネイティブ pitch だが宣言なし。",
    ),
    CapabilityRow(
        capability = "CameraRotate",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "両者とも回転を実装。宣言はなし。",
    ),
    CapabilityRow(
        capability = "CameraRestriction",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "core の BaseMapViewController が制限補正を持つ。宣言はなし。",
    ),
    CapabilityRow(
        capability = "ScreenProjectionSync",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.SUPPORTED,
        note = "OMM は Supported。MapLibre は宣言なし。",
    ),
    CapabilityRow(
        capability = "GestureScroll",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNSUPPORTED,
        note = "OMM は個別ジェスチャー制御に非対応（タッチハンドラ全体のみ）。MapLibre は UiSettings で個別切替できるが宣言なし。",
    ),
    CapabilityRow(
        capability = "GestureZoom",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNSUPPORTED,
        note = "OMM は個別ジェスチャー制御に非対応。MapLibre は UiSettings で個別切替できるが宣言なし。",
    ),
    CapabilityRow(
        capability = "GestureRotate",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNDECLARED,
        note = "OMM は宣言なし。MapLibre は UiSettings で個別切替できるが宣言なし。",
    ),
    CapabilityRow(
        capability = "GestureTilt",
        maplibre = CapabilityStatus.UNDECLARED,
        openMobileMaps = CapabilityStatus.UNSUPPORTED,
        note = "OMM は 2D カメラでチルト操作なし。MapLibre は UiSettings で切替できるが宣言なし。",
    ),
)

internal fun capabilityRows(differencesOnly: Boolean = false): List<CapabilityRow> =
    if (differencesOnly) {
        capabilityMatrix.filter { it.maplibre != it.openMobileMaps }
    } else {
        capabilityMatrix
    }

internal fun capabilityRowFor(capability: String): CapabilityRow =
    capabilityMatrix.first { it.capability == capability }

internal fun declaredCapabilityCount(provider: MapProvider): Int = capabilityMatrix.count { row ->
    val status = when (provider) {
        MapProvider.MAPLIBRE -> row.maplibre
        MapProvider.OPEN_MOBILE_MAPS -> row.openMobileMaps
    }
    status != CapabilityStatus.UNDECLARED
}

internal enum class ComparisonUseCase(
    val label: String,
    val question: String,
) {
    LIGHTWEIGHT_APK(
        label = "APK を軽くしたい",
        question = "依存 AAR とネイティブ .so の実測サイズを優先する",
    ),
    NATIVE_3D_TILT(
        label = "3D・チルトを滑らかに",
        question = "ピッチ操作をネイティブ実装で行いたい",
    ),
    CUSTOM_MAP_STYLE(
        label = "Style JSON を再利用",
        question = "既存の MapLibre Style JSON やベクタータイル資産を使いたい",
    ),
    CAPABILITY_API(
        label = "Capability で分岐",
        question = "プロバイダ差異を Capability API で判定したい",
    ),
    OFFLINE_CACHE(
        label = "オフライン制御",
        question = "キャッシュ容量やオフラインリージョンを制御したい",
    ),
}

internal data class ProviderRecommendation(
    val provider: MapProvider,
    val reason: String,
    val caveat: String,
)

internal fun recommendationFor(useCase: ComparisonUseCase): ProviderRecommendation = when (useCase) {
    ComparisonUseCase.LIGHTWEIGHT_APK -> ProviderRecommendation(
        provider = MapProvider.OPEN_MOBILE_MAPS,
        reason = "AAR は 121.1 MiB、ネイティブ .so は 30.8 MiB。MapLibre より .so で 15.5 MiB（33.4%）小さい。",
        caveat = "MapConductor 1.3.1 の OMM はラスタータイル URL テンプレート中心で、Style JSON の表現力は MapLibre が上。",
    )

    ComparisonUseCase.NATIVE_3D_TILT -> ProviderRecommendation(
        provider = MapProvider.MAPLIBRE,
        reason = "MapLibre は SDK ネイティブのピッチを持つ。OMM の CameraTilt は 2D カメラによる近似（Approximated）。",
        caveat = "ネイティブ .so は 46.3 MiB で、OMM より 15.5 MiB 大きい。",
    )

    ComparisonUseCase.CUSTOM_MAP_STYLE -> ProviderRecommendation(
        provider = MapProvider.MAPLIBRE,
        reason = "MapLibreDesign は styleJsonURL を受け取り、ベクタータイルの Style JSON をそのまま使える。",
        caveat = "OpenMobileMapsDesign は tileUrlTemplate と tileSize のみで、Style JSON は受け取らない。",
    )

    ComparisonUseCase.CAPABILITY_API -> ProviderRecommendation(
        provider = MapProvider.OPEN_MOBILE_MAPS,
        reason = "OMM は 17 件中 8 件の Capability を宣言。MapLibre は 0 件で、全件 Unknown になる。",
        caveat = "未宣言は未対応ではない。MapLibre 側は実装クラスや UiSettings を個別に確認する必要がある。",
    )

    ComparisonUseCase.OFFLINE_CACHE -> ProviderRecommendation(
        provider = MapProvider.MAPLIBRE,
        reason = "MapLibre は OfflineManager、ambient cache、setConnected を持つ。OMM は DataLoader のディスクキャッシュ中心。",
        caveat = "MapConductor 1.3.1 の公開 API から MapLibreMap を取り出せず、SDK 直利用の回避策が必要。",
    )
}

internal data class ProviderProfile(
    val provider: MapProvider,
    val sdkVersion: String,
    val license: String,
    val engine: String,
    val styleInput: String,
    val nativeLibraryNames: List<String>,
    val strength: String,
    val weakness: String,
)

internal fun profileFor(provider: MapProvider): ProviderProfile = when (provider) {
    MapProvider.MAPLIBRE -> ProviderProfile(
        provider = MapProvider.MAPLIBRE,
        sdkVersion = "13.4.1",
        license = "BSD-2-Clause",
        engine = "MapLibre Native（C++ / OpenGL ES）",
        styleInput = "Style JSON URL（ベクター / ラスタ）",
        nativeLibraryNames = listOf("libmaplibre.so"),
        strength = "Style JSON、ベクタータイル、ネイティブ 3D 表現",
        weakness = "ネイティブ .so が大きく、4 ABI で 46.3 MiB",
    )

    MapProvider.OPEN_MOBILE_MAPS -> ProviderProfile(
        provider = MapProvider.OPEN_MOBILE_MAPS,
        sdkVersion = "4.0.0",
        license = "MPL-2.0",
        engine = "MapScore（C++ / OpenGL ES 3.2）",
        styleInput = "ラスタータイル URL テンプレート（tileSize 指定）",
        nativeLibraryNames = listOf("libmapscore.so", "libc++_shared.so"),
        strength = "軽量なネイティブ .so と Capability 宣言",
        weakness = "チルトは疑似再現、個別ジェスチャー制御は非対応",
    )
}

internal fun formatComparisonBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KiB", "MiB", "GiB")
    var value = bytes.toDouble() / 1024.0
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex += 1
    }
    return String.format(Locale.US, "%.1f %s", value, units[unitIndex])
}
