package com.example.mapconductorprc.demos

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre

private val INITIAL_CAMERA = MapCameraPosition(
    position = OfflinePreset.TOKYO.position,
    zoom = OFFLINE_DETAIL_ZOOM,
)

private const val PROBE_LOG_LIMIT = 4
private const val CACHE_REFRESH_INTERVAL_MS = 5_000L
private const val CAMERA_ANIMATION_MS = 700L

private val ONLINE_COLOR = Color(0xFF1B5E20)
private val LIMITED_COLOR = Color(0xFFF9A825)
private val OFFLINE_COLOR = Color(0xFFB71C1C)
private val PROBE_MARKER_COLOR = Color(0xFFE60012)

private val PROBE_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss")

private data class CacheUsage(
    val filesDirBytes: Long,
    val cacheDirBytes: Long,
)

private fun snapshotOf(capabilities: NetworkCapabilities?, connected: Boolean): NetworkSnapshot {
    if (!connected || capabilities == null) {
        return NetworkSnapshot(NetworkTransport.NONE, connected = false, validated = false)
    }
    val transport = when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.WIFI
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransport.CELLULAR
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransport.ETHERNET
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> NetworkTransport.VPN
        else -> NetworkTransport.OTHER
    }
    return NetworkSnapshot(
        transport = transport,
        connected = true,
        validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
    )
}

private fun readNetworkSnapshot(manager: ConnectivityManager): NetworkSnapshot {
    val activeNetwork = runCatching { manager.activeNetwork }.getOrNull()
        ?: return NetworkSnapshot(NetworkTransport.NONE, connected = false, validated = false)
    val capabilities = runCatching { manager.getNetworkCapabilities(activeNetwork) }.getOrNull()
    return snapshotOf(capabilities, connected = true)
}

private fun measureCacheUsage(context: Context): CacheUsage = CacheUsage(
    filesDirBytes = directorySizeBytes(context.filesDir),
    cacheDirBytes = directorySizeBytes(context.cacheDir),
)

@Composable
private fun toggleButtonColors(active: Boolean): ButtonColors =
    if (active) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
private fun ConnectivityBanner(
    modifier: Modifier = Modifier,
    snapshot: NetworkSnapshot,
    forcedOffline: Boolean,
    providerLabel: String,
) {
    val state = networkStateOf(snapshot)
    val bannerColor = when (state) {
        NetworkState.ONLINE -> ONLINE_COLOR
        NetworkState.LIMITED -> LIMITED_COLOR
        NetworkState.OFFLINE -> OFFLINE_COLOR
    }
    val bannerTextColor = if (state == NetworkState.LIMITED) Color.Black else Color.White

    Surface(
        modifier = modifier
            .statusBarsPadding()
            .padding(8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
    ) {
        Column {
            Surface(color = bannerColor) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = state.label,
                        color = bannerTextColor,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = snapshot.transport.label,
                        color = bannerTextColor,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("地図: $providerLabel", style = MaterialTheme.typography.bodySmall)
                if (forcedOffline) {
                    Text(
                        text = "MapLibre の接続フラグを強制 OFF 中（機内モードの代用）",
                        style = MaterialTheme.typography.bodySmall,
                        color = OFFLINE_COLOR,
                    )
                }
            }
        }
    }
}

@Composable
fun OfflineCacheScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val connectivityManager = remember(context) {
        context.getSystemService(ConnectivityManager::class.java)
    }

    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var networkSnapshot by remember {
        mutableStateOf(NetworkSnapshot(NetworkTransport.NONE, connected = false, validated = false))
    }
    var networkMonitoringFailed by remember { mutableStateOf(false) }
    var selectedPreset by remember { mutableStateOf(OfflinePreset.TOKYO) }
    var detailedZoom by remember { mutableStateOf(true) }
    var visited by remember { mutableStateOf(setOf(OfflinePreset.TOKYO)) }
    var probeLog by remember { mutableStateOf(emptyList<String>()) }
    var usage by remember { mutableStateOf<CacheUsage?>(null) }
    var statusNote by remember {
        mutableStateOf(
            "キャッシュ設定 API は MapConductor 非公開（MapLibre ambient cache 既定 50MB）",
        )
    }
    var forcedOffline by remember { mutableStateOf(false) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val probeMarker = remember {
        MarkerState(
            position = OfflinePreset.TOKYO.position,
            id = "offline-cache-probe",
            icon = ColorDefaultIcon(
                fillColor = PROBE_MARKER_COLOR,
                strokeColor = Color.White,
                strokeWidth = 2.dp,
                label = "検証",
                labelTextColor = Color.White,
                labelTextSize = 11.sp,
            ),
            clickable = false,
        )
    }

    DisposableEffect(connectivityManager) {
        val manager = connectivityManager
        if (manager == null) {
            networkMonitoringFailed = true
            return@DisposableEffect onDispose {}
        }
        networkSnapshot = readNetworkSnapshot(manager)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkSnapshot = readNetworkSnapshot(manager)
            }

            override fun onLost(network: Network) {
                networkSnapshot = readNetworkSnapshot(manager)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                networkSnapshot = snapshotOf(networkCapabilities, connected = true)
            }
        }
        val registered = runCatching {
            manager.registerDefaultNetworkCallback(callback)
        }.isSuccess
        networkMonitoringFailed = !registered
        onDispose {
            runCatching { manager.unregisterNetworkCallback(callback) }
        }
    }

    // 履歴に残した接続状態を画面離脱時に戻す（他デモへ影響させない）
    DisposableEffect(Unit) {
        onDispose {
            if (forcedOffline) {
                runCatching { MapLibre.setConnected(null) }
            }
        }
    }

    // MapConductor はタイルキャッシュ API を公開していないため、状態監視は接続と容量だけを行う
    LaunchedEffect(useOpenMobileMaps, selectedPreset, detailedZoom, networkSnapshot) {
        while (true) {
            usage = withContext(Dispatchers.IO) { measureCacheUsage(context) }
            delay(CACHE_REFRESH_INTERVAL_MS)
        }
    }

    fun moveCamera(position: MapCameraPosition) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(position, durationMillis = CAMERA_ANIMATION_MS)
        } else {
            mapLibreState.moveCameraTo(position, durationMillis = CAMERA_ANIMATION_MS)
        }
    }

    fun addProbe(reason: String, preset: OfflinePreset, outcome: CacheProbeOutcome) {
        val entry = "${LocalTime.now().format(PROBE_TIME_FORMAT)} $reason " +
            "${preset.label} ${zoomLabel(if (detailedZoom) OFFLINE_DETAIL_ZOOM else OFFLINE_WIDE_ZOOM)}" +
            " → ${outcome.label}"
        probeLog = (listOf(entry) + probeLog).take(PROBE_LOG_LIMIT)
    }

    fun moveToPreset(preset: OfflinePreset) {
        val outcome = cacheOutcome(preset, visited, networkSnapshot.connected)
        moveCamera(presetCameraPosition(preset, detailedZoom))
        probeMarker.position = preset.position
        selectedPreset = preset
        if (networkSnapshot.connected) {
            visited = visited + preset
        }
        addProbe("移動", preset, outcome)
    }

    fun toggleZoom() {
        detailedZoom = !detailedZoom
        val position = presetCameraPosition(selectedPreset, detailedZoom)
        moveCamera(position)
        addProbe(
            "ズーム",
            selectedPreset,
            cacheOutcome(selectedPreset, visited, networkSnapshot.connected),
        )
    }

    fun toggleForcedOffline() {
        val next = !forcedOffline
        val result = runCatching {
            MapLibre.setConnected(if (next) false else null)
        }
        if (result.isSuccess) {
            forcedOffline = next
            statusNote = if (next) {
                "MapLibre.setConnected(false) を適用（この画面だけ）"
            } else {
                "MapLibre.setConnected(null) で自動検知に戻した"
            }
        } else {
            statusNote = "MapLibre の接続フラグを変更できませんでした: " +
                (result.exceptionOrNull()?.message ?: "unknown")
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Marker(probeMarker)
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val providerLabel = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"
    val expectation = cacheOutcome(selectedPreset, visited, networkSnapshot.connected)
    val zoom = if (detailedZoom) OFFLINE_DETAIL_ZOOM else OFFLINE_WIDE_ZOOM

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                content = mapContent,
            )
        }

        ConnectivityBanner(
            modifier = Modifier.align(Alignment.TopCenter),
            snapshot = networkSnapshot,
            forcedOffline = forcedOffline,
            providerLabel = providerLabel,
        )

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 108.dp, start = 8.dp, end = 8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    text = "中心: ${selectedPreset.label}（${selectedPreset.areaNote}） / ${zoomLabel(zoom)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "期待: ${expectation.label}" +
                        if (selectedPreset in visited && !networkSnapshot.connected) {
                            "（取得済みタイルのみ表示）"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "filesDir ${formatCacheBytes(usage?.filesDirBytes ?: 0L)}" +
                        " / cacheDir ${formatCacheBytes(usage?.cacheDirBytes ?: 0L)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = statusNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (networkMonitoringFailed) {
                    Text(
                        text = "ACCESS_NETWORK_STATE が無いため接続監視できません",
                        style = MaterialTheme.typography.bodySmall,
                        color = OFFLINE_COLOR,
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("プリセット移動（オンラインで一度表示 → 機内モードで再訪）")
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(OfflinePreset.entries, key = { it.name }) { preset ->
                        Button(
                            onClick = { moveToPreset(preset) },
                            colors = toggleButtonColors(selectedPreset == preset),
                        ) {
                            Text(preset.label)
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { toggleZoom() },
                        modifier = Modifier.weight(1f),
                        contentPadding = OFFLINE_BUTTON_PADDING,
                    ) {
                        Text(
                            "ズーム: ${zoomLabel(zoom)}",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        modifier = Modifier.weight(1f),
                        contentPadding = OFFLINE_BUTTON_PADDING,
                    ) {
                        Text(
                            if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { toggleForcedOffline() },
                        enabled = !useOpenMobileMaps,
                        modifier = Modifier.weight(1.3f),
                        contentPadding = OFFLINE_BUTTON_PADDING,
                        colors = toggleButtonColors(forcedOffline && !useOpenMobileMaps),
                    ) {
                        Text(
                            if (forcedOffline) "強制オフライン ON" else "強制オフライン OFF",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            visited = emptySet()
                            probeLog = emptyList()
                            statusNote = "閲覧履歴をリセットしました（東京駅も未閲覧に戻る）"
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = OFFLINE_BUTTON_PADDING,
                        colors = toggleButtonColors(active = false),
                    ) {
                        Text(
                            "履歴リセット",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = if (probeLog.isEmpty()) {
                        "まだ操作ログがありません。"
                    } else {
                        probeLog.joinToString("\n")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = "タイル単位でキャッシュされるため、同じ場所でもズームを変えると" +
                        "未取得の z/x/y が増えてミスしやすくなります。Open Mobile Maps の" +
                        "「強制オフライン」は MapLibre 専用です。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

private val OFFLINE_BUTTON_PADDING = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
