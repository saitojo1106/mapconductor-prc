package com.example.mapconductorprc.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

// FusedLocationProvider を優先し、Google Play Services が無い端末では
// LocationManager（GPS / NETWORK）へ自動フォールバックする薄いラッパー。

enum class LocationBackend(val label: String) {
    Fused("FusedLocationProvider"),
    Platform("LocationManager"),
}

data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double?,
    val bearingDegrees: Double?,
    val backend: LocationBackend,
    val timestampMillis: Long,
)

fun hasLocationPermission(context: Context): Boolean {
    val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
    val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
    return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
}

class DeviceLocationSource(context: Context) {

    private val appContext = context.applicationContext
    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(appContext)
    }
    private val locationManager: LocationManager? by lazy {
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    var backend: LocationBackend = LocationBackend.Fused
        private set

    private var fusedCallback: LocationCallback? = null
    private var platformListener: LocationListener? = null
    private var started = false

    fun start(
        onFix: (LocationFix) -> Unit,
        onUnavailable: (String) -> Unit,
    ) {
        if (started) return
        started = true
        if (playServicesAvailable()) {
            startFused(onFix) { reason -> startPlatform(onFix, onUnavailable, reason) }
        } else {
            startPlatform(onFix, onUnavailable, "Google Play Services が利用できません")
        }
    }

    fun stop() {
        started = false
        fusedCallback?.let { callback ->
            runCatching { fusedClient.removeLocationUpdates(callback) }
        }
        fusedCallback = null
        platformListener?.let { listener ->
            runCatching { locationManager?.removeUpdates(listener) }
        }
        platformListener = null
    }

    private fun playServicesAvailable(): Boolean =
        GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS

    private fun startFused(
        onFix: (LocationFix) -> Unit,
        onFailure: (String) -> Unit,
    ) {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(MIN_UPDATE_INTERVAL_MS)
            .setMinUpdateDistanceMeters(MIN_UPDATE_DISTANCE_METERS)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (!started) return
                result.lastLocation?.let { location ->
                    onFix(location.toFix(LocationBackend.Fused))
                }
            }
        }
        fusedCallback = callback
        backend = LocationBackend.Fused
        try {
            fusedClient.lastLocation.addOnSuccessListener { location ->
                if (!started) return@addOnSuccessListener
                location?.let { onFix(it.toFix(LocationBackend.Fused)) }
            }
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener { error ->
                    if (!started) return@addOnFailureListener
                    stop()
                    onFailure(error.message ?: "FusedLocationProvider を開始できませんでした")
                }
        } catch (error: SecurityException) {
            stop()
            onFailure("位置情報の権限がありません: ${error.message}")
        }
    }

    private fun startPlatform(
        onFix: (LocationFix) -> Unit,
        onUnavailable: (String) -> Unit,
        reason: String,
    ) {
        val manager = locationManager
        if (manager == null) {
            started = false
            onUnavailable("$reason。LocationManager も利用できません")
            return
        }
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { provider -> runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false) }
        if (providers.isEmpty()) {
            started = false
            onUnavailable("$reason。GPS / ネットワーク測位が無効です")
            return
        }
        // Fused からのフォールバック時は stop() で started=false になっているため、
        // ここで再び true に戻さないと二重 start を許してしまう。
        started = true
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (!started) return
                onFix(location.toFix(LocationBackend.Platform))
            }
        }
        platformListener = listener
        backend = LocationBackend.Platform
        try {
            providers.forEach { provider ->
                manager.requestLocationUpdates(
                    provider,
                    UPDATE_INTERVAL_MS,
                    MIN_UPDATE_DISTANCE_METERS,
                    listener,
                    Looper.getMainLooper(),
                )
                runCatching { manager.getLastKnownLocation(provider) }
                    .getOrNull()
                    ?.let { location -> onFix(location.toFix(LocationBackend.Platform)) }
            }
        } catch (error: SecurityException) {
            stop()
            onUnavailable("位置情報の権限がありません: ${error.message}")
        }
    }

    private companion object {
        const val UPDATE_INTERVAL_MS = 2_000L
        const val MIN_UPDATE_INTERVAL_MS = 1_000L
        const val MIN_UPDATE_DISTANCE_METERS = 1f
    }
}

private fun Location.toFix(backend: LocationBackend): LocationFix = LocationFix(
    latitude = latitude,
    longitude = longitude,
    accuracyMeters = if (hasAccuracy()) accuracy.toDouble() else null,
    bearingDegrees = if (hasBearing()) bearing.toDouble() else null,
    backend = backend,
    timestampMillis = time,
)
