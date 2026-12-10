package com.example.mapconductorprc.demos

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlinx.coroutines.delay

private val NMEA_START_LOCATION = GeoPoint(35.68124, 139.76712)

private val NMEA_INITIAL_CAMERA = MapCameraPosition(
    position = NMEA_START_LOCATION,
    zoom = 15.2,
    tilt = 35.0,
)

private val NMEA_NAV_CAMERA_ZOOM = 17.0
private val NMEA_NAV_CAMERA_TILT = 50.0

private val NMEA_ACCENT = Color(0xFF00E676)
private val NMEA_ACCENT_MUTED = Color(0xFF1B5E20)
private val NMEA_WARNING = Color(0xFFFFB300)
private val NMEA_HUD_BACKGROUND = Color(0xF20A0F13)
private val NMEA_HUD_PANEL = Color(0xFF121A20)
private val NMEA_HUD_TEXT = Color(0xFFE6F1EA)
private val NMEA_HUD_SUBTLE = Color(0xFF8FA79B)

private const val NMEA_PLAYBACK_INTERVAL_MS = 150L
private const val NMEA_TRACK_CAPACITY = 800

private fun Context.findNmeaActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@Composable
private fun NmeaStatCell(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
    valueColor: Color = NMEA_HUD_TEXT,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            color = NMEA_HUD_SUBTLE,
            fontSize = 10.sp,
            letterSpacing = 1.sp,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = valueColor,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                text = unit,
                color = NMEA_HUD_SUBTLE,
                fontSize = 10.sp,
                modifier = Modifier.padding(start = 2.dp, bottom = 3.dp),
            )
        }
    }
}

@Composable
private fun NmeaHud(
    snapshot: CycleComputerSnapshot,
    index: Int,
    total: Int,
    providerLabel: String,
    playing: Boolean,
    kioskMessage: String,
    onTogglePlay: () -> Unit,
    onReset: () -> Unit,
    onToggleProvider: () -> Unit,
    onLockTask: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = NMEA_HUD_BACKGROUND,
            shadowElevation = 8.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "NMEA CYCLE COMPUTER",
                        color = NMEA_HUD_SUBTLE,
                        fontSize = 10.sp,
                        letterSpacing = 2.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (snapshot.fix) NMEA_ACCENT_MUTED else Color(0xFF4E2A00),
                    ) {
                        Text(
                            text = if (snapshot.fix) "FIX 3D" else "NO FIX",
                            color = if (snapshot.fix) NMEA_ACCENT else NMEA_WARNING,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = NMEA_HUD_PANEL,
                        modifier = Modifier.padding(start = 6.dp),
                    ) {
                        Text(
                            text = "LOCK TASK",
                            color = NMEA_HUD_SUBTLE,
                            fontSize = 10.sp,
                            letterSpacing = 1.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", snapshot.speedKmh),
                        color = NMEA_ACCENT,
                        fontSize = 64.sp,
                        lineHeight = 64.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = "km/h",
                        color = NMEA_HUD_SUBTLE,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(start = 6.dp, bottom = 12.dp),
                    )
                    Text(
                        text = snapshot.bearingDegrees?.let { formatNmeaBearing(it) } ?: "--",
                        color = NMEA_HUD_SUBTLE,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 14.dp),
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = Color(0xFF24323A),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    NmeaStatCell(
                        label = "DIST",
                        value = String.format(Locale.US, "%.2f", snapshot.distanceMeters / 1000.0),
                        unit = "km",
                        modifier = Modifier.weight(1f),
                    )
                    NmeaStatCell(
                        label = "ALT",
                        value = snapshot.altitudeMeters?.let { String.format(Locale.US, "%.0f", it) } ?: "--",
                        unit = "m",
                        modifier = Modifier.weight(1f),
                    )
                    NmeaStatCell(
                        label = "SAT",
                        value = snapshot.satellites.toString().padStart(2, '0'),
                        unit = "ch",
                        modifier = Modifier.weight(1f),
                    )
                    NmeaStatCell(
                        label = "NMEA",
                        value = snapshot.sentenceCount.toString(),
                        unit = "行",
                        modifier = Modifier.weight(1f),
                        valueColor = if (snapshot.checksumFailures > 0) NMEA_WARNING else NMEA_HUD_TEXT,
                    )
                }

                Text(
                    text = snapshot.position?.let {
                        String.format(Locale.US, "%.5f, %.5f / UTC %s", it.latitude, it.longitude, snapshot.lastUtcTime ?: "--")
                    } ?: "GPS フィックス待ち",
                    color = NMEA_HUD_SUBTLE,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = NMEA_HUD_BACKGROUND,
            shadowElevation = 8.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = snapshot.lastSentence ?: "疑似 NMEA ストリーム待ち",
                    color = NMEA_HUD_SUBTLE,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "サンプル ${index.coerceAtMost(total)} / $total（${providerLabel}）" +
                        if (snapshot.checksumFailures > 0) " / チェックサム失敗 ${snapshot.checksumFailures}" else "",
                    color = NMEA_HUD_SUBTLE,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(4.dp)
                        .background(Color(0xFF24323A), RoundedCornerShape(2.dp)),
                ) {
                    val progress = if (total == 0) 0f else index.toFloat() / total
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(NMEA_ACCENT, RoundedCornerShape(2.dp)),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onTogglePlay,
                        modifier = Modifier.weight(1.3f),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NMEA_ACCENT,
                            contentColor = Color(0xFF04140B),
                        ),
                    ) {
                        Text(if (playing) "一時停止" else "疑似 GPS 再生", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onReset,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NMEA_HUD_PANEL,
                            contentColor = NMEA_HUD_TEXT,
                        ),
                    ) {
                        Text("リセット", fontSize = 12.sp)
                    }
                    Button(
                        onClick = onToggleProvider,
                        modifier = Modifier.weight(1.2f),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NMEA_HUD_PANEL,
                            contentColor = NMEA_HUD_TEXT,
                        ),
                    ) {
                        Text(
                            text = if (providerLabel == "MapLibre") "OMM に切替" else "MapLibre に切替",
                            fontSize = 12.sp,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = kioskMessage,
                        color = NMEA_HUD_SUBTLE,
                        fontSize = 9.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = onLockTask,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF24323A),
                            contentColor = NMEA_HUD_TEXT,
                        ),
                    ) {
                        Text("画面ピン留め", fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

private fun formatNmeaBearing(degrees: Double): String {
    val directions = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val normalized = nmeaNormalizeDegrees(degrees)
    val direction = directions[((normalized + 22.5) / 45.0).toInt() % directions.size]
    return String.format(Locale.US, "%03.0f° %s", normalized, direction)
}

@Composable
fun NmeaCycleComputerScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val stream = remember { simulatedNmeaStream() }
    val computer = remember { NmeaCycleComputer(trackCapacity = NMEA_TRACK_CAPACITY) }

    var snapshot by remember { mutableStateOf(CycleComputerSnapshot()) }
    var index by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var resetToken by remember { mutableIntStateOf(0) }
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var kioskMessage by remember { mutableStateOf("専用端末では Device Owner で Lock Task を許可します") }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = NMEA_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = NMEA_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val trackState = remember {
        PolylineState(
            points = emptyList(),
            id = "nmea-cycle-track",
            strokeColor = NMEA_ACCENT,
            strokeWidth = 4.dp,
            zIndex = 2,
        )
    }
    val bikeMarker = remember {
        MarkerState(
            position = NMEA_START_LOCATION,
            id = "nmea-cycle-bike",
            icon = ColorDefaultIcon(
                fillColor = NMEA_ACCENT,
                strokeColor = Color(0xFF04140B),
                strokeWidth = 3.dp,
            ),
        )
    }

    fun moveCamera(location: NmeaLocation?, bearing: Double?) {
        val position = location?.let { GeoPoint(it.latitude, it.longitude) } ?: return
        val target = MapCameraPosition(
            position = position,
            zoom = NMEA_NAV_CAMERA_ZOOM,
            tilt = NMEA_NAV_CAMERA_TILT,
            bearing = nmeaNormalizeDegrees(bearing ?: 0.0),
        )
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(target, durationMillis = 300L)
        } else {
            mapLibreState.moveCameraTo(target, durationMillis = 300L)
        }
    }

    LaunchedEffect(playing, resetToken) {
        if (!playing) return@LaunchedEffect
        while (playing && index < stream.size) {
            snapshot = computer.acceptRaw(stream[index])
            index += 1
            delay(NMEA_PLAYBACK_INTERVAL_MS)
        }
        if (index >= stream.size) {
            playing = false
        }
    }

    LaunchedEffect(snapshot) {
        if (snapshot.track.isEmpty()) return@LaunchedEffect
        trackState.points = snapshot.track.map { GeoPoint(it.latitude, it.longitude) }
        snapshot.position?.let { position ->
            bikeMarker.position = GeoPoint(position.latitude, position.longitude)
        }
        moveCamera(snapshot.position, snapshot.bearingDegrees)
    }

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

    fun resetDemo() {
        playing = false
        resetToken += 1
        snapshot = computer.reset()
        index = 0
        trackState.points = emptyList()
        bikeMarker.position = NMEA_START_LOCATION
        mapLibreState.moveCameraTo(NMEA_INITIAL_CAMERA)
        openMobileMapsState.moveCameraTo(NMEA_INITIAL_CAMERA)
    }

    fun tryLockTask() {
        val activity = context.findNmeaActivity()
        if (activity == null) {
            kioskMessage = "Activity が見つからず Lock Task を開始できません"
            return
        }
        kioskMessage = runCatching {
            activity.startLockTask()
            "Lock Task を要求しました（Device Owner / ピン留め設定が必要）"
        }.getOrElse { error ->
            "Lock Task 不可: ${error.javaClass.simpleName}"
        }
    }

    val providerLabel = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"

    val mapContent: @Composable MapViewScope.() -> Unit = {
        if (trackState.points.size >= 2) {
            Polyline(trackState)
        }
        Marker(bikeMarker)
    }

    Box(modifier = modifier.fillMaxSize()) {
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

        NmeaHud(
            snapshot = snapshot,
            index = index,
            total = stream.size,
            providerLabel = providerLabel,
            playing = playing,
            kioskMessage = kioskMessage,
            onTogglePlay = {
                if (index >= stream.size) {
                    resetDemo()
                    playing = true
                } else {
                    playing = !playing
                }
            },
            onReset = { resetDemo() },
            onToggleProvider = { useOpenMobileMaps = !useOpenMobileMaps },
            onLockTask = { tryLockTask() },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        if (!playing && index == 0) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
                shape = CircleShape,
                color = NMEA_HUD_BACKGROUND.copy(alpha = 0.92f),
                shadowElevation = 4.dp,
            ) {
                Text(
                    text = "疑似 GPS を再生すると走行軌跡と HUD が更新されます",
                    color = NMEA_HUD_SUBTLE,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}
