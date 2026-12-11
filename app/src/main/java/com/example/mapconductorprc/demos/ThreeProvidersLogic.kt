package com.example.mapconductorprc.demos

// Issue #31 の 3 プロバイダ切替ロジック。MapConductor 1.3.1 の for-googlemaps を
// 同じ MapViewState 群に同居させる前提で、API キー判定とカメラ引き継ぎだけを
// Compose / Android API 非依存の純 Kotlin として持つ。

internal const val GOOGLE_MAPS_API_KEY_META_DATA = "com.google.android.geo.API_KEY"

internal enum class ThreeProvider(
    val label: String,
    val shortLabel: String,
    val adapterArtifact: String,
    val sdkArtifact: String,
    val requiresApiKey: Boolean,
    val license: String,
) {
    MAPLIBRE(
        label = "MapLibre",
        shortLabel = "MapLibre",
        adapterArtifact = "com.mapconductor:for-maplibre:1.3.1",
        sdkArtifact = "org.maplibre.gl:android-sdk:13.4.1",
        requiresApiKey = false,
        license = "BSD-2-Clause",
    ),
    OPEN_MOBILE_MAPS(
        label = "Open Mobile Maps",
        shortLabel = "OMM",
        adapterArtifact = "com.mapconductor:for-openmobilemaps:1.3.1",
        sdkArtifact = "io.openmobilemaps:mapscore:4.0.0",
        requiresApiKey = false,
        license = "MPL-2.0",
    ),
    GOOGLE_MAPS(
        label = "Google Maps",
        shortLabel = "Google",
        adapterArtifact = "com.mapconductor:for-googlemaps:1.3.1",
        sdkArtifact = "com.google.android.gms:play-services-maps:20.0.0",
        requiresApiKey = true,
        license = "Google Maps Platform 利用規約",
    ),
    ;

    val mockSource: String
        get() = when (this) {
            MAPLIBRE -> "OpenStreetMap / MapLibre Style JSON"
            OPEN_MOBILE_MAPS -> "OpenStreetMap ラスタータイル（tileUrlTemplate）"
            GOOGLE_MAPS -> "Google Maps Platform（課金対象）"
        }
}

internal enum class ApiKeyState(
    val label: String,
    val isUsable: Boolean,
    val hint: String,
) {
    PRESENT(
        label = "設定済み",
        isUsable = true,
        hint = "Manifest の meta-data から読み込めています。",
    ),
    MISSING(
        label = "未設定",
        isUsable = false,
        hint = "local.properties か環境変数 GOOGLE_MAPS_API_KEY を設定して再ビルドしてください。",
    ),
    UNRESOLVED_PLACEHOLDER(
        label = "プレースホルダ未解決",
        isUsable = false,
        hint = "Manifest の \${googleMapsApiKey} が解決されていません。Gradle の設定を確認してください。",
    ),
    PLACEHOLDER_VALUE(
        label = "ダミー値",
        isUsable = false,
        hint = "サンプル用のダミー値が入っています。実際の API キーに差し替えてください。",
    ),
    TOO_SHORT(
        label = "形式が不正",
        isUsable = false,
        hint = "API キーが短すぎます。Google Cloud Console で発行したキーを設定してください。",
    ),
}

private val PLACEHOLDER_VALUES = setOf(
    "your_api_key",
    "your-api-key",
    "replace_me",
    "replace-me",
    "dummy",
    "dummy_key",
    "test",
    "todo",
)

private const val MIN_API_KEY_LENGTH = 20

internal fun apiKeyState(rawValue: String?): ApiKeyState {
    val trimmed = rawValue?.trim().orEmpty()
    if (trimmed.isEmpty()) return ApiKeyState.MISSING
    if (trimmed.contains("\${")) return ApiKeyState.UNRESOLVED_PLACEHOLDER
    if (trimmed.lowercase() in PLACEHOLDER_VALUES) return ApiKeyState.PLACEHOLDER_VALUE
    if (trimmed.length < MIN_API_KEY_LENGTH) return ApiKeyState.TOO_SHORT
    return ApiKeyState.PRESENT
}

internal data class ProviderSelection(
    val requested: ThreeProvider,
    val active: ThreeProvider,
    val requiresSetup: Boolean,
    val reason: String,
) {
    val isFallback: Boolean
        get() = requested != active
}

internal fun resolveProviderSelection(
    requested: ThreeProvider,
    googleMapsKey: ApiKeyState,
): ProviderSelection {
    if (requested == ThreeProvider.GOOGLE_MAPS && !googleMapsKey.isUsable) {
        return ProviderSelection(
            requested = requested,
            active = ThreeProvider.MAPLIBRE,
            requiresSetup = true,
            reason = "Google Maps の API キーが${googleMapsKey.label}のため、" +
                "クラッシュを避けて MapLibre で表示しています。",
        )
    }
    return ProviderSelection(
        requested = requested,
        active = requested,
        requiresSetup = requested.requiresApiKey && !googleMapsKey.isUsable,
        reason = "",
    )
}

internal data class CameraPolicy(
    val minZoom: Double,
    val maxZoom: Double,
    val maxTilt: Double,
    val preservesBearing: Boolean,
    val note: String,
)

internal val MAPLIBRE_CAMERA_POLICY = CameraPolicy(
    minZoom = 0.0,
    maxZoom = 22.0,
    maxTilt = 60.0,
    preservesBearing = true,
    note = "ネイティブ pitch。チルト・方位とも保持。",
)

internal val OPEN_MOBILE_MAPS_CAMERA_POLICY = CameraPolicy(
    minZoom = 0.0,
    maxZoom = 21.0,
    maxTilt = 0.0,
    preservesBearing = true,
    note = "2D カメラのためチルトは 0 に落とし、方位だけ引き継ぐ。",
)

internal val GOOGLE_MAPS_CAMERA_POLICY = CameraPolicy(
    minZoom = 0.0,
    maxZoom = 21.0,
    maxTilt = 67.5,
    preservesBearing = true,
    note = "チルト上限は Google Maps SDK の 67.5 度。",
)

internal fun cameraPolicyFor(provider: ThreeProvider): CameraPolicy = when (provider) {
    ThreeProvider.MAPLIBRE -> MAPLIBRE_CAMERA_POLICY
    ThreeProvider.OPEN_MOBILE_MAPS -> OPEN_MOBILE_MAPS_CAMERA_POLICY
    ThreeProvider.GOOGLE_MAPS -> GOOGLE_MAPS_CAMERA_POLICY
}

internal data class CameraSnapshot(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val tilt: Double,
    val bearing: Double,
) {
    fun sameViewportAs(other: CameraSnapshot): Boolean =
        latitude == other.latitude &&
            longitude == other.longitude &&
            zoom == other.zoom &&
            tilt == other.tilt &&
            bearing == other.bearing
}

internal data class CameraHandoff(
    val from: ThreeProvider,
    val to: ThreeProvider,
    val before: CameraSnapshot,
    val after: CameraSnapshot,
    val adjustments: List<String>,
) {
    val isLossless: Boolean
        get() = adjustments.isEmpty()

    val summary: String
        get() = if (isLossless) {
            "カメラをそのまま引き継ぎました。"
        } else {
            adjustments.joinToString(separator = " / ")
        }
}

private const val MAX_LATITUDE = 85.0
private const val MIN_LATITUDE = -85.0

internal fun cameraHandoff(
    from: ThreeProvider,
    to: ThreeProvider,
    camera: CameraSnapshot,
): CameraHandoff {
    val policy = cameraPolicyFor(to)
    val latitude = camera.latitude.takeIf { it.isFinite() }
        ?.coerceIn(MIN_LATITUDE, MAX_LATITUDE)
        ?: 0.0
    val longitude = normalizeCameraLongitude(camera.longitude)
    val zoom = camera.zoom.takeIf { it.isFinite() }
        ?.coerceIn(policy.minZoom, policy.maxZoom)
        ?: policy.minZoom
    val tilt = camera.tilt.takeIf { it.isFinite() }
        ?.coerceIn(0.0, policy.maxTilt)
        ?: 0.0
    val bearing = if (policy.preservesBearing) normalizeBearingTo360(camera.bearing) else 0.0

    val after = CameraSnapshot(
        latitude = latitude,
        longitude = longitude,
        zoom = zoom,
        tilt = tilt,
        bearing = bearing,
    )

    val adjustments = buildList {
        if (latitude != camera.latitude) {
            add("緯度を ${formatLatLng(camera.latitude)} → ${formatLatLng(latitude)} に補正")
        }
        if (longitude != camera.longitude) {
            add("経度を ${formatLatLng(camera.longitude)} → ${formatLatLng(longitude)} に補正")
        }
        if (zoom != camera.zoom) {
            add("ズームを ${formatZoom(camera.zoom)} → ${formatZoom(zoom)} に補正")
        }
        if (tilt != camera.tilt) {
            add("チルトを ${formatTilt(camera.tilt)} → ${formatTilt(tilt)} に補正")
        }
        if (bearing != normalizeBearingTo360(camera.bearing)) {
            add("方位を ${formatTilt(normalizeBearingTo360(camera.bearing))} → ${formatTilt(bearing)} に補正")
        }
    }

    return CameraHandoff(
        from = from,
        to = to,
        before = camera,
        after = after,
        adjustments = adjustments,
    )
}

internal fun normalizeBearingTo360(bearing: Double): Double {
    if (!bearing.isFinite()) return 0.0
    val modulo = bearing % 360.0
    return if (modulo < 0.0) modulo + 360.0 else modulo
}

internal fun normalizeCameraLongitude(longitude: Double): Double {
    if (!longitude.isFinite()) return 0.0
    val modulo = longitude % 360.0
    return when {
        modulo > 180.0 -> modulo - 360.0
        modulo < -180.0 -> modulo + 360.0
        else -> modulo
    }
}

internal fun formatLatLng(value: Double): String = String.format(java.util.Locale.US, "%.5f", value)

internal fun formatZoom(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)

internal fun formatTilt(value: Double): String = String.format(java.util.Locale.US, "%.1f°", value)

internal data class ProviderFactRow(
    val aspect: String,
    val maplibre: String,
    val openMobileMaps: String,
    val googleMaps: String,
)

internal val providerFactRows = listOf(
    ProviderFactRow(
        aspect = "スタイル入力",
        maplibre = "Style JSON URL",
        openMobileMaps = "ラスタータイル URL",
        googleMaps = "GoogleMapDesign（Normal / Satellite など）",
    ),
    ProviderFactRow(
        aspect = "API キー",
        maplibre = "不要",
        openMobileMaps = "不要",
        googleMaps = "必須（Manifest meta-data）",
    ),
    ProviderFactRow(
        aspect = "ネイティブチルト",
        maplibre = "○ 60°",
        openMobileMaps = "△ 疑似（2D）",
        googleMaps = "○ 67.5°",
    ),
    ProviderFactRow(
        aspect = "地図データの課金",
        maplibre = "タイル提供元の規約次第",
        openMobileMaps = "タイル提供元の規約次第",
        googleMaps = "Google Maps Platform の SKU 課金",
    ),
    ProviderFactRow(
        aspect = "ライセンス",
        maplibre = "BSD-2-Clause",
        openMobileMaps = "MPL-2.0",
        googleMaps = "Google Maps Platform 利用規約",
    ),
)

internal data class ProviderCostNote(
    val provider: ThreeProvider,
    val headline: String,
    val detail: String,
)

internal val providerCostNotes = listOf(
    ProviderCostNote(
        provider = ThreeProvider.MAPLIBRE,
        headline = "OSS ライセンス + タイル費用",
        detail = "SDK は BSD-2-Clause。OpenStreetMap の公式タイルは商用利用に制約があるため、" +
            "本番は自前タイルか MapTiler / Stadia などの商用タイルを契約する。",
    ),
    ProviderCostNote(
        provider = ThreeProvider.OPEN_MOBILE_MAPS,
        headline = "OSS ライセンス + タイル費用",
        detail = "SDK は MPL-2.0。ラスタータイルの取得先と利用規約はアプリ側の責任で、MapLibre と同じくタイル費用が発生する。",
    ),
    ProviderCostNote(
        provider = ThreeProvider.GOOGLE_MAPS,
        headline = "月間リクエスト課金",
        detail = "Maps SDK for Android は Dynamic Maps の SKU で課金され、無料枠を超えると従量課金。" +
            "API キーはパッケージ名と SHA-1 で制限し、課金アラートを設定する。",
    ),
)

internal data class SetupStep(
    val title: String,
    val detail: String,
    val code: String? = null,
)

internal val googleMapsSetupSteps = listOf(
    SetupStep(
        title = "1. Google Cloud Console で Maps SDK for Android を有効化",
        detail = "プロジェクトを作成し、Maps SDK for Android を有効にして API キーを発行する。",
    ),
    SetupStep(
        title = "2. キーを local.properties に置く（コミットしない）",
        detail = "app/build.gradle.kts は Gradle プロパティ・環境変数・local.properties の順で読み取り、" +
            "未設定なら空文字として Manifest に渡す。",
        code = "GOOGLE_MAPS_API_KEY=AIza...",
    ),
    SetupStep(
        title = "3. Manifest の meta-data に注入する",
        detail = "プレースホルダは build.gradle.kts の manifestPlaceholders で設定済み。" +
            "未設定のビルドでも空文字になるだけでビルドは通る。",
        code = "<meta-data\n" +
            "    android:name=\"com.google.android.geo.API_KEY\"\n" +
            "    android:value=\"\${googleMapsApiKey}\" />",
    ),
    SetupStep(
        title = "4. 依存を追加する",
        detail = "BOM 1.3.1 に for-googlemaps が含まれる。play-services-maps は推移依存だが、明示すると版が読みやすい。",
        code = "implementation(platform(\"com.mapconductor:mapconductor-bom:1.3.1\"))\n" +
            "implementation(\"com.mapconductor:for-googlemaps\")\n" +
            "implementation(\"com.google.android.gms:play-services-maps:20.0.0\")",
    ),
    SetupStep(
        title = "5. キー制限と課金アラート",
        detail = "本番キーは applicationId と署名 SHA-1 で制限し、Google Cloud の予算アラートを必ず設定する。",
    ),
)

internal fun setupStepCount(): Int = googleMapsSetupSteps.size

internal fun costNoteFor(provider: ThreeProvider): ProviderCostNote =
    providerCostNotes.first { it.provider == provider }
