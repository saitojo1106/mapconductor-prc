package com.example.mapconductorprc.demos

import android.graphics.Color as AndroidColor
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.heatmap.HeatmapGradient
import com.mapconductor.heatmap.HeatmapGradientStop
import com.mapconductor.heatmap.HeatmapOverlay
import com.mapconductor.heatmap.HeatmapOverlayState
import com.mapconductor.heatmap.HeatmapPointState
import com.mapconductor.heatmap.HeatmapPoints
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import kotlinx.coroutines.delay

private val ESP32_INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6740, 139.7680),
    zoom = 13.6,
)

private const val ESP32_PREFILL_SAMPLES = 36
private const val ESP32_LIVE_STREAM_SEED = 143L

private fun esp32GradientOf(sensor: Esp32SensorType): HeatmapGradient = when (sensor) {
    Esp32SensorType.TEMPERATURE -> HeatmapGradient(
        listOf(
            HeatmapGradientStop(0.0, AndroidColor.argb(0, 33, 150, 243)),
            HeatmapGradientStop(0.2, AndroidColor.rgb(33, 150, 243)),
            HeatmapGradientStop(0.55, AndroidColor.rgb(76, 175, 80)),
            HeatmapGradientStop(0.8, AndroidColor.rgb(255, 193, 7)),
            HeatmapGradientStop(1.0, AndroidColor.rgb(229, 57, 53)),
        ),
    )
    Esp32SensorType.HUMIDITY -> HeatmapGradient(
        listOf(
            HeatmapGradientStop(0.0, AndroidColor.argb(0, 255, 179, 0)),
            HeatmapGradientStop(0.25, AndroidColor.rgb(255, 179, 0)),
            HeatmapGradientStop(0.6, AndroidColor.rgb(38, 198, 218)),
            HeatmapGradientStop(1.0, AndroidColor.rgb(40, 53, 147)),
        ),
    )
    Esp32SensorType.CO2 -> HeatmapGradient(
        listOf(
            HeatmapGradientStop(0.0, AndroidColor.argb(0, 102, 187, 106)),
            HeatmapGradientStop(0.25, AndroidColor.rgb(102, 187, 106)),
            HeatmapGradientStop(0.55, AndroidColor.rgb(255, 213, 79)),
            HeatmapGradientStop(0.8, AndroidColor.rgb(255, 138, 0)),
            HeatmapGradientStop(1.0, AndroidColor.rgb(198, 40, 40)),
        ),
    )
}

@Composable
private fun esp32SelectionColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
private fun Esp32CompactButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = esp32SelectionColors(selected),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, fontSize = 11.sp)
    }
}

@Composable
private fun Esp32SensorReadout(
    label: String,
    value: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun Esp32SensorHeatmapScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var sensor by remember { mutableStateOf(Esp32SensorType.TEMPERATURE) }
    var payloadFormat by remember { mutableStateOf(Esp32PayloadFormat.BINARY) }
    var streaming by remember { mutableStateOf(true) }
    var parseError by remember { mutableStateOf<String?>(null) }

    val stream = remember { Esp32SimulatedStream(seed = ESP32_LIVE_STREAM_SEED, startSequence = ESP32_PREFILL_SAMPLES + 1) }
    var samples by remember {
        mutableStateOf(Esp32SimulatedStream(seed = 43L).prefill(ESP32_PREFILL_SAMPLES))
    }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = ESP32_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = ESP32_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )

    val heatmapState = remember {
        HeatmapOverlayState(
            radiusPx = 28,
            opacity = 0.72,
            gradient = esp32GradientOf(Esp32SensorType.TEMPERATURE),
            maxIntensity = 1.0,
        )
    }

    val latest = samples.lastOrNull()

    val heatmapPoints = remember(samples, sensor) {
        samples.mapIndexed { index, packet ->
            HeatmapPointState(
                position = packet.position,
                weight = esp32HeatmapWeight(packet, sensor),
                id = "esp32-$index-${packet.sequence}",
                extra = index,
            )
        }
    }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        HeatmapOverlay(state = heatmapState) {
            HeatmapPoints(heatmapPoints)
        }
    }

    var previousProvider by remember { mutableStateOf(Esp32MapProvider.MAPLIBRE) }

    LaunchedEffect(useOpenMobileMaps) {
        val target = if (useOpenMobileMaps) {
            Esp32MapProvider.OPEN_MOBILE_MAPS
        } else {
            Esp32MapProvider.MAPLIBRE
        }
        if (target == previousProvider) return@LaunchedEffect

        val source = when (previousProvider) {
            Esp32MapProvider.MAPLIBRE -> mapLibreState.cameraPosition
            Esp32MapProvider.OPEN_MOBILE_MAPS -> openMobileMapsState.cameraPosition
        }
        val handoff = esp32CameraHandoff(
            from = previousProvider,
            to = target,
            camera = Esp32CameraSnapshot(
                latitude = source.position.latitude,
                longitude = source.position.longitude,
                zoom = source.zoom,
                tilt = source.tilt,
                bearing = source.bearing,
            ),
        )
        val destination = MapCameraPosition(
            position = GeoPoint(handoff.after.latitude, handoff.after.longitude),
            zoom = handoff.after.zoom,
            tilt = handoff.after.tilt,
            bearing = handoff.after.bearing,
        )
        when (target) {
            Esp32MapProvider.MAPLIBRE -> mapLibreState.moveCameraTo(destination)
            Esp32MapProvider.OPEN_MOBILE_MAPS -> openMobileMapsState.moveCameraTo(destination)
        }
        previousProvider = target
    }

    LaunchedEffect(sensor) {
        heatmapState.gradient = esp32GradientOf(sensor)
    }

    LaunchedEffect(streaming, payloadFormat) {
        if (!streaming) return@LaunchedEffect
        while (true) {
            val packet = stream.next()
            val payload = when (payloadFormat) {
                Esp32PayloadFormat.BINARY -> encodeEsp32Binary(packet)
                Esp32PayloadFormat.JSON -> encodeEsp32Json(packet)
            }
            when (val result = parseEsp32Payload(payload)) {
                is Esp32PacketParseResult.Parsed -> {
                    samples = appendEsp32Sample(samples, result.packet)
                }

                is Esp32PacketParseResult.Rejected -> parseError = result.reason
            }
            delay(ESP32_STREAM_INTERVAL_MS)
        }
    }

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

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.93f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "ESP32 BLE × 環境ヒートマップ",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${samples.size} 点 / 最新 #${latest?.sequence ?: "-"} / " +
                        "${sensor.label} ${latest?.let { formatEsp32SensorValue(it, sensor) } ?: "未受信"}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "受信 ${payloadFormat.label} / 履歴上限 ${ESP32_HISTORY_LIMIT} 点 / " +
                        "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                    modifier = Modifier.padding(top = 6.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (useOpenMobileMaps) "MapLibre に切り替え" else "Open Mobile Maps に切り替え",
                        fontSize = 11.sp,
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
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Esp32SensorType.entries.forEach { option ->
                        Esp32CompactButton(
                            label = option.label,
                            onClick = { sensor = option },
                            selected = sensor == option,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Esp32CompactButton(
                        label = if (streaming) "BLE 一時停止" else "疑似 BLE を再生",
                        onClick = { streaming = !streaming },
                    )
                    Esp32CompactButton(
                        label = "履歴をクリア",
                        onClick = {
                            samples = emptyList()
                            parseError = null
                        },
                        selected = false,
                    )
                    Esp32CompactButton(
                        label = when (payloadFormat) {
                            Esp32PayloadFormat.BINARY -> "JSON に切替"
                            Esp32PayloadFormat.JSON -> "バイナリに切替"
                        },
                        onClick = {
                            payloadFormat = when (payloadFormat) {
                                Esp32PayloadFormat.BINARY -> Esp32PayloadFormat.JSON
                                Esp32PayloadFormat.JSON -> Esp32PayloadFormat.BINARY
                            }
                        },
                        selected = false,
                    )
                    Esp32CompactButton(
                        label = "破損フレーム",
                        onClick = {
                            val result = parseEsp32Payload(byteArrayOf(0x00, 0x01, 0x02))
                            parseError = (result as? Esp32PacketParseResult.Rejected)?.reason
                        },
                        selected = false,
                    )
                }

                if (latest != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Esp32SensorReadout(
                            label = "温度",
                            value = formatEsp32SensorValue(latest, Esp32SensorType.TEMPERATURE),
                            highlighted = sensor == Esp32SensorType.TEMPERATURE,
                            modifier = Modifier.weight(1f),
                        )
                        Esp32SensorReadout(
                            label = "湿度",
                            value = formatEsp32SensorValue(latest, Esp32SensorType.HUMIDITY),
                            highlighted = sensor == Esp32SensorType.HUMIDITY,
                            modifier = Modifier.weight(1f),
                        )
                        Esp32SensorReadout(
                            label = "CO2",
                            value = formatEsp32SensorValue(latest, Esp32SensorType.CO2),
                            highlighted = sensor == Esp32SensorType.CO2,
                            modifier = Modifier.weight(1f),
                        )
                        Esp32SensorReadout(
                            label = "電池",
                            value = "${latest.batteryPercent} %",
                            highlighted = false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                parseError?.let { error ->
                    Text(
                        text = "受信エラー: $error",
                        modifier = Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("低", style = MaterialTheme.typography.labelSmall)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(8.dp)
                            .background(
                                brush = Brush.horizontalGradient(
                                    colors = esp32GradientOf(sensor).stops.map { Color(it.color) },
                                ),
                                shape = RoundedCornerShape(4.dp),
                            ),
                    )
                    Text("高", style = MaterialTheme.typography.labelSmall)
                }

                Text(
                    text = sensor.description,
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val frameBytes = remember(latest, payloadFormat) {
                    latest?.let {
                        when (payloadFormat) {
                            Esp32PayloadFormat.BINARY -> encodeEsp32Binary(it)
                            Esp32PayloadFormat.JSON -> encodeEsp32Json(it)
                        }
                    }
                }
                if (frameBytes != null) {
                    val frameText = when (payloadFormat) {
                        Esp32PayloadFormat.BINARY -> esp32PayloadHex(frameBytes)
                        Esp32PayloadFormat.JSON -> frameBytes.toString(Charsets.UTF_8)
                    }
                    Text(
                        text = "BLE Notify (${frameBytes.size} byte): $frameText",
                        modifier = Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
