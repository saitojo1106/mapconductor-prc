package com.example.mapconductorprc.demos

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.circle.Circle
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.circle.CircleState
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.googlemaps.GoogleMapDesign
import com.mapconductor.googlemaps.GoogleMapView
import com.mapconductor.googlemaps.rememberGoogleMapViewState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState

private val THREE_PROVIDERS_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6812, 139.7671),
    zoom = 13.0,
    tilt = 45.0,
    bearing = 20.0,
)

private val THREE_PROVIDER_CIRCLE_COLOR = Color(0xFFFF6F00)
private val THREE_PROVIDER_MARKER_COLOR = Color(0xFF1565C0)
private val THREE_PROVIDER_OK_COLOR = Color(0xFF2E7D32)
private val THREE_PROVIDER_WARN_COLOR = Color(0xFFEF6C00)

private val THREE_PROVIDER_PREVIEW_HEIGHT = 260.dp

private fun readGoogleMapsApiKey(context: Context): String? = runCatching {
    @Suppress("DEPRECATION")
    val info = context.packageManager.getApplicationInfo(
        context.packageName,
        PackageManager.GET_META_DATA,
    )
    info.metaData?.getString(GOOGLE_MAPS_API_KEY_META_DATA)
}.getOrNull()

private fun cameraSnapshotOf(camera: MapCameraPosition): CameraSnapshot = CameraSnapshot(
    latitude = camera.position.latitude,
    longitude = camera.position.longitude,
    zoom = camera.zoom,
    tilt = camera.tilt,
    bearing = camera.bearing,
)

@Composable
private fun ThreeProviderSwitch(
    requested: ThreeProvider,
    active: ThreeProvider,
    keyState: ApiKeyState,
    onSelect: (ThreeProvider) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .statusBarsPadding()
            .padding(8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "3 プロバイダ切替 / MapConductor 1.3.1",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ThreeProvider.entries.forEach { provider ->
                    val selected = provider == requested
                    Button(
                        onClick = { onSelect(provider) },
                        colors = if (selected) {
                            ButtonDefaults.buttonColors()
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    ) {
                        Text(provider.shortLabel, fontSize = 12.sp)
                    }
                }
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "表示中: ${active.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Google キー: ${keyState.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (keyState.isUsable) THREE_PROVIDER_OK_COLOR else THREE_PROVIDER_WARN_COLOR,
                )
            }
        }
    }
}

@Composable
private fun ApiKeyFallbackPanel(
    requested: ThreeProvider,
    keyState: ApiKeyState,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "${requested.label} は API キー未設定のため表示しません",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = keyState.hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = "このまま MapLibre で操作を続けられます。キー設定後に再ビルドすると切替できます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun FallbackNotice(selection: ProviderSelection) {
    if (!selection.isFallback) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "安全フォールバック中",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = selection.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SetupGuideCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "for-googlemaps セットアップ（${setupStepCount()} ステップ）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "API キーが無い状態でもこの画面とビルドは壊れません。キーは Manifest の meta-data 経由で渡します。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            googleMapsSetupSteps.forEach { step ->
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = step.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    step.code?.let { code ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = code,
                                modifier = Modifier.padding(8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraHandoffCard(handoff: CameraHandoff?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "カメラ引き継ぎ",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "切替時に中心座標とズームを引き継ぎ、プロバイダの上限に合わせて補正します。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (handoff == null) {
                Text(
                    text = "まだ切替していません。プロバイダを切り替えると結果を表示します。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            } else {
                Text(
                    text = "${handoff.from.label} → ${handoff.to.label}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = "中心 ${formatLatLng(handoff.after.latitude)}, ${formatLatLng(handoff.after.longitude)}" +
                        " / zoom ${formatZoom(handoff.after.zoom)}" +
                        " / tilt ${formatTilt(handoff.after.tilt)}" +
                        " / bearing ${formatTilt(handoff.after.bearing)}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    text = handoff.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (handoff.isLossless) THREE_PROVIDER_OK_COLOR else THREE_PROVIDER_WARN_COLOR,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            ThreeProvider.entries.forEach { provider ->
                val policy = cameraPolicyFor(provider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                ) {
                    Text(
                        text = provider.shortLabel,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "zoom ${formatZoom(policy.minZoom)}–${formatZoom(policy.maxZoom)}" +
                            " / tilt ${formatTilt(policy.maxTilt)}",
                        modifier = Modifier.weight(2f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = policy.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FactTableCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "3 プロバイダ比較",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "横スクロールで比較してください。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                Text(
                    text = "観点",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "MapLibre / OMM / Google",
                    modifier = Modifier.weight(2.1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            providerFactRows.forEach { row ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    Text(
                        text = row.aspect,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(row.maplibre, row.openMobileMaps, row.googleMaps).forEach { value ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = value,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CostCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "コストとライセンスの注意点",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            providerCostNotes.forEach { note ->
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = note.provider.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Surface(
                            modifier = Modifier.padding(start = 6.dp),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        ) {
                            Text(
                                text = note.headline,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                            )
                        }
                    }
                    Text(
                        text = note.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = "Google Maps の料金・無料枠は変更されることがあります。実装前に必ず公式の料金ページで確認してください。",
                    modifier = Modifier.padding(8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private val GOOGLE_MAP_DESIGNS = listOf(
    "Normal" to GoogleMapDesign.Normal,
    "Satellite" to GoogleMapDesign.Satellite,
    "Hybrid" to GoogleMapDesign.Hybrid,
    "Terrain" to GoogleMapDesign.Terrain,
)

@Composable
private fun GoogleDesignSelector(
    selected: GoogleMapDesign,
    onSelect: (GoogleMapDesign) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .background(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                shape = RoundedCornerShape(10.dp),
            )
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        GOOGLE_MAP_DESIGNS.forEach { (label, design) ->
            FilterChip(
                selected = design === selected,
                onClick = { onSelect(design) },
                label = { Text(label, fontSize = 10.sp) },
            )
        }
    }
}

@Composable
fun ThreeProvidersScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val keyState = remember(context) { apiKeyState(readGoogleMapsApiKey(context)) }

    var requested by remember { mutableStateOf(ThreeProvider.MAPLIBRE) }
    val selection = remember(requested, keyState) {
        resolveProviderSelection(requested = requested, googleMapsKey = keyState)
    }

    var googleDesign by remember { mutableStateOf<GoogleMapDesign>(GoogleMapDesign.Normal) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = THREE_PROVIDERS_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = THREE_PROVIDERS_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )
    val googleMapsState = rememberGoogleMapViewState(cameraPosition = THREE_PROVIDERS_CAMERA)

    val markerState = remember {
        MarkerState(
            position = THREE_PROVIDERS_CAMERA.position,
            icon = ColorDefaultIcon(
                fillColor = THREE_PROVIDER_MARKER_COLOR,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
            ),
        )
    }
    val circleState = remember {
        CircleState(
            center = THREE_PROVIDERS_CAMERA.position,
            radiusMeters = 800.0,
            fillColor = THREE_PROVIDER_CIRCLE_COLOR.copy(alpha = 0.2f),
            strokeColor = THREE_PROVIDER_CIRCLE_COLOR,
            strokeWidth = 2.dp,
        )
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Circle(circleState)
        Marker(markerState)
    }

    var previousProvider by remember { mutableStateOf(selection.active) }
    var handoff by remember { mutableStateOf<CameraHandoff?>(null) }

    LaunchedEffect(selection.active) {
        val target = selection.active
        if (target == previousProvider) return@LaunchedEffect

        val sourceCamera = when (previousProvider) {
            ThreeProvider.MAPLIBRE -> mapLibreState.cameraPosition
            ThreeProvider.OPEN_MOBILE_MAPS -> openMobileMapsState.cameraPosition
            ThreeProvider.GOOGLE_MAPS -> googleMapsState.cameraPosition
        }
        val result = cameraHandoff(
            from = previousProvider,
            to = target,
            camera = cameraSnapshotOf(sourceCamera),
        )
        val destinationCamera = MapCameraPosition(
            position = GeoPoint(result.after.latitude, result.after.longitude),
            zoom = result.after.zoom,
            tilt = result.after.tilt,
            bearing = result.after.bearing,
        )
        when (target) {
            ThreeProvider.MAPLIBRE -> mapLibreState.moveCameraTo(destinationCamera)
            ThreeProvider.OPEN_MOBILE_MAPS -> openMobileMapsState.moveCameraTo(destinationCamera)
            ThreeProvider.GOOGLE_MAPS -> googleMapsState.moveCameraTo(destinationCamera)
        }
        handoff = result
        previousProvider = target
    }

    LaunchedEffect(googleDesign) {
        googleMapsState.mapDesignType = googleDesign
    }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(THREE_PROVIDER_PREVIEW_HEIGHT),
        ) {
            when (selection.active) {
                ThreeProvider.MAPLIBRE -> MapLibreMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = mapLibreState,
                    content = mapContent,
                )

                ThreeProvider.OPEN_MOBILE_MAPS -> OpenMobileMapsMapView(
                    modifier = Modifier.fillMaxSize(),
                    state = openMobileMapsState,
                    content = mapContent,
                )

                ThreeProvider.GOOGLE_MAPS -> if (keyState.isUsable) {
                    GoogleMapView(
                        modifier = Modifier.fillMaxSize(),
                        state = googleMapsState,
                        content = mapContent,
                    )
                } else {
                    ApiKeyFallbackPanel(
                        requested = requested,
                        keyState = keyState,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            ThreeProviderSwitch(
                requested = requested,
                active = selection.active,
                keyState = keyState,
                onSelect = { requested = it },
                modifier = Modifier.align(Alignment.TopCenter),
            )

            if (selection.active == ThreeProvider.GOOGLE_MAPS && keyState.isUsable) {
                GoogleDesignSelector(
                    selected = googleDesign,
                    onSelect = { googleDesign = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(8.dp),
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { FallbackNotice(selection) }
            item { CameraHandoffCard(handoff) }
            item { SetupGuideCard() }
            item { FactTableCard() }
            item { CostCard() }
        }
    }
}
