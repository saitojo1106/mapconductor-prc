package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoRectBounds
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

// 写真フォトマップ画面の純粋ロジック。Compose / Android API (ExifInterface 等) に依存させず、
// JVM テストで検証できるよう DMS パース・タイムライン並び替え・サンプル写真をここに寄せる。
// 端末写真の Exif 読み取り自体は PhotoMapScreen.kt 側で行い、文字列をここへ渡す。

internal data class PhotoSpot(
    val id: String,
    val title: String,
    val placeLabel: String,
    val capturedAtEpochMillis: Long,
    val position: GeoPoint,
    // 元の Exif 文字列（有理数カンマ区切り）と参照文字をそのまま保持する（表示・再パース用）。
    val latitudeDms: String,
    val latitudeRef: String,
    val longitudeDms: String,
    val longitudeRef: String,
    // Compose Color への変換は画面側で行うため、ARGB を Long で持つ。
    val colorArgb: Long,
    val note: String,
    val sourceLabel: String,
    val cameraModel: String? = null,
)

// DMS（度・分・秒＋参照文字 N/S/E/W）→ 十進度。範囲外・参照不正・NaN は null。
internal fun dmsToDecimalDegrees(
    degrees: Double,
    minutes: Double,
    seconds: Double,
    reference: String,
): Double? {
    val ref = reference.trim().uppercase(Locale.US)
    if (ref.length != 1 || ref[0] !in "NSEW") return null
    if (!degrees.isFinite() || !minutes.isFinite() || !seconds.isFinite()) return null
    if (degrees < 0.0 || minutes < 0.0 || seconds < 0.0) return null
    if (minutes >= 60.0 || seconds >= 60.0) return null
    val maxDegrees = if (ref == "N" || ref == "S") 90.0 else 180.0
    if (degrees > maxDegrees) return null
    // 度が上限ちょうどの場合も、分・秒が付いたら上限を超えるので弾く。
    if (degrees == maxDegrees && (minutes > 0.0 || seconds > 0.0)) return null
    val decimal = degrees + minutes / 60.0 + seconds / 3600.0
    if (decimal > maxDegrees) return null
    return if (ref == "S" || ref == "W") -decimal else decimal
}

private fun parseRationalToken(token: String): Double? {
    val trimmed = token.trim()
    if (trimmed.isEmpty()) return null
    if (!trimmed.contains('/')) return trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }
    val parts = trimmed.split('/')
    if (parts.size != 2) return null
    val numerator = parts[0].toDoubleOrNull() ?: return null
    val denominator = parts[1].toDoubleOrNull() ?: return null
    if (!numerator.isFinite() || !denominator.isFinite() || denominator == 0.0) return null
    return numerator / denominator
}

// Exif の GPS 座標文字列を数値列へ分解する。
// 対応形: "35/1,40/1,5232/100" / "35/1 40/1 5232/100" / "35,40,52.32" / "35°40′52.32″N"
private fun tokenizeExifCoordinate(value: String): List<Double>? {
    val normalized = value
        .replace('°', ',')
        .replace('′', ',')
        .replace('″', ',')
        .replace('\'', ',')
        .replace('"', ',')
        .trim()
        .trimEnd('N', 'S', 'E', 'W', 'n', 's', 'e', 'w')
        .trim()
    if (normalized.isEmpty()) return null
    val tokens = normalized.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return null
    val numbers = tokens.map { parseRationalToken(it) ?: return null }
    return numbers
}

private fun parseCoordinate(
    value: String?,
    reference: String?,
    positiveRef: Char,
    negativeRef: Char,
): Double? {
    if (value.isNullOrBlank() || reference.isNullOrBlank()) return null
    val ref = reference.trim().uppercase(Locale.US)
    if (ref.length != 1 || (ref[0] != positiveRef && ref[0] != negativeRef)) return null
    val numbers = tokenizeExifCoordinate(value) ?: return null
    // 1要素だけなら十進度とみなす（"35.6812" 形式）。
    if (numbers.size == 1) {
        if (!numbers[0].isFinite()) return null
        val decimal = abs(numbers[0])
        val maxDegrees = if (positiveRef == 'N') 90.0 else 180.0
        if (decimal > maxDegrees) return null
        return if (ref[0] == negativeRef) -decimal else decimal
    }
    if (numbers.size != 3) return null
    return dmsToDecimalDegrees(numbers[0], numbers[1], numbers[2], ref)
}

internal fun parseLatitudeDms(value: String?, reference: String?): Double? =
    parseCoordinate(value, reference, positiveRef = 'N', negativeRef = 'S')

internal fun parseLongitudeDms(value: String?, reference: String?): Double? =
    parseCoordinate(value, reference, positiveRef = 'E', negativeRef = 'W')

// 緯度・経度の Exif 文字列（値＋参照）から GeoPoint を作る。1つでも欠けていれば null。
internal fun geoPointFromExifGps(
    latitudeValue: String?,
    latitudeRef: String?,
    longitudeValue: String?,
    longitudeRef: String?,
): GeoPoint? {
    val latitude = parseLatitudeDms(latitudeValue, latitudeRef) ?: return null
    val longitude = parseLongitudeDms(longitudeValue, longitudeRef) ?: return null
    return GeoPoint(latitude, longitude)
}

// 十進度 → "35°40′52.32″N" 形式。秒は小数2桁に丸め、末尾ゼロを落とす（繰り上がり処理付き）。
internal fun formatDms(decimalDegrees: Double, isLatitude: Boolean): String {
    val ref = when {
        isLatitude -> if (decimalDegrees < 0) "S" else "N"
        else -> if (decimalDegrees < 0) "W" else "E"
    }
    var remaining = abs(decimalDegrees)
    var degrees = floor(remaining).toInt()
    remaining = (remaining - degrees) * 60.0
    var minutes = floor(remaining).toInt()
    var seconds = (remaining - minutes) * 60.0
    // 秒を 2 桁に丸めて繰り上がりを伝播させる（59.999 → 次の位）。
    seconds = kotlin.math.round(seconds * 100.0) / 100.0
    if (seconds >= 60.0) {
        seconds = 0.0
        minutes += 1
    }
    if (minutes >= 60) {
        minutes = 0
        degrees += 1
    }
    val secondsText = if (seconds == floor(seconds)) {
        seconds.toInt().toString()
    } else {
        String.format(Locale.US, "%.2f", seconds).trimEnd('0').trimEnd('.')
    }
    return "$degrees°$minutes′$secondsText″$ref"
}

internal fun formatDecimalCoordinate(point: GeoPoint): String =
    String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude)

// Exif の撮影日時 "yyyy:MM:dd HH:mm:ss" → epoch ミリ秒。解釈できなければ null。
internal fun parseExifDateTimeToEpochMillis(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    val formats = listOf("yyyy:MM:dd HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy:MM:dd HH:mm")
    for (pattern in formats) {
        val format = SimpleDateFormat(pattern, Locale.US)
        format.isLenient = false
        try {
            val parsed = format.parse(value.trim())
            if (parsed != null) return parsed.time
        } catch (_: Exception) {
            // 次の形式を試す
        }
    }
    return null
}

internal fun formatPhotoDateTime(epochMillis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(epochMillis)

// 撮影日時順（同刻は id 順で安定化）に並べる。
internal fun sortPhotosByCapturedAt(photos: List<PhotoSpot>): List<PhotoSpot> =
    photos.sortedWith(compareBy<PhotoSpot>({ it.capturedAtEpochMillis }, { it.id }))

// タイムライン線用の座標列。入力順に依存せず、必ず撮影日時順。
internal fun timelinePoints(photos: List<PhotoSpot>): List<GeoPoint> =
    sortPhotosByCapturedAt(photos).map { it.position }

// タイムラインの総移動距離（MeasureTool と同じ球面距離を再利用する）。
internal fun timelineDistanceMeters(photos: List<PhotoSpot>): Double =
    timelinePoints(photos).zipWithNext { from, to -> measureDistanceMeters(from, to) }.sum()

// 全写真を含む矩形。空なら null。
internal fun photoBounds(photos: List<PhotoSpot>): GeoRectBounds? {
    if (photos.isEmpty()) return null
    val bounds = GeoRectBounds()
    photos.forEach { bounds.extend(it.position) }
    return bounds
}

// 同じ写真の再タップで閉じるトグル選択。
internal fun toggleSelectedPhoto(selectedId: String?, tappedId: String): String? =
    if (selectedId == tappedId) null else tappedId

// タイムライン順で前／次へ移動する（端では循環）。対象がいなければ null。
internal fun adjacentPhotoId(photos: List<PhotoSpot>, currentId: String, offset: Int): String? {
    if (photos.isEmpty()) return null
    val sorted = sortPhotosByCapturedAt(photos)
    val index = sorted.indexOfFirst { it.id == currentId }
    if (index < 0) return null
    if (offset == 0) return currentId
    val nextIndex = ((index + offset) % sorted.size + sorted.size) % sorted.size
    return sorted[nextIndex].id
}

// サンプル写真。定義順はあえてタイムライン順にしていない（並び替えの確認を兼ねる）。
// 座標は Exif 形式の有理数文字列から同じパーサで復元する（画面の初期表示＝パーサの実証になる）。
internal val SAMPLE_PHOTOS: List<PhotoSpot> = listOf(
    samplePhoto(
        id = "shibuya",
        title = "渋谷スクランブル交差点",
        placeLabel = "渋谷",
        capturedAt = "2026:05:03 18:20:00",
        latitudeDms = "35/1,39/1,342/10",
        latitudeRef = "N",
        longitudeDms = "139/1,42/1,18/10",
        longitudeRef = "E",
        colorArgb = 0xFF6A1B9A,
        note = "交差点の人流と夕景。1日の締めくくり",
    ),
    samplePhoto(
        id = "tokyo-station",
        title = "東京駅・丸の内駅舎",
        placeLabel = "東京駅",
        capturedAt = "2026:05:03 09:12:00",
        latitudeDms = "35/1,40/1,5232/100",
        latitudeRef = "N",
        longitudeDms = "139/1,46/1,156/100",
        longitudeRef = "E",
        colorArgb = 0xFFE60012,
        note = "朝いちばんの丸の内側。赤レンガ駅舎",
    ),
    samplePhoto(
        id = "odaiba",
        title = "お台場・アクアシティ",
        placeLabel = "お台場",
        capturedAt = "2026:05:03 14:30:00",
        latitudeDms = "35/1,37/1,4692/100",
        latitudeRef = "N",
        longitudeDms = "139/1,46/1,2892/100",
        longitudeRef = "E",
        colorArgb = 0xFF1565C0,
        note = "東京湾側のデッキからレインボーブリッジ方面",
    ),
    samplePhoto(
        id = "asakusa",
        title = "浅草・浅草寺",
        placeLabel = "浅草",
        capturedAt = "2026:05:03 11:05:00",
        latitudeDms = "35/1,42/1,5328/100",
        latitudeRef = "N",
        longitudeDms = "139/1,47/1,4812/100",
        longitudeRef = "E",
        colorArgb = 0xFFFF6D00,
        note = "雷門から仲見世通り。午前中の下町散策",
    ),
)

private fun samplePhoto(
    id: String,
    title: String,
    placeLabel: String,
    capturedAt: String,
    latitudeDms: String,
    latitudeRef: String,
    longitudeDms: String,
    longitudeRef: String,
    colorArgb: Long,
    note: String,
): PhotoSpot {
    val position = geoPointFromExifGps(latitudeDms, latitudeRef, longitudeDms, longitudeRef)
        ?: error("サンプル写真 $id の DMS が不正です")
    val epochMillis = parseExifDateTimeToEpochMillis(capturedAt)
        ?: error("サンプル写真 $id の撮影日時が不正です")
    return PhotoSpot(
        id = id,
        title = title,
        placeLabel = placeLabel,
        capturedAtEpochMillis = epochMillis,
        position = position,
        latitudeDms = latitudeDms,
        latitudeRef = latitudeRef,
        longitudeDms = longitudeDms,
        longitudeRef = longitudeRef,
        colorArgb = colorArgb,
        note = note,
        sourceLabel = "サンプル",
    )
}
