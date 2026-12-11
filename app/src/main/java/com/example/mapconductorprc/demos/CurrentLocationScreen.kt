package com.example.mapconductorprc.demos

import android.Manifest
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mapconductorprc.location.DeviceLocationSource
import com.example.mapconductorprc.location.LocationBackend
import com.example.mapconductorprc.location.LocationFix
import com.example.mapconductorprc.location.hasLocationPermission
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.circle.Circle
import com.mapconductor.compose.marker.Marker
import com.mapconductor.core.circle.CircleState
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.ColorDefaultIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import java.util.Locale
import kotlinx.coroutines.delay

private val INITIAL_CAMERA = MapCameraPosition(
    position = SIMULATION_CENTER,
    zoom = 15.0,
)

private const val FOLLOW_ANIMATION_MS = 350L
private const val PROGRAMMATIC_MOVE_WINDOW_MS = 600L
private const val SIMULATION_INTERVAL_MS = 1_000L

private val LOCATION_BLUE = Color(0xFF1E88E5)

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

private fun formatCoordinate(position: GeoPoint): String =
    String.format(Locale.US, "%.5f, %.5f", position.latitude, position.longitude)

@Composable
fun CurrentLocationScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current

    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var permissionGranted by remember { mutableStateOf(hasLocationPermission(context)) }
    var simulationEnabled by remember { mutableStateOf(false) }
    var followEnabled by remember { mutableStateOf(true) }
    var latestFix by remember { mutableStateOf<LocationFix?>(null) }
    var appliedPosition by remember { mutableStateOf<GeoPoint?>(null) }
    var backendLabel by remember { mutableStateOf("未開始") }
    var statusMessage by remember { mutableStateOf("位置情報の利用許可を確認しています") }
    var simulationTick by remember { mutableIntStateOf(0) }
    var lastProgrammaticMoveAt by remember { mutableLongStateOf(0L) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val markerState = remember {
        MarkerState(
            position = INITIAL_CAMERA.position,
            id = "current-location",
            icon = ColorDefaultIcon(
                fillColor = LOCATION_BLUE,
                strokeColor = Color.White,
                strokeWidth = 3.dp,
                scale = 1.2f,
                label = "現在地",
                labelTextColor = Color.White,
                labelTextSize = 12.sp,
            ),
            clickable = false,
        )
    }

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

    fun centerCameraOn(position: GeoPoint) {
        lastProgrammaticMoveAt = SystemClock.elapsedRealtime()
        val target = followCameraTarget(
            current = if (useOpenMobileMaps) openMobileMapsState.cameraPosition else mapLibreState.cameraPosition,
            position = position,
        )
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(target, durationMillis = FOLLOW_ANIMATION_MS)
        } else {
            mapLibreState.moveCameraTo(target, durationMillis = FOLLOW_ANIMATION_MS)
        }
    }

    // 権限があるときだけ実測位を開始する。疑似モード中は端末の測位を止める。
    DisposableEffect(permissionGranted, simulationEnabled) {
        val source = DeviceLocationSource(context)
        if (permissionGranted && !simulationEnabled) {
            statusMessage = "測位を開始しています…"
            source.start(
                onFix = { fix -> latestFix = fix },
                onUnavailable = { reason ->
                    statusMessage = "$reason（疑似現在地で試せます）"
                    backendLabel = "利用不可"
                },
            )
        }
        onDispose { source.stop() }
    }

    LaunchedEffect(simulationEnabled) {
        if (!simulationEnabled) return@LaunchedEffect
        while (true) {
            val fix = simulatedFixAt(SIMULATION_CENTER, simulationTick)
            latestFix = LocationFix(
                latitude = fix.position.latitude,
                longitude = fix.position.longitude,
                accuracyMeters = fix.accuracyMeters,
                bearingDegrees = fix.bearingDegrees,
                backend = LocationBackend.Platform,
                timestampMillis = System.currentTimeMillis(),
            )
            simulationTick += 1
            delay(SIMULATION_INTERVAL_MS)
        }
    }

    // 位置が更新されたらマーカー・精度円・追従カメラをまとめて反映する。
    LaunchedEffect(latestFix) {
        val fix = latestFix ?: return@LaunchedEffect
        val point = GeoPoint(fix.latitude, fix.longitude)
        if (!shouldAcceptFix(appliedPosition, point)) return@LaunchedEffect
        appliedPosition = point
        markerState.position = point
        accuracyCircle.center = point
        accuracyCircle.radiusMeters = accuracyRadiusMeters(fix.accuracyMeters)
        backendLabel = if (simulationEnabled) {
            "疑似現在地"
        } else {
            fix.backend.label
        }
        statusMessage = if (simulationEnabled) {
            "疑似現在地を 1 秒ごとに更新中"
        } else {
            String.format(
                Locale.US,
                "測位中（精度 ±%.0fm）",
                accuracyRadiusMeters(fix.accuracyMeters),
            )
        }
        if (followEnabled) centerCameraOn(point)
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        lastProgrammaticMoveAt = SystemClock.elapsedRealtime()
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        Circle(accuracyCircle)
        Marker(markerState)
    }

    // ユーザーのパン／ズームで追従を解除する。プログラムからの移動では解除しない。
    fun handleCameraMoveStart() {
        // 初期表示やスタイル読込中のカメライベントで追従が切れないよう、最初の fix まで待つ
        if (appliedPosition == null) return
        val isProgrammatic = SystemClock.elapsedRealtime() - lastProgrammaticMoveAt < PROGRAMMATIC_MOVE_WINDOW_MS
        if (!shouldKeepFollowMode(followEnabled, isProgrammatic)) {
            followEnabled = false
        }
    }

    val activeCameraLabel = if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onCameraMoveStart = { handleCameraMoveStart() },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onCameraMoveStart = { handleCameraMoveStart() },
                content = mapContent,
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .fillMaxWidth()
                .padding(8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "現在地: ${formatCoordinate(appliedPosition ?: INITIAL_CAMERA.position)}",
                )
                Text(
                    text = "測位: $backendLabel / 地図: $activeCameraLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "追従: ${if (followEnabled) "ON" else "OFF"} / " +
                        "疑似現在地: ${if (simulationEnabled) "ON" else "OFF"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
                if (!permissionGranted && !simulationEnabled) {
                    Text(
                        text = "現在地と精度円の表示には位置情報の許可が必要です。取れない場合は疑似現在地で試せます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                if (hasLocationPermission(context)) {
                                    permissionGranted = true
                                } else {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                        ),
                                    )
                                }
                            },
                            modifier = Modifier.weight(1.2f),
                            contentPadding = CURRENT_LOCATION_BUTTON_PADDING,
                        ) {
                            Text(
                                "位置情報を許可",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                        Button(
                            onClick = {
                                simulationEnabled = true
                                followEnabled = true
                                simulatedFixAt(SIMULATION_CENTER, simulationTick).let { fix ->
                                    centerCameraOn(fix.position)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = CURRENT_LOCATION_BUTTON_PADDING,
                            colors = toggleButtonColors(active = false),
                        ) {
                            Text(
                                "疑似で試す",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    contentPadding = CURRENT_LOCATION_BUTTON_PADDING,
                ) {
                    Text(
                        if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            followEnabled = !followEnabled
                            if (followEnabled) {
                                appliedPosition?.let { position -> centerCameraOn(position) }
                            }
                        },
                        colors = toggleButtonColors(followEnabled),
                        modifier = Modifier.weight(1.1f),
                        contentPadding = CURRENT_LOCATION_BUTTON_PADDING,
                    ) {
                        Text(
                            if (followEnabled) "追従: ON" else "追従: OFF",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            followEnabled = true
                            appliedPosition?.let { position -> centerCameraOn(position) }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = CURRENT_LOCATION_BUTTON_PADDING,
                    ) {
                        Text(
                            "現在地へ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            simulationEnabled = !simulationEnabled
                            if (!simulationEnabled) {
                                latestFix = null
                                statusMessage = if (permissionGranted) {
                                    "端末の測位に戻します"
                                } else {
                                    "位置情報の権限が必要です"
                                }
                            } else {
                                followEnabled = true
                            }
                        },
                        colors = toggleButtonColors(simulationEnabled),
                        modifier = Modifier.weight(1.1f),
                        contentPadding = CURRENT_LOCATION_BUTTON_PADDING,
                    ) {
                        Text(
                            if (simulationEnabled) "疑似: ON" else "疑似: OFF",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = "疑似現在地は東京駅周辺を半径約 35m で周回します。" +
                        "地図をパン／ズームすると追従は自動で OFF になります。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

private val CURRENT_LOCATION_BUTTON_PADDING = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
