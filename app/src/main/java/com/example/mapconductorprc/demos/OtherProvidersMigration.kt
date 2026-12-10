package com.example.mapconductorprc.demos

import java.util.Locale

// Issue #32 の移行シミュレータ。MapConductor 1.3.1 のアダプタ POM / AAR から
// 読み取った客観値（アーティファクト名・サイズ・Manifest キー）と、
// プロバイダごとの最小コード片の差分だけを持ち、Compose / Android API に依存させない。

internal enum class OtherMapProvider(
    val label: String,
    val adapterArtifact: String,
    val sdkArtifact: String,
    val adapterAarBytes: Long,
    val vendorRepository: String?,
    val sdkNeedsManualSetup: Boolean,
    val manifestKeys: List<String>,
    val styleReworkHours: Double,
) {
    MAPLIBRE(
        label = "MapLibre",
        adapterArtifact = "com.mapconductor:for-maplibre:1.3.1",
        sdkArtifact = "org.maplibre.gl:android-sdk:13.3.1",
        adapterAarBytes = 250_360L,
        vendorRepository = null,
        sdkNeedsManualSetup = false,
        manifestKeys = emptyList(),
        styleReworkHours = 0.0,
    ),
    MAPBOX(
        label = "Mapbox",
        adapterArtifact = "com.mapconductor:for-mapbox:1.3.1",
        sdkArtifact = "com.mapbox.maps:android-ndk27:11.24.3",
        adapterAarBytes = 266_100L,
        vendorRepository = "https://api.mapbox.com/downloads/v2/releases/maven",
        sdkNeedsManualSetup = false,
        manifestKeys = listOf("MAPBOX_ACCESS_TOKEN"),
        styleReworkHours = 2.0,
    ),
    GOOGLE_MAPS(
        label = "Google Maps",
        adapterArtifact = "com.mapconductor:for-googlemaps:1.3.1",
        sdkArtifact = "com.google.android.gms:play-services-maps:20.0.0",
        adapterAarBytes = 212_158L,
        vendorRepository = null,
        sdkNeedsManualSetup = false,
        manifestKeys = listOf("com.google.android.geo.API_KEY"),
        styleReworkHours = 0.5,
    ),
    HERE(
        label = "HERE",
        adapterArtifact = "com.mapconductor:for-here:1.3.1",
        sdkArtifact = "com.here.here-sdk.java.bundles:here-sdk-explore:4.28.2.0",
        adapterAarBytes = 238_916L,
        vendorRepository = "https://repo.platform.here.com/artifactory/here-sdk-android",
        sdkNeedsManualSetup = true,
        manifestKeys = listOf("HERE_ACCESS_KEY_ID", "HERE_ACCESS_KEY_SECRET"),
        styleReworkHours = 1.0,
    ),
    ARCGIS(
        label = "ArcGIS",
        adapterArtifact = "com.mapconductor:for-arcgis:1.3.1",
        sdkArtifact = "com.esri:arcgis-maps-kotlin:300.1.0",
        adapterAarBytes = 362_387L,
        vendorRepository = "https://esri.jfrog.io/artifactory/arcgis",
        sdkNeedsManualSetup = false,
        manifestKeys = listOf("ARCGIS_API_KEY"),
        styleReworkHours = 3.0,
    ),
    LONGDO(
        label = "Longdo",
        adapterArtifact = "com.mapconductor:for-longdo:1.3.1",
        sdkArtifact = "com.longdo.map:sdk3:1.3.0",
        adapterAarBytes = 191_934L,
        vendorRepository = "https://maven.longdo.com/artifactory/libs-release-public",
        sdkNeedsManualSetup = false,
        manifestKeys = listOf("longdo.map.key"),
        styleReworkHours = 6.0,
    ),
    ;

    val requiresCredential: Boolean
        get() = manifestKeys.isNotEmpty()
}

private val MAPLIBRE_SNIPPET = """
val state = rememberMapLibreMapViewState(
    mapDesign = MapLibreDesign.OsmBrightJa,
    cameraPosition = INITIAL_CAMERA,
)
MapLibreMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
""".trimIndent()

internal fun canonicalSnippet(provider: OtherMapProvider): String =
    when (provider) {
        OtherMapProvider.MAPLIBRE -> MAPLIBRE_SNIPPET
        OtherMapProvider.MAPBOX -> """
val state = rememberMapboxMapViewState(
    mapDesign = MapboxMapDesign.Streets,
    cameraPosition = INITIAL_CAMERA,
)
MapboxMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
""".trimIndent()
        OtherMapProvider.GOOGLE_MAPS -> """
val state = rememberGoogleMapViewState(
    mapDesign = GoogleMapDesign.Normal,
    cameraPosition = INITIAL_CAMERA,
)
GoogleMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
""".trimIndent()
        OtherMapProvider.HERE -> """
val state = rememberHereMapViewState(
    mapDesign = HereMapDesign.NormalDay,
    cameraPosition = INITIAL_CAMERA,
)
HereMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
""".trimIndent()
        OtherMapProvider.ARCGIS -> """
val state = rememberArcGISMapViewState(
    mapDesign = ArcGISDesign.Streets,
    cameraPosition = INITIAL_CAMERA,
)
ArcGISMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
""".trimIndent()
        OtherMapProvider.LONGDO -> """
val state = rememberLongdoMapViewState(
    mapDesign = LongdoDesign.Normal,
    cameraPosition = INITIAL_CAMERA,
)
LongdoMapView(
    state = state,
    modifier = Modifier.fillMaxSize(),
    content = mapContent,
)
""".trimIndent()
    }

internal data class LineDiff(
    val added: Int,
    val removed: Int,
) {
    val changed: Int
        get() = added + removed
}

internal fun diffLines(
    from: String,
    to: String,
): LineDiff {
    val a = from.lines().filter { it.isNotBlank() }
    val b = to.lines().filter { it.isNotBlank() }
    val lcs = Array(a.size + 1) { IntArray(b.size + 1) }
    for (i in a.indices.reversed()) {
        for (j in b.indices.reversed()) {
            lcs[i][j] =
                if (a[i] == b[j]) {
                    lcs[i + 1][j + 1] + 1
                } else {
                    maxOf(lcs[i + 1][j], lcs[i][j + 1])
                }
        }
    }
    val common = lcs[0][0]
    return LineDiff(added = b.size - common, removed = a.size - common)
}

internal const val HOURS_PER_CHANGED_LINE = 0.15
internal const val GRADLE_SETUP_HOURS = 1.0
internal const val CREDENTIAL_SETUP_HOURS = 1.0
internal const val MANUAL_SDK_SETUP_HOURS = 4.0

internal data class MigrationReport(
    val from: OtherMapProvider,
    val to: OtherMapProvider,
    val screens: Int,
    val perScreen: LineDiff,
    val addedDependencies: Int,
    val newManifestKeys: List<String>,
    val vendorRepository: String?,
    val sdkNeedsManualSetup: Boolean,
    val styleReworkHours: Double,
    val estimatedHours: Double,
) {
    val estimatedDays: Double
        get() = estimatedHours / 8.0
}

internal fun migrationReport(
    to: OtherMapProvider,
    screens: Int = 1,
): MigrationReport {
    require(screens >= 1) { "screens must be >= 1" }
    val perScreen = diffLines(canonicalSnippet(OtherMapProvider.MAPLIBRE), canonicalSnippet(to))
    val addedDependencies =
        if (to == OtherMapProvider.MAPLIBRE) 0 else if (to.sdkNeedsManualSetup) 1 else 2
    val hours =
        GRADLE_SETUP_HOURS +
            addedDependencies * 0.5 +
            (if (to.requiresCredential) CREDENTIAL_SETUP_HOURS else 0.0) +
            (if (to.sdkNeedsManualSetup) MANUAL_SDK_SETUP_HOURS else 0.0) +
            screens * (perScreen.changed * HOURS_PER_CHANGED_LINE + to.styleReworkHours)
    return MigrationReport(
        from = OtherMapProvider.MAPLIBRE,
        to = to,
        screens = screens,
        perScreen = perScreen,
        addedDependencies = addedDependencies,
        newManifestKeys = to.manifestKeys,
        vendorRepository = to.vendorRepository,
        sdkNeedsManualSetup = to.sdkNeedsManualSetup,
        styleReworkHours = to.styleReworkHours,
        estimatedHours = hours,
    )
}

internal data class MonthlyCost(
    val usd: Double?,
    val note: String,
) {
    val formatted: String
        get() = usd?.let { String.format(Locale.US, "$%.2f", it) } ?: "要見積"
}

private const val MAPBOX_FREE_MAU = 25_000
private const val MAPBOX_USD_PER_1K_MAU = 4.00
private const val ARCGIS_FREE_BASEMAP_TILES = 2_000_000
private const val ARCGIS_USD_PER_1K_TILES = 0.15

internal fun monthlyCost(
    provider: OtherMapProvider,
    units: Long,
): MonthlyCost {
    require(units >= 0) { "units must be >= 0" }
    return when (provider) {
        OtherMapProvider.MAPBOX -> {
            val billed = (units - MAPBOX_FREE_MAU).coerceAtLeast(0)
            MonthlyCost(
                usd = billed / 1_000.0 * MAPBOX_USD_PER_1K_MAU,
                note = "25,000 MAU まで無料、以降 $4.00 / 1,000 MAU",
            )
        }
        OtherMapProvider.ARCGIS -> {
            val billed = (units - ARCGIS_FREE_BASEMAP_TILES).coerceAtLeast(0)
            MonthlyCost(
                usd = billed / 1_000.0 * ARCGIS_USD_PER_1K_TILES,
                note = "ベースマップ 200 万タイルまで無料、以降 $0.15 / 1,000 タイル",
            )
        }
        OtherMapProvider.GOOGLE_MAPS ->
            MonthlyCost(0.0, "Android の Maps SDK は無制限無料（他 API は SKU ごとに無料枠あり）")
        OtherMapProvider.MAPLIBRE ->
            MonthlyCost(null, "SDK は無料。タイルは自前調達（MapTiler / PMTiles / 自ホスト）")
        OtherMapProvider.HERE ->
            MonthlyCost(null, "HERE Base Plan の無料枠内は $0。範囲外は契約形態ごとに要確認")
        OtherMapProvider.LONGDO ->
            MonthlyCost(null, "非商用の無料枠あり。商用は Longdo の料金表・契約に依存")
    }
}
