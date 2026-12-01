package vn.tad.attend.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

data class LocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val capturedAtMillis: Long,
)

sealed class GeofenceEvaluation {
    data object NotEnforced : GeofenceEvaluation()
    data object Locating : GeofenceEvaluation()
    data class Inside(
        val distanceMeters: Double,
        val allowedRadiusMeters: Int,
    ) : GeofenceEvaluation()

    data class Outside(
        val distanceMeters: Double,
        val allowedRadiusMeters: Int,
    ) : GeofenceEvaluation()
}

/**
 * Great-circle distance in meters between two WGS-84 coordinates (rounded to 0.01 m,
 * matching iOS `LocationService.haversineMeters`).
 */
fun haversineMeters(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
): Double {
    val earthRadiusMeters = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val rLat1 = Math.toRadians(lat1)
    val rLat2 = Math.toRadians(lat2)
    val sinDLat = sin(dLat / 2.0)
    val sinDLon = sin(dLon / 2.0)
    val a = sinDLat * sinDLat + cos(rLat1) * cos(rLat2) * sinDLon * sinDLon
    val c = 2.0 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
    return round(earthRadiusMeters * c * 100.0) / 100.0
}

/**
 * Evaluates whether [snapshot] satisfies the branch geofence policy.
 */
fun evaluateGeofence(
    snapshot: LocationSnapshot?,
    branchLat: Double?,
    branchLon: Double?,
    allowedRadiusMeters: Int?,
    enforceGeofence: Boolean,
): GeofenceEvaluation {
    if (!enforceGeofence ||
        branchLat == null ||
        branchLon == null ||
        !branchLat.isFinite() ||
        !branchLon.isFinite() ||
        allowedRadiusMeters == null ||
        allowedRadiusMeters <= 0
    ) {
        return GeofenceEvaluation.NotEnforced
    }
    if (snapshot == null || !snapshot.latitude.isFinite() || !snapshot.longitude.isFinite()) {
        return GeofenceEvaluation.Locating
    }
    val distance = haversineMeters(snapshot.latitude, snapshot.longitude, branchLat, branchLon)
    return if (distance <= allowedRadiusMeters.toDouble()) {
        GeofenceEvaluation.Inside(
            distanceMeters = distance,
            allowedRadiusMeters = allowedRadiusMeters,
        )
    } else {
        GeofenceEvaluation.Outside(
            distanceMeters = distance,
            allowedRadiusMeters = allowedRadiusMeters,
        )
    }
}

/**
 * Play-Services-free location tracker using Android's platform [LocationManager]
 * (GPS + NETWORK providers) so it works consistently on all Android phones, tablets, and kiosks.
 */
class LocationTracker(context: Context) {
    private val appContext = context.applicationContext
    private val locationManager: LocationManager? =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _location = MutableStateFlow<LocationSnapshot?>(null)
    val location: StateFlow<LocationSnapshot?> = _location.asStateFlow()

    private val _hasPermission = MutableStateFlow(false)
    val hasPermission: StateFlow<Boolean> = _hasPermission.asStateFlow()

    private val _isLocationEnabled = MutableStateFlow(false)
    val isLocationEnabled: StateFlow<Boolean> = _isLocationEnabled.asStateFlow()

    private val lock = Any()
    private var tracking = false
    private val activeSignals = mutableListOf<CancellationSignal>()
    private val oneShotListeners = mutableListOf<LocationListener>()

    private val continuousListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            onFixReceived(location)
        }

        override fun onProviderEnabled(provider: String) {
            refreshPermissionAndProviderState()
        }

        override fun onProviderDisabled(provider: String) {
            refreshPermissionAndProviderState()
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
            // Kept for API 26-28 runtime compatibility.
        }
    }

    init {
        refreshPermissionAndProviderState()
    }

    fun refreshPermissionAndProviderState() {
        val permitted = checkLocationPermission()
        _hasPermission.value = permitted
        _isLocationEnabled.value = checkProviderEnabled()
    }

    fun startUpdates() {
        refreshPermissionAndProviderState()
        if (!_hasPermission.value) return
        val lm = locationManager ?: return

        synchronized(lock) {
            seedFromLastKnownLocked(lm)
            if (tracking) return
            var registeredAny = false
            for (provider in ACTIVE_PROVIDERS) {
                if (!hasProvider(lm, provider)) continue
                registeredAny = requestProviderUpdatesLocked(lm, provider) || registeredAny
            }
            tracking = registeredAny
        }
    }

    fun stopUpdates() {
        val lm = locationManager
        synchronized(lock) {
            tracking = false
            activeSignals.forEach { signal ->
                runCatching { signal.cancel() }
            }
            activeSignals.clear()
            if (lm != null) {
                oneShotListeners.forEach { listener ->
                    runCatching { lm.removeUpdates(listener) }
                }
                runCatching { lm.removeUpdates(continuousListener) }
            }
            oneShotListeners.clear()
        }
    }

    fun requestSingleRefresh() {
        refreshPermissionAndProviderState()
        if (!_hasPermission.value) return
        val lm = locationManager ?: return

        synchronized(lock) {
            seedFromLastKnownLocked(lm)
            for (provider in ACTIVE_PROVIDERS) {
                if (!hasProvider(lm, provider)) continue
                val enabled = runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
                if (!enabled) continue
                requestSingleFixLocked(lm, provider)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestProviderUpdatesLocked(lm: LocationManager, provider: String): Boolean {
        return try {
            lm.requestLocationUpdates(
                provider,
                UPDATE_INTERVAL_MS,
                MIN_DISTANCE_METERS,
                continuousListener,
                Looper.getMainLooper(),
            )
            true
        } catch (_: SecurityException) {
            _hasPermission.value = false
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestSingleFixLocked(lm: LocationManager, provider: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val signal = CancellationSignal()
            activeSignals.add(signal)
            try {
                lm.getCurrentLocation(
                    provider,
                    signal,
                    appContext.mainExecutor,
                ) { loc ->
                    synchronized(lock) { activeSignals.remove(signal) }
                    if (loc != null) {
                        onFixReceived(loc)
                    }
                }
            } catch (_: SecurityException) {
                activeSignals.remove(signal)
                _hasPermission.value = false
            } catch (_: IllegalArgumentException) {
                activeSignals.remove(signal)
            } catch (_: RuntimeException) {
                activeSignals.remove(signal)
            }
        } else {
            lateinit var oneShot: LocationListener
            oneShot = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    onFixReceived(location)
                    synchronized(lock) {
                        oneShotListeners.remove(oneShot)
                        runCatching { lm.removeUpdates(oneShot) }
                    }
                }

                override fun onProviderEnabled(provider: String) {
                    refreshPermissionAndProviderState()
                }

                override fun onProviderDisabled(provider: String) {
                    refreshPermissionAndProviderState()
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
                    // Kept for API 26-28 runtime compatibility.
                }
            }
            try {
                lm.requestLocationUpdates(
                    provider,
                    0L,
                    0f,
                    oneShot,
                    Looper.getMainLooper(),
                )
                oneShotListeners.add(oneShot)
            } catch (_: SecurityException) {
                _hasPermission.value = false
            } catch (_: IllegalArgumentException) {
                // Provider unavailable on this device.
            } catch (_: RuntimeException) {
                // Ignore transient platform error.
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun seedFromLastKnownLocked(lm: LocationManager) {
        val candidates = LAST_KNOWN_PROVIDERS.mapNotNull { provider ->
            if (!hasProvider(lm, provider)) return@mapNotNull null
            try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                _hasPermission.value = false
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val best = candidates.maxWithOrNull(
            compareBy<Location> { it.time }.thenByDescending {
                if (it.hasAccuracy() && it.accuracy >= 0f) it.accuracy else Float.MAX_VALUE
            },
        )
        if (best != null) {
            onFixReceived(best)
        }
    }

    private fun onFixReceived(loc: Location) {
        if (!loc.latitude.isFinite() || !loc.longitude.isFinite()) return
        val accuracy = if (loc.hasAccuracy() && loc.accuracy >= 0f) loc.accuracy.toDouble() else 0.0
        val capturedAt = if (loc.time > 0L) loc.time else System.currentTimeMillis()
        val incoming = LocationSnapshot(
            latitude = loc.latitude,
            longitude = loc.longitude,
            accuracyMeters = accuracy,
            capturedAtMillis = capturedAt,
        )
        val current = _location.value
        if (current != null && !shouldReplace(current, incoming)) return
        _location.value = incoming
    }

    private fun shouldReplace(current: LocationSnapshot, incoming: LocationSnapshot): Boolean {
        val timeDeltaMs = incoming.capturedAtMillis - current.capturedAtMillis
        if (timeDeltaMs < -SIGNIFICANT_TIME_DELTA_MS) return false
        if (timeDeltaMs > SIGNIFICANT_TIME_DELTA_MS) return true
        // Within the same time window, avoid downgrading a sharp GPS fix to a coarse network fix.
        val isMuchLessAccurate = incoming.accuracyMeters > current.accuracyMeters + 50.0 &&
            current.accuracyMeters in 0.01..35.0
        return !isMuchLessAccurate
    }

    private fun checkLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun checkProviderEnabled(): Boolean {
        val lm = locationManager ?: return false
        return runCatching {
            val anyActiveProvider = ACTIVE_PROVIDERS.any { provider ->
                runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled && (anyActiveProvider || runCatching {
                    lm.getProviders(true).any { it != LocationManager.PASSIVE_PROVIDER }
                }.getOrDefault(false))
            } else {
                anyActiveProvider
            }
        }.getOrDefault(false)
    }

    private fun hasProvider(lm: LocationManager, provider: String): Boolean {
        return runCatching { lm.allProviders.contains(provider) }.getOrDefault(false)
    }

    companion object {
        private const val UPDATE_INTERVAL_MS = 3_000L
        private const val MIN_DISTANCE_METERS = 5f
        private const val SIGNIFICANT_TIME_DELTA_MS = 15_000L
        private val ACTIVE_PROVIDERS = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
        )
        private val LAST_KNOWN_PROVIDERS = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )
    }
}
