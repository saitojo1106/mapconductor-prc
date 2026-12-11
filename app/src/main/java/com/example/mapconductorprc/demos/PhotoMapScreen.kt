package com.example.mapconductorprc.demos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mapconductor.compose.MapViewScope
import com.mapconductor.compose.info.InfoBubble
import com.mapconductor.compose.marker.Marker
import com.mapconductor.compose.polyline.Polyline
import com.mapconductor.core.features.GeoPoint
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

private val PHOTO_INITIAL_CAMERA = MapCameraPosition(
    position = GeoPoint(35.6720, 139.7480),
    zoom = 11.3,
)

private const val PHOTO_FIT_PADDING_PX = 120
private const val PHOTO_THUMBNAIL_SIZE_PX = 160

private val TIMELINE_COLOR = Color(0xFF00838F)

private val DEVICE_PHOTO_PALETTE: List<Long> = listOf(
    0xFFE60012,
    0xFFFF6D00,
    0xFF2E7D32,
    0xFF1565C0,
    0xFF6A1B9A,
    0xFF00838F,
)

private class PhotoMarkerEntry(
    val photo: PhotoSpot,
    val timelineIndex: Int,
    val markerState: MarkerState,
    val thumbnailBitmap: Bitmap,
)

private class LoadedDevicePhoto(
    val spot: PhotoSpot,
    val thumbnailBitmap: Bitmap?,
)

// 端末写真 (Uri) から Exif の GPS / 撮影日時 / カメラ情報を読み、PhotoSpot へ変換する。
// GPS が無い写真は null（フォトマップへ載せられない）を返す。
private fun readPhotoSpotFromExif(exif: ExifInterface, id: String): PhotoSpot? {
    val latitudeValue = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE)
    val latitudeRef = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF)
    val longitudeValue = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE)
    val longitudeRef = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF)
    val position = geoPointFromExifGps(latitudeValue, latitudeRef, longitudeValue, longitudeRef)
        ?: return null

    val dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
    val capturedAt = parseExifDateTimeToEpochMillis(dateTime) ?: 0L

    val rawDescription = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
    val title = rawDescription?.take(40) ?: "端末の写真"
    val cameraModel = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.takeIf { it.isNotEmpty() }
    val colorArgb = DEVICE_PHOTO_PALETTE[Math.floorMod(id.hashCode(), DEVICE_PHOTO_PALETTE.size)]

    return PhotoSpot(
        id = id,
        title = title,
        placeLabel = "端末の写真",
        capturedAtEpochMillis = capturedAt,
        position = position,
        latitudeDms = latitudeValue.orEmpty(),
        latitudeRef = latitudeRef.orEmpty(),
        longitudeDms = longitudeValue.orEmpty(),
        longitudeRef = longitudeRef.orEmpty(),
        colorArgb = colorArgb,
        note = "Exif GPS から読み込み（端末内でのみ処理）",
        sourceLabel = "端末の写真",
        cameraModel = cameraModel,
    )
}

// 写真を選んだときに使う実画像サムネイルを、メモリに収まる縮尺で読み込む。
private fun decodePhotoThumbnail(context: Context, uri: Uri): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= 320 && bounds.outHeight / (sampleSize * 2) >= 320) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    } catch (_: Exception) {
        null
    }
}

// サムネイル風マーカー用の Bitmap を生成する。実写真があれば中央を切り取って白枠に載せ、
// 無ければカラーの「疑似サムネイル」（太陽＋丘＋タイムライン番号）を描く（エミュレータ即確認用）。
private fun createPhotoThumbnailBitmap(
    photo: PhotoSpot,
    timelineNumber: Int,
    sourceBitmap: Bitmap?,
): Bitmap {
    val size = PHOTO_THUMBNAIL_SIZE_PX
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val accent = photo.colorArgb.toInt()

    val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), backgroundPaint)

    val cornerRadius = 28f
    val innerInset = 10f
    val innerRect = RectF(innerInset, innerInset, size - innerInset, size - innerInset)
    val clipPath = Path().apply { addRoundRect(innerRect, cornerRadius, cornerRadius, Path.Direction.CW) }

    canvas.save()
    canvas.clipPath(clipPath)
    if (sourceBitmap != null) {
        // 中央を正方形に切り取って引き伸ばさずに敷く（寄り・引きの歪みを避ける）。
        val side = minOf(sourceBitmap.width, sourceBitmap.height)
        val left = (sourceBitmap.width - side) / 2
        val top = (sourceBitmap.height - side) / 2
        val srcRect = android.graphics.Rect(left, top, left + side, top + side)
        canvas.drawBitmap(sourceBitmap, srcRect, innerRect, Paint(Paint.ANTI_ALIAS_FLAG))
    } else {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRect(innerRect, fillPaint)

        val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(110, 255, 255, 255)
        }
        canvas.drawCircle(size * 0.72f, size * 0.30f, size * 0.13f, sunPaint)

        val hillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(90, 0, 0, 0)
        }
        val hillPath = Path().apply {
            moveTo(innerRect.left, innerRect.bottom)
            lineTo(innerRect.left, size * 0.66f)
            quadTo(size * 0.38f, size * 0.44f, size * 0.62f, size * 0.64f)
            quadTo(size * 0.82f, size * 0.80f, innerRect.right, size * 0.72f)
            lineTo(innerRect.right, innerRect.bottom)
            close()
        }
        canvas.drawPath(hillPath, hillPaint)

        val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
            textSize = size * 0.30f
        }
        val numberText = timelineNumber.toString()
        val shadowPaint = Paint(numberPaint).apply {
            color = android.graphics.Color.argb(120, 0, 0, 0)
        }
        canvas.drawText(numberText, innerInset + 10f, size - innerInset - 12f, shadowPaint)
        canvas.drawText(numberText, innerInset + 8f, size - innerInset - 14f, numberPaint)
    }
    canvas.restore()

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    canvas.drawRoundRect(innerRect, cornerRadius, cornerRadius, borderPaint)
    return bitmap
}

@Composable
private fun photoToggleColors(selected: Boolean) = if (selected) {
    ButtonDefaults.buttonColors()
} else {
    ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun PhotoMapScreen(modifier: Modifier = Modifier) {
    var useOpenMobileMaps by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf(SAMPLE_PHOTOS) }
    var deviceThumbnails by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    val selectedPhotoState = remember { mutableStateOf<String?>(null) }
    var selectedPhotoId by selectedPhotoState
    var showTimeline by remember { mutableStateOf(true) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val sortedPhotos = remember(photos) { sortPhotosByCapturedAt(photos) }
    val timelineDistance = remember(sortedPhotos) { timelineDistanceMeters(sortedPhotos) }

    val mapLibreState = rememberMapLibreMapViewState(
        cameraPosition = PHOTO_INITIAL_CAMERA,
        mapDesign = MapLibreDesign.OsmBrightJa,
    )
    val openMobileMapsState = rememberOpenMobileMapsMapViewState(
        cameraPosition = PHOTO_INITIAL_CAMERA,
        mapDesign = OpenMobileMapsDesign.OpenStreetMapJapan,
    )
    val activeState: MapViewStateInterface<*> =
        if (useOpenMobileMaps) openMobileMapsState else mapLibreState

    fun moveToPhoto(photo: PhotoSpot) {
        activeState.moveCameraTo(
            MapCameraPosition(position = photo.position, zoom = 16.0),
            durationMillis = 800L,
        )
    }

    fun fitAllPhotos() {
        val bounds = photoBounds(sortedPhotos) ?: return
        activeState.fitBounds(bounds, PHOTO_FIT_PADDING_PX)
    }

    fun selectPhoto(id: String, moveCamera: Boolean) {
        val next = toggleSelectedPhoto(selectedPhotoId, id)
        selectedPhotoId = next
        if (next != null && moveCamera) {
            sortedPhotos.firstOrNull { it.id == next }?.let { moveToPhoto(it) }
        }
    }

    fun goToAdjacent(offset: Int) {
        val currentId = selectedPhotoId ?: sortedPhotos.firstOrNull()?.id ?: return
        val nextId = adjacentPhotoId(sortedPhotos, currentId, offset) ?: return
        selectedPhotoId = nextId
        sortedPhotos.firstOrNull { it.id == nextId }?.let { moveToPhoto(it) }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val loaded = mutableListOf<LoadedDevicePhoto>()
        var skipped = 0
        uris.forEachIndexed { index, uri ->
            try {
                val exif = context.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
                val id = "device-$index-${uri.lastPathSegment ?: "photo"}"
                val spot = if (exif != null) readPhotoSpotFromExif(exif, id) else null
                if (spot == null) {
                    skipped += 1
                } else {
                    loaded += LoadedDevicePhoto(spot, decodePhotoThumbnail(context, uri))
                }
            } catch (_: Exception) {
                skipped += 1
            }
        }
        if (loaded.isEmpty()) {
            statusMessage = "Exif GPS のある写真が見つかりませんでした（$skipped 件を除外）"
        } else {
            photos = loaded.map { it.spot }
            deviceThumbnails = loaded.mapNotNull { entry ->
                entry.thumbnailBitmap?.let { entry.spot.id to it }
            }.toMap()
            selectedPhotoId = null
            statusMessage = "端末の写真 ${loaded.size} 件を表示" +
                if (skipped > 0) "（GPSなし $skipped 件を除外）" else ""
        }
    }

    val entries = remember(sortedPhotos, deviceThumbnails) {
        sortedPhotos.mapIndexed { index, photo ->
            val thumbnail = createPhotoThumbnailBitmap(
                photo = photo,
                timelineNumber = index + 1,
                sourceBitmap = deviceThumbnails[photo.id],
            )
            val drawable = BitmapDrawable(context.resources, thumbnail)
            PhotoMarkerEntry(
                photo = photo,
                timelineIndex = index + 1,
                markerState = MarkerState(
                    position = photo.position,
                    id = photo.id,
                    icon = ImageIcon(
                        drawable,
                        iconSize = 54.dp,
                        anchor = Offset(0.5f, 1.0f),
                        infoAnchor = Offset(0.5f, 0f),
                    ),
                    zIndex = index,
                    onClick = { clicked ->
                        selectedPhotoState.value = toggleSelectedPhoto(selectedPhotoState.value, clicked.id)
                    },
                ),
                thumbnailBitmap = thumbnail,
            )
        }
    }

    val timelineState = remember(sortedPhotos) {
        PolylineState(
            points = timelinePoints(sortedPhotos),
            id = "photo-timeline",
            strokeColor = TIMELINE_COLOR,
            strokeWidth = 5.dp,
            geodesic = true,
            clickable = false,
            zIndex = 1,
        )
    }

    val selectedEntry = entries.firstOrNull { it.photo.id == selectedPhotoId }

    val mapContent: @Composable MapViewScope.() -> Unit = {
        if (showTimeline && sortedPhotos.size >= 2) {
            Polyline(timelineState)
        }
        entries.forEach { entry -> Marker(entry.markerState) }

        if (selectedEntry != null) {
            val entry = selectedEntry
            val accent = Color(entry.photo.colorArgb)
            InfoBubble(
                marker = entry.markerState,
                bubbleColor = Color.White,
                borderColor = accent,
                borderWidth = 2.dp,
                contentPadding = 12.dp,
                cornerRadius = 16.dp,
                tailSize = 12.dp,
            ) {
                PhotoCardContent(
                    entry = entry,
                    onClose = { selectedPhotoId = null },
                    onMoveHere = { moveToPhoto(entry.photo) },
                    onPrevious = { goToAdjacent(-1) },
                    onNext = { goToAdjacent(1) },
                )
            }
        }
    }

    LaunchedEffect(useOpenMobileMaps) {
        if (useOpenMobileMaps) {
            openMobileMapsState.moveCameraTo(mapLibreState.cameraPosition)
        } else {
            mapLibreState.moveCameraTo(openMobileMapsState.cameraPosition)
        }
    }

    Box(modifier = modifier) {
        if (useOpenMobileMaps) {
            OpenMobileMapsMapView(
                modifier = Modifier.fillMaxSize(),
                state = openMobileMapsState,
                onMapClick = { selectedPhotoId = null },
                content = mapContent,
            )
        } else {
            MapLibreMapView(
                modifier = Modifier.fillMaxSize(),
                state = mapLibreState,
                onMapClick = { selectedPhotoId = null },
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
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "フォトマップ（${sortedPhotos.size}件） / " +
                        "移動距離 ${formatMeasureDistance(timelineDistance)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "プロバイダ: ${if (useOpenMobileMaps) "Open Mobile Maps" else "MapLibre"} / " +
                        "タイムライン線: ${if (showTimeline) "ON" else "OFF"}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { useOpenMobileMaps = !useOpenMobileMaps },
                        modifier = Modifier.weight(1f),
                        contentPadding = PHOTO_BUTTON_PADDING,
                    ) {
                        Text(
                            if (useOpenMobileMaps) "MapLibre へ" else "OMM へ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { fitAllPhotos() },
                        enabled = sortedPhotos.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        contentPadding = PHOTO_BUTTON_PADDING,
                    ) {
                        Text(
                            "全体を表示",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                statusMessage?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    "サムネイルをタップで写真カード表示。下の番号は撮影タイムライン順です",
                    style = MaterialTheme.typography.bodySmall,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    entries.forEach { entry ->
                        Button(
                            onClick = { selectPhoto(entry.photo.id, moveCamera = true) },
                            colors = photoToggleColors(selectedPhotoId == entry.photo.id),
                        ) {
                            Text(
                                "${entry.timelineIndex}. ${entry.photo.placeLabel}",
                                style = MaterialTheme.typography.labelMedium,
                            )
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
                        onClick = { showTimeline = !showTimeline },
                        modifier = Modifier.weight(1f),
                        colors = photoToggleColors(showTimeline),
                        contentPadding = PHOTO_BUTTON_PADDING,
                    ) {
                        Text(
                            if (showTimeline) "移動線 ON" else "移動線 OFF",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { photoPickerLauncher.launch("image/*") },
                        modifier = Modifier.weight(1f),
                        contentPadding = PHOTO_BUTTON_PADDING,
                    ) {
                        Text(
                            "写真を選ぶ",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = {
                            photos = SAMPLE_PHOTOS
                            deviceThumbnails = emptyMap()
                            selectedPhotoId = null
                            statusMessage = "サンプル写真を表示中"
                        },
                        modifier = Modifier.weight(1.4f),
                        contentPadding = PHOTO_BUTTON_PADDING,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(
                            "サンプルに戻す",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    "位置情報は端末内でのみ処理します。共有するときは Exif の位置情報を落としてください",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun PhotoCardContent(
    entry: PhotoMarkerEntry,
    onClose: () -> Unit,
    onMoveHere: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val photo = entry.photo
    val accent = Color(photo.colorArgb)
    val imageBitmap = remember(entry.thumbnailBitmap) { entry.thumbnailBitmap.asImageBitmap() }
    val capturedAtText = if (photo.capturedAtEpochMillis > 0L) {
        formatPhotoDateTime(photo.capturedAtEpochMillis)
    } else {
        "撮影日時不明"
    }

    Column(modifier = Modifier.width(240.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .clip(RoundedCornerShape(10.dp)),
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = photo.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = accent,
                modifier = Modifier.padding(8.dp),
            ) {
                Text(
                    "${entry.timelineIndex} / ${photo.sourceLabel}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        Text(
            photo.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF212121),
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            photo.placeLabel,
            style = MaterialTheme.typography.labelLarge,
            color = accent,
        )
        Text(
            capturedAtText,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF424242),
            modifier = Modifier.padding(top = 2.dp),
        )
        Text(
            photo.note,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF424242),
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            formatDecimalCoordinate(photo.position),
            style = MaterialTheme.typography.labelSmall,
            color = Color.Gray,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            "緯度 ${photo.latitudeDms} ${photo.latitudeRef} / 経度 ${photo.longitudeDms} ${photo.longitudeRef}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.Gray,
        )
        photo.cameraModel?.let { model ->
            Text(
                "カメラ: $model",
                style = MaterialTheme.typography.labelSmall,
                color = Color.Gray,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(
                onClick = onPrevious,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text("前へ", style = MaterialTheme.typography.labelMedium)
            }
            Button(
                onClick = onNext,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text("次へ", style = MaterialTheme.typography.labelMedium)
            }
            Button(
                onClick = onMoveHere,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = Color.White,
                ),
            ) {
                Text("ここへ移動", style = MaterialTheme.typography.labelMedium)
            }
            TextButton(
                onClick = onClose,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text("閉じる", style = MaterialTheme.typography.labelMedium, color = Color.Gray)
            }
        }
    }
}

private val PHOTO_BUTTON_PADDING = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
