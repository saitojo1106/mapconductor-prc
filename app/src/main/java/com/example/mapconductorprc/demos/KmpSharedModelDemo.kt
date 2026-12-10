package com.example.mapconductorprc.demos

import com.mapconductor.core.features.GeoPoint
import com.mapconductor.core.features.GeoPointInterface
import com.mapconductor.core.map.MapCameraPosition
import com.mapconductor.core.marker.MarkerState

/*
 * Issue #35: Kotlin Multiplatform 視点の MapConductor 抽象化サンプル。
 *
 * `Kmp*` モデルは Kotlin 標準ライブラリだけで完結させ、`commonMain` へ
 * そのまま移せる形にしている。MapConductor の型へ触れるのは末尾の
 * アダプタ関数だけで、Android の `Bitmap` / `Context` / `Dp` は使わない。
 */

internal const val KMP_MIN_ZOOM = 0.0
internal const val KMP_MAX_ZOOM = 22.0
internal const val KMP_MAX_TILT = 60.0

internal data class KmpGeoPoint(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double? = null,
) {
    init {
        require(latitude.isFinite() && latitude in -90.0..90.0) {
            "latitude must be finite and within -90..90: $latitude"
        }
        require(longitude.isFinite()) {
            "longitude must be finite: $longitude"
        }
        require(altitude == null || altitude.isFinite()) {
            "altitude must be finite when present: $altitude"
        }
    }

    fun normalized(): KmpGeoPoint =
        copy(
            latitude = latitude.coerceIn(-90.0, 90.0),
            longitude = normalizeKmpLongitude(longitude),
        )
}

internal fun normalizeKmpLongitude(degrees: Double): Double {
    if (!degrees.isFinite()) return 0.0
    return (degrees + 180.0).mod(360.0) - 180.0
}

internal fun normalizeKmpBearing(degrees: Double): Double {
    if (!degrees.isFinite()) return 0.0
    return degrees.mod(360.0)
}

internal data class KmpCamera(
    val center: KmpGeoPoint,
    val zoom: Double = 0.0,
    val bearing: Double = 0.0,
    val tilt: Double = 0.0,
) {
    init {
        require(zoom.isFinite()) { "zoom must be finite: $zoom" }
        require(bearing.isFinite()) { "bearing must be finite: $bearing" }
        require(tilt.isFinite()) { "tilt must be finite: $tilt" }
    }

    fun normalized(): KmpCamera =
        copy(
            center = center.normalized(),
            zoom = zoom.coerceIn(KMP_MIN_ZOOM, KMP_MAX_ZOOM),
            bearing = normalizeKmpBearing(bearing),
            tilt = tilt.coerceIn(0.0, KMP_MAX_TILT),
        )

    fun movedTo(point: KmpGeoPoint): KmpCamera = copy(center = point)

    fun zoomedBy(delta: Double): KmpCamera = copy(zoom = zoom + delta).normalized()

    fun rotatedBy(delta: Double): KmpCamera = copy(bearing = bearing + delta).normalized()

    fun tiltedBy(delta: Double): KmpCamera = copy(tilt = tilt + delta).normalized()
}

internal data class KmpMarker(
    val id: String,
    val position: KmpGeoPoint,
    val title: String? = null,
    val draggable: Boolean = false,
    val zIndex: Int = 0,
) {
    init {
        require(id.isNotBlank()) { "marker id must not be blank" }
    }
}

internal data class KmpMapState(
    val camera: KmpCamera = KmpCamera(KmpGeoPoint(0.0, 0.0)),
    val markers: List<KmpMarker> = emptyList(),
    val selectedMarkerId: String? = null,
) {
    init {
        val ids = markers.map { it.id }
        require(ids.size == ids.toSet().size) { "marker ids must be unique: $ids" }
    }

    val selectedMarker: KmpMarker?
        get() = markers.firstOrNull { it.id == selectedMarkerId }

    fun withCamera(camera: KmpCamera): KmpMapState = copy(camera = camera.normalized())

    fun zoomBy(delta: Double): KmpMapState = copy(camera = camera.zoomedBy(delta))

    fun rotateBy(delta: Double): KmpMapState = copy(camera = camera.rotatedBy(delta))

    fun tiltBy(delta: Double): KmpMapState = copy(camera = camera.tiltedBy(delta))

    fun selectMarker(id: String?): KmpMapState {
        val exists = id == null || markers.any { it.id == id }
        return copy(selectedMarkerId = if (exists) id else null)
    }

    fun moveMarker(
        id: String,
        position: KmpGeoPoint,
    ): KmpMapState =
        copy(
            markers = markers.map { marker ->
                if (marker.id == id) marker.copy(position = position) else marker
            },
        )

    fun upsertMarker(marker: KmpMarker): KmpMapState =
        copy(markers = markers.filterNot { it.id == marker.id } + marker)

    fun removeMarker(id: String): KmpMapState =
        copy(
            markers = markers.filterNot { it.id == id },
            selectedMarkerId = selectedMarkerId.takeUnless { it == id },
        )
}

internal fun KmpGeoPoint.toMapConductorGeoPoint(): GeoPoint =
    GeoPoint(
        latitude = latitude,
        longitude = longitude,
        altitude = altitude ?: 0.0,
    )

internal fun GeoPointInterface.toKmpGeoPoint(): KmpGeoPoint =
    KmpGeoPoint(
        latitude = latitude.takeIf { it.isFinite() }?.coerceIn(-90.0, 90.0) ?: 0.0,
        longitude = longitude.takeIf { it.isFinite() } ?: 0.0,
        altitude = altitude?.takeIf { it.isFinite() },
    )

internal fun KmpCamera.toMapConductorCamera(): MapCameraPosition =
    MapCameraPosition(
        position = center.toMapConductorGeoPoint(),
        zoom = zoom,
        bearing = bearing,
        tilt = tilt,
    )

internal fun MapCameraPosition.toKmpCamera(): KmpCamera =
    KmpCamera(
        center = position.toKmpGeoPoint(),
        zoom = zoom.takeIf { it.isFinite() }?.coerceIn(KMP_MIN_ZOOM, KMP_MAX_ZOOM) ?: 0.0,
        bearing = normalizeKmpBearing(bearing),
        tilt = tilt.takeIf { it.isFinite() }?.coerceIn(0.0, KMP_MAX_TILT) ?: 0.0,
    )

internal fun KmpMarker.toMapConductorMarkerState(): MarkerState =
    MarkerState(
        position = position.toMapConductorGeoPoint(),
        id = id,
        extra = id,
        zIndex = zIndex,
        draggable = draggable,
    )

internal fun MarkerState.toKmpMarker(): KmpMarker =
    KmpMarker(
        id = id,
        position = position.toKmpGeoPoint(),
        draggable = draggable,
        zIndex = zIndex ?: 0,
    )

internal fun KmpMapState.toMapConductorCamera(): MapCameraPosition =
    camera.toMapConductorCamera()

internal fun KmpMapState.toMapConductorMarkers(): List<MarkerState> =
    markers.map { it.toMapConductorMarkerState() }

internal fun KmpMapState.toMapConductorMarkerMap(): Map<String, MarkerState> =
    toMapConductorMarkers().associateBy { it.id }
