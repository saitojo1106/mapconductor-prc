package com.example.mapconductorprc.demos

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.map.MapViewStateInterface
import com.mapconductor.core.marker.ImageIcon
import com.mapconductor.core.marker.MarkerState
import com.mapconductor.core.polyline.PolylineState
import com.mapconductor.maplibre.MapLibreDesign
import com.mapconductor.maplibre.MapLibreMapView
import com.mapconductor.maplibre.rememberMapLibreMapViewState
import com.mapconductor.openmobilemaps.OpenMobileMapsDesign
import com.mapconductor.openmobilemaps.OpenMobileMapsMapView
import com.mapconductor.openmobilemaps.rememberOpenMobileMapsMapViewState
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val STACK_CHAN_INITIAL_CAMERA = MapCameraPosition(
    position = STACK_CHAN_SIMULATION_START,
    zoom = 16.3,
)

private const val STACK_CHAN_FACE_SIZE_PX = 192
private const val STACK_CHAN_FOLLOW_DURATION_MS = 700L
private const val STACK_CHAN_SIMULATION_MIN_DELAY_MS = 120L
private val STACK_CHAN_BUTTON_PADDING = PaddingValues(horizontal = 6.dp, vertical = 8.dp)

private val STACK_CHAN_TRACK_COLOR = Color(0xFFFF7043)
private val STACK_CHAN_FACE_WHITE = Color.White

private val SAMPLE_PACKET =
    """{"lat":35.6850,"lng":139.7528,"heading":72.5,"mood":"happy","speech":"皇居まであとちょっと！","battery":78}"""

internal fun stackChanMoodColor(mood: StackChanMood): Color = when (mood) {
    StackChanMood.HAPPY -> Color(0xFFFFA000)
    StackChanMood.EXCITED -> Color(0xFFE91E63)
    StackChanMood.CALM -> Color(0xFF43A047)
    StackChanMood.SLEEPY -> Color(0xFF1E88E5)
    StackChanMood.TIRED -> Color(0xFF6D4C41)
    StackChanMood.SURPRISED -> Color(0xFFFDD835)
}

private fun stackChanBatteryColorArgb(batteryPercent: Int?): Int = when {
    batteryPercent == null -> android.graphics.Color.rgb(158, 158, 158)
    batteryPercent <= STACK_CHAN_LOW_BATTERY_PERCENT -> android.graphics.Color.rgb(229, 57, 53)
    batteryPercent <= 30 -> android.graphics.Color.rgb(251, 140, 0)
    else -> android.graphics.Color.rgb(67, 160, 71)
}

// 機嫌ごとに目・口・頬を描き分け、外周の色と進行方向の三角で状態を伝える。
// マーカーの回転 API は使わず、方位を Bitmap に焼き込むことで MapLibre / OMM 双方で同じ見た目にする。
internal fun createStackChanFaceBitmap(
    mood: StackChanMood,
    headingDegrees: Double,
    batteryPercent: Int?,
    sizePx: Int = STACK_CHAN_FACE_SIZE_PX,
): Bitmap {
    val size = sizePx.coerceAtLeast(64)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val unit = size.toFloat()
    val center = unit / 2f
    val faceRadius = unit * 0.355f
    val moodColor = stackChanMoodColor(mood).toArgb()
    val ink = android.graphics.Color.rgb(38, 50, 56)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // 進行方向の三角。0° = 北（画面上）を基準に時計回り。
    canvas.save()
    canvas.rotate(normalizeHeading(headingDegrees).toFloat(), center, center)
    val arrow = android.graphics.Path().apply {
        moveTo(center, unit * 0.015f)
        lineTo(center - unit * 0.065f, unit * 0.145f)
        lineTo(center + unit * 0.065f, unit * 0.145f)
        close()
    }
    paint.style = Paint.Style.FILL
    paint.color = ink
    canvas.drawPath(arrow, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = unit * 0.018f
    paint.color = android.graphics.Color.WHITE
    canvas.drawPath(arrow, paint)
    canvas.restore()

    paint.style = Paint.Style.FILL
    paint.color = android.graphics.Color.argb(50, 0, 0, 0)
    canvas.drawCircle(center, center + unit * 0.015f, faceRadius * 1.04f, paint)

    paint.color = STACK_CHAN_FACE_WHITE.toArgb()
    canvas.drawCircle(center, center, faceRadius, paint)

    paint.style = Paint.Style.STROKE
    paint.strokeWidth = unit * 0.055f
    paint.color = moodColor
    canvas.drawCircle(center, center, faceRadius, paint)

    val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        style = Paint.Style.FILL
        strokeCap = Paint.Cap.ROUND
        strokeWidth = unit * 0.034f
    }
    val eyeY = center - unit * 0.05f
    val eyeDx = unit * 0.13f

    fun drawClosedEyes() {
        eyePaint.style = Paint.Style.STROKE
        listOf(-eyeDx, eyeDx).forEach { dx ->
            canvas.drawArc(
                RectF(
                    center + dx - unit * 0.055f,
                    eyeY - unit * 0.035f,
                    center + dx + unit * 0.055f,
                    eyeY + unit * 0.045f,
                ),
                200f,
                140f,
                false,
                eyePaint,
            )
        }
    }

    fun drawOpenEyes(radius: Float, highlight: Boolean) {
        eyePaint.style = Paint.Style.FILL
        listOf(-eyeDx, eyeDx).forEach { dx ->
            canvas.drawCircle(center + dx, eyeY, radius, eyePaint)
            if (highlight) {
                val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    style = Paint.Style.FILL
                }
                canvas.drawCircle(center + dx + radius * 0.3f, eyeY - radius * 0.35f, radius * 0.3f, shine)
            }
        }
    }

    when (mood) {
        StackChanMood.HAPPY -> drawClosedEyes()
        StackChanMood.EXCITED -> drawOpenEyes(radius = unit * 0.058f, highlight = true)
        StackChanMood.CALM -> drawOpenEyes(radius = unit * 0.033f, highlight = false)
        StackChanMood.SLEEPY -> {
            eyePaint.style = Paint.Style.STROKE
            listOf(-eyeDx, eyeDx).forEach { dx ->
                canvas.drawLine(center + dx - unit * 0.05f, eyeY, center + dx + unit * 0.05f, eyeY, eyePaint)
            }
        }
        StackChanMood.TIRED -> {
            eyePaint.style = Paint.Style.STROKE
            listOf(-eyeDx, eyeDx).forEach { dx ->
                canvas.drawLine(
                    center + dx - unit * 0.05f,
                    eyeY - unit * 0.01f,
                    center + dx + unit * 0.05f,
                    eyeY + unit * 0.01f,
                    eyePaint,
                )
                canvas.drawCircle(center + dx, eyeY + unit * 0.035f, unit * 0.016f, eyePaint)
            }
        }
        StackChanMood.SURPRISED -> drawOpenEyes(radius = unit * 0.065f, highlight = true)
    }

    val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = unit * 0.03f
    }
    val mouthTop = center + unit * 0.085f
    when (mood) {
        StackChanMood.HAPPY, StackChanMood.CALM -> canvas.drawArc(
            RectF(
                center - unit * 0.15f,
                mouthTop - unit * 0.05f,
                center + unit * 0.15f,
                mouthTop + unit * 0.14f,
            ),
            15f,
            150f,
            false,
            mouthPaint,
        )
        StackChanMood.EXCITED -> {
            mouthPaint.style = Paint.Style.FILL
            canvas.drawOval(
                RectF(
                    center - unit * 0.09f,
                    mouthTop - unit * 0.02f,
                    center + unit * 0.09f,
                    mouthTop + unit * 0.13f,
                ),
                mouthPaint,
            )
        }
        StackChanMood.SLEEPY -> canvas.drawLine(
            center - unit * 0.05f,
            mouthTop + unit * 0.03f,
            center + unit * 0.05f,
            mouthTop + unit * 0.03f,
            mouthPaint,
        )
        StackChanMood.TIRED -> {
            val path = android.graphics.Path().apply {
                moveTo(center - unit * 0.09f, mouthTop + unit * 0.03f)
                quadTo(center - unit * 0.045f, mouthTop - unit * 0.01f, center, mouthTop + unit * 0.03f)
                quadTo(center + unit * 0.045f, mouthTop + unit * 0.07f, center + unit * 0.09f, mouthTop + unit * 0.03f)
            }
            canvas.drawPath(path, mouthPaint)
        }
        StackChanMood.SURPRISED -> canvas.drawCircle(center, mouthTop + unit * 0.04f, unit * 0.045f, mouthPaint)
    }

    if (mood == StackChanMood.HAPPY || mood == StackChanMood.EXCITED) {
        val cheek = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(90, 255, 82, 82)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(center - unit * 0.21f, center + unit * 0.075f, unit * 0.045f, cheek)
        canvas.drawCircle(center + unit * 0.21f, center + unit * 0.075f, unit * 0.045f, cheek)
    }

    if (mood == StackChanMood.SLEEPY) {
        val zPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = Typeface.DEFAULT_BOLD
            textSize = unit * 0.13f
        }
        canvas.drawText("z", center + unit * 0.20f, center - unit * 0.20f, zPaint)
        zPaint.textSize = unit * 0.09f
        canvas.drawText("z", center + unit * 0.27f, center - unit * 0.30f, zPaint)
    }

    // 電池残量は種類が多くても一瞬で読めるよう、顔の下に小さなバッテリー計を置く。
    val batteryWidth = unit * 0.20f
    val batteryHeight = unit * 0.055f
    val batteryLeft = center - batteryWidth / 2f
    val batteryTop = unit * 0.885f
    val batteryRect = RectF(batteryLeft, batteryTop, batteryLeft + batteryWidth, batteryTop + batteryHeight)
    paint.style = Paint.Style.FILL
    paint.color = android.graphics.Color.argb(190, 38, 50, 56)
    canvas.drawRoundRect(
        RectF(
            batteryRect.left - unit * 0.015f,
            batteryRect.top - unit * 0.015f,
            batteryRect.right + unit * 0.015f,
            batteryRect.bottom + unit * 0.015f,
        ),
        unit * 0.03f,
        unit * 0.03f,
        paint,
    )
    paint.color = stackChanBatteryColorArgb(batteryPercent)
    val ratio = ((batteryPercent ?: 0) / 100f).coerceIn(0f, 1f)
    if (ratio > 0f) {
        val inset = unit * 0.012f
        canvas.drawRoundRect(
            RectF(
                batteryRect.left + inset,
                batteryRect.top + inset,
                batteryRect.left + (batteryWidth - inset) * ratio,
                batteryRect.bottom - inset,
            ),
            unit * 0.018f,
            unit * 0.018f,
            paint,
        )
    }

    return bitmap
}

@Composable
private fun stackChanToggleColors(active: Boolean): ButtonColors =
    if (active) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

@Composable
fun StackChanWalkScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current

    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var transport by remember { mutableStateOf(StackChanTransport.BLE) }
    var walkState by remember { mutableStateOf(StackChanWalkState()) }
    var isPlaying by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1) }
    var followEnabled by remember { mutableStateOf(true) }
    var showBubble by remember { mutableStateOf(true) }
    var showPacketDialog by remember { mutableStateOf(false) }
    var packetText by remember { mutableStateOf(SAMPLE_PACKET) }
    var packetError by remember { mutableStateOf<String?>(null) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = STACK_CHAN_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = STACK_CHAN_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )
    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    fun faceIcon(
        mood: StackChanMood,
        headingDegrees: Double,
        batteryPercent: Int?,
    ): ImageIcon {
        val bitmap = createStackChanFaceBitmap(mood, headingDegrees, batteryPercent)
        return ImageIcon(
            BitmapDrawable(context.resources, bitmap),
            iconSize = 64.dp,
            anchor = Offset(0.5f, 0.5f),
            infoAnchor = Offset(0.5f, 0f),
        )
    }

    val markerState = remember {
        MarkerState(
            position = STACK_CHAN_SIMULATION_START,
            id = "stackchan-walk",
            icon = faceIcon(StackChanMood.CALM, 315.0, null),
            zIndex = 10,
            onClick = { showBubble = !showBubble },
        )
    }

    val trackState = remember {
        PolylineState(
            points = listOf(STACK_CHAN_SIMULATION_START),
            id = "stackchan-walk-track",
            strokeColor = STACK_CHAN_TRACK_COLOR,
            strokeWidth = 5.dp,
            geodesic = false,
            clickable = false,
            zIndex = 1,
        )
    }

    fun resetWalk() {
        isPlaying = false
        walkState = StackChanWalkState()
        markerState.position = STACK_CHAN_SIMULATION_START
        markerState.icon = faceIcon(StackChanMood.CALM, 315.0, null)
        trackState.points = listOf(STACK_CHAN_SIMULATION_START)
        activeState.moveCameraTo(STACK_CHAN_INITIAL_CAMERA, durationMillis = 400L)
    }

    LaunchedEffect(isPlaying, speed) {
        if (!isPlaying) return@LaunchedEffect
        while (true) {
            walkState = advanceSimulation(walkState)
            delay((STACK_CHAN_SIMULATION_INTERVAL_MS / speed).coerceAtLeast(STACK_CHAN_SIMULATION_MIN_DELAY_MS))
        }
    }

    LaunchedEffect(walkState.telemetry, walkState.track, walkState.displayedHeading) {
        val telemetry = walkState.telemetry ?: return@LaunchedEffect
        markerState.position = telemetry.position
        markerState.icon = faceIcon(
            mood = telemetry.mood,
            headingDegrees = walkState.displayedHeading,
            batteryPercent = telemetry.batteryPercent,
        )
        trackState.points = walkState.track.ifEmpty { listOf(telemetry.position) }
    }

    LaunchedEffect(walkState.telemetry, followEnabled) {
        if (!followEnabled) return@LaunchedEffect
        val telemetry = walkState.telemetry ?: return@LaunchedEffect
        activeState.moveCameraTo(
            followCameraTarget(activeState.cameraPosition, telemetry.position),
            durationMillis = STACK_CHAN_FOLLOW_DURATION_MS,
        )
    }

    // 切り替え先に、いま見ていたカメラ位置を引き継ぐ
    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    val telemetry = walkState.telemetry
    val moodColor = stackChanMoodColor(telemetry?.mood ?: StackChanMood.CALM)

    val mapContent: @Composable MapViewScope.() -> Unit = {
        if (walkState.track.size >= 2) {
            Polyline(trackState)
        }
        Marker(markerState)
        if (showBubble && telemetry != null) {
            InfoBubble(
                marker = markerState,
                bubbleColor = Color.White,
                borderColor = moodColor,
                borderWidth = 2.dp,
                contentPadding = 12.dp,
                cornerRadius = 16.dp,
                tailSize = 10.dp,
            ) {
                Column(modifier = Modifier.width(230.dp)) {
                    Text(
                        text = stackChanSpeech(telemetry),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF212121),
                    )
                    Text(
                        text = "${telemetry.mood.emoji} ${telemetry.mood.label} / " +
                            "電池 ${stackChanBatteryLabel(telemetry.batteryPercent)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF424242),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = "方位 ${telemetry.headingDegrees.roundToInt()}° / " +
                            formatStackChanCoordinate(telemetry),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF757575),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        text = "受信 ${walkState.acceptedPackets} 件 / ${formatStackChanDistance(walkState.distanceMeters)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF757575),
                    )
                }
            }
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
                .padding(8.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.93f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "ｽﾀｯｸﾁｬﾝ おさんぽ",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "${telemetry?.mood?.emoji ?: "🐣"} ${telemetry?.mood?.label ?: "待機中"}",
                        style = MaterialTheme.typography.titleSmall,
                        color = moodColor,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"}" +
                        " / 受信: ${transport.label}（未接続）" +
                        " / パケット ${walkState.acceptedPackets}件" +
                        if (walkState.rejectedPackets > 0) "（破棄 ${walkState.rejectedPackets}件）" else "",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    text = telemetry?.let {
                        "現在地 ${formatStackChanCoordinate(it)} / 方位 ${it.headingDegrees.roundToInt()}°" +
                            " / 電池 ${stackChanBatteryLabel(it.batteryPercent)}" +
                            " / 軌跡 ${walkState.track.size}点 ${formatStackChanDistance(walkState.distanceMeters)}"
                    } ?: "シミュレーション再生か JSON 受信で開始します",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (walkState.lastWarnings.isNotEmpty()) {
                    Text(
                        text = "⚠ ${walkState.lastWarnings.joinToString(" / ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFEF6C00),
                    )
                }
                if (walkState.lastRejection != null) {
                    Text(
                        text = "✕ ${walkState.lastRejection}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        modifier = Modifier.weight(1.2f),
                        contentPadding = STACK_CHAN_BUTTON_PADDING,
                    ) {
                        Text(
                            if (useOpenMobileMaps) "MapLibre" else "OMM",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    StackChanTransport.entries.forEach { entry ->
                        Button(
                            onClick = { transport = entry },
                            modifier = Modifier.weight(0.9f),
                            colors = stackChanToggleColors(transport == entry),
                            contentPadding = STACK_CHAN_BUTTON_PADDING,
                        ) {
                            Text(
                                if (entry == StackChanTransport.WEB_SOCKET) "WS" else entry.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            packetError = null
                            showPacketDialog = true
                            isPlaying = false
                        },
                        modifier = Modifier.weight(1.4f),
                        contentPadding = STACK_CHAN_BUTTON_PADDING,
                    ) {
                        Text(
                            "JSON 受信",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = transport.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.93f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = "おさんぽ: ${if (isPlaying) "再生中 ×$speed" else "停止中"}" +
                        " / 追従 ${if (followEnabled) "ON" else "OFF"}" +
                        " / 吹き出し ${if (showBubble) "ON" else "OFF"}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { isPlaying = !isPlaying },
                        modifier = Modifier.weight(1.4f),
                        contentPadding = STACK_CHAN_BUTTON_PADDING,
                    ) {
                        Text(
                            if (isPlaying) "一時停止" else "おさんぽ再生",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            isPlaying = false
                            walkState = advanceSimulation(walkState)
                        },
                        modifier = Modifier.weight(1f),
                        colors = stackChanToggleColors(false),
                        contentPadding = STACK_CHAN_BUTTON_PADDING,
                    ) {
                        Text(
                            "1ステップ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { resetWalk() },
                        modifier = Modifier.weight(1f),
                        colors = stackChanToggleColors(false),
                        contentPadding = STACK_CHAN_BUTTON_PADDING,
                    ) {
                        Text(
                            "リセット",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { followEnabled = !followEnabled },
                        modifier = Modifier.weight(1f),
                        colors = stackChanToggleColors(followEnabled),
                        contentPadding = STACK_CHAN_BUTTON_PADDING,
                    ) {
                        Text(
                            "追従",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { showBubble = !showBubble },
                        modifier = Modifier.weight(1.4f),
                        colors = stackChanToggleColors(showBubble),
                        contentPadding = STACK_CHAN_BUTTON_PADDING,
                    ) {
                        Text(
                            "吹き出し",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    listOf(1, 2, 4).forEach { value ->
                        Button(
                            onClick = { speed = value },
                            modifier = Modifier.weight(0.6f),
                            colors = stackChanToggleColors(speed == value),
                            contentPadding = STACK_CHAN_BUTTON_PADDING,
                        ) {
                            Text(
                                "×$value",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    text = if (walkState.telemetry == null) {
                        "実機なしで試せます。再生すると東京駅→皇居の周回路を歩き、顔・吹き出し・軌跡が更新されます"
                    } else {
                        "マーカーをタップすると吹き出しを開閉できます（受信は同じパケットを JSON で貼り付けても可）"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }

    if (showPacketDialog) {
        AlertDialog(
            onDismissRequest = { showPacketDialog = false },
            title = { Text("テレメトリ JSON を受信") },
            text = {
                Column {
                    Text(
                        "ファームウェアが送る 1 行 JSON をそのまま貼り付けてください。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = packetText,
                        onValueChange = {
                            packetText = it
                            packetError = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        minLines = 4,
                        maxLines = 8,
                        label = { Text("packet") },
                        textStyle = MaterialTheme.typography.bodySmall,
                    )
                    packetError?.let { error ->
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    TextButton(onClick = {
                        packetText = SAMPLE_PACKET
                        packetError = null
                    }) {
                        Text("サンプルを入れる")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when (val result = parseStackChanPacket(packetText)) {
                        is StackChanPacketResult.Accepted -> {
                            walkState = walkState.receive(result)
                            isPlaying = false
                            showPacketDialog = false
                        }
                        is StackChanPacketResult.Rejected -> packetError = result.reason
                    }
                }) {
                    Text("受信して反映")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPacketDialog = false }) {
                    Text("閉じる")
                }
            },
        )
    }
}
