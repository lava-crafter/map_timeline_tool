/*
Copyright 2026 Muchen Jiang (lava-crafter)

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
*/

package com.lavacrafter.maptimelinetool

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import com.lavacrafter.maptimelinetool.quickadd.toQuickAddLocation
import com.lavacrafter.maptimelinetool.quickadd.isMockCompat
import com.lavacrafter.maptimelinetool.domain.usecase.LocationFixValidity
import com.lavacrafter.maptimelinetool.ui.HeadingLocationOverlay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object LocationUtils {
    private const val MAX_POINT_ACCURACY_METERS = 100f
    private const val MAX_POINT_LOCATION_AGE_MS = 15_000L
    private const val MAX_LAST_KNOWN_LOCATION_AGE_MS = 3_600_000L
    private const val MAX_LAST_KNOWN_ACCURACY_METERS = 150f
    private const val MAX_STALE_LAST_KNOWN_LOCATION_AGE_MS = 24 * 60 * 60 * 1000L
    private const val MAX_STALE_LAST_KNOWN_ACCURACY_METERS = 300f
    private const val CACHED_PROVIDER = "cached_overlay"
    private const val KEY_LAT_BITS = "lat_bits"
    private const val KEY_LON_BITS = "lon_bits"

    fun getLastKnownLocation(
        context: Context,
        maxAgeMs: Long = MAX_LAST_KNOWN_LOCATION_AGE_MS,
        maxAccuracyMeters: Float = MAX_LAST_KNOWN_ACCURACY_METERS
    ): Location? {
        if (!hasLocationPermission(context)) return readCachedLocation(context)
        val lm = context.getSystemService(LocationManager::class.java)
        val systemCandidates = lm?.let { locationManager ->
            runCatching { locationManager.getProviders(true) }
                .getOrDefault(emptyList())
                .mapNotNull { provider ->
                    try {
                        locationManager.getLastKnownLocation(provider)
                    } catch (_: SecurityException) {
                        null
                    }
                }
        }.orEmpty()

        val cached = readCachedLocation(context)
        val best = pickBestLocation(systemCandidates + listOfNotNull(cached), maxAgeMs, maxAccuracyMeters)
        if (best != null) {
            cacheLocation(context, best)
        }
        return best
    }

    fun cacheLocation(context: Context, location: Location) {
        // A persisted location cache has no mock metadata; never launder a mock fix through it.
        if (location.isMockCompat()) return
        val editor = context.getSharedPreferences(HeadingLocationOverlay.LOCATION_PREFS, Context.MODE_PRIVATE)
            .edit()
            // Full Double precision; Float rounding moves points by metres at large longitudes.
            .putLong(KEY_LAT_BITS, location.latitude.toRawBits())
            .putLong(KEY_LON_BITS, location.longitude.toRawBits())
            .remove(HeadingLocationOverlay.KEY_LAT)
            .remove(HeadingLocationOverlay.KEY_LON)
            .putLong(HeadingLocationOverlay.KEY_TIME, location.deviceClockFixTimeMs())
            .putString(HeadingLocationOverlay.KEY_PROVIDER, location.provider)

        if (location.hasAccuracy()) {
            editor.putFloat(HeadingLocationOverlay.KEY_ACCURACY, location.accuracy)
        } else {
            editor.remove(HeadingLocationOverlay.KEY_ACCURACY)
        }
        editor.apply()
        context.applicationContext.appGraph().quickAddLocationCache.update(location.toQuickAddLocation())
    }

    private fun readCachedLocation(context: Context): Location? {
        val prefs = context.getSharedPreferences(HeadingLocationOverlay.LOCATION_PREFS, Context.MODE_PRIVATE)
        val (latitude, longitude) = when {
            prefs.contains(KEY_LAT_BITS) && prefs.contains(KEY_LON_BITS) ->
                Double.fromBits(prefs.getLong(KEY_LAT_BITS, 0L)) to Double.fromBits(prefs.getLong(KEY_LON_BITS, 0L))
            prefs.contains(HeadingLocationOverlay.KEY_LAT) && prefs.contains(HeadingLocationOverlay.KEY_LON) ->
                prefs.getFloat(HeadingLocationOverlay.KEY_LAT, 0f).toDouble() to
                    prefs.getFloat(HeadingLocationOverlay.KEY_LON, 0f).toDouble()
            else -> return null
        }
        // Always label the cache as such so it is never scored like a live GPS/fused fix.
        return Location(CACHED_PROVIDER).apply {
            this.latitude = latitude
            this.longitude = longitude
            // A missing time must make the entry invalid, not look brand new.
            time = prefs.getLong(HeadingLocationOverlay.KEY_TIME, 0L)
            if (prefs.contains(HeadingLocationOverlay.KEY_ACCURACY)) {
                val cachedAccuracy = prefs.getFloat(HeadingLocationOverlay.KEY_ACCURACY, -1f)
                if (cachedAccuracy > 0f) {
                    accuracy = cachedAccuracy
                }
            }
        }
    }

    suspend fun getFreshLocation(
        context: Context,
        timeoutMs: Long,
        maxAgeMs: Long = MAX_POINT_LOCATION_AGE_MS,
        maxAccuracyMeters: Float = MAX_POINT_ACCURACY_METERS,
        requireAccuracy: Boolean = false
    ): Location? {
        if (!hasLocationPermission(context)) return null
        val fresh = withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) {
            try {
                awaitLocation(context) {
                    isLocationAcceptable(it, System.currentTimeMillis(), maxAgeMs, maxAccuracyMeters, requireAccuracy)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        return fresh?.also { cacheLocation(context, it) }
    }

    suspend fun getPreciseLocation(
        context: Context,
        timeoutMs: Long,
        maxAgeMs: Long = MAX_POINT_LOCATION_AGE_MS,
        maxAccuracyMeters: Float = MAX_POINT_ACCURACY_METERS
    ): Location? {
        return getFreshLocation(
            context = context,
            timeoutMs = timeoutMs,
            maxAgeMs = maxAgeMs,
            maxAccuracyMeters = maxAccuracyMeters,
            requireAccuracy = true
        )
    }

    suspend fun getBestEffortLocation(
        context: Context,
        timeoutMs: Long,
        maxAgeMs: Long = MAX_LAST_KNOWN_LOCATION_AGE_MS,
        maxAccuracyMeters: Float = MAX_LAST_KNOWN_ACCURACY_METERS
    ): Location? {
        return getLastKnownLocation(context, maxAgeMs, maxAccuracyMeters)
            ?: getFreshLocation(context, timeoutMs, MAX_POINT_LOCATION_AGE_MS, MAX_POINT_ACCURACY_METERS)
            ?: getLastKnownLocation(
                context,
                MAX_STALE_LAST_KNOWN_LOCATION_AGE_MS,
                MAX_STALE_LAST_KNOWN_ACCURACY_METERS
            )
    }

    /**
     * Waits for the first fix that [isAcceptable]. LocationManager.getCurrentLocation is not enough: it answers at
     * once with a last location up to 30 s old, which callers reject, without ever starting the GPS.
     */
    private suspend fun awaitLocation(context: Context, isAcceptable: (Location) -> Boolean): Location =
        suspendCancellableCoroutine { cont ->
            if (!hasLocationPermission(context)) {
                cont.resumeWithException(SecurityException("Location permission is unavailable"))
                return@suspendCancellableCoroutine
            }
            val lm = context.getSystemService(LocationManager::class.java) ?: run {
                cont.resumeWithException(IllegalStateException("No location manager"))
                return@suspendCancellableCoroutine
            }
            val active = ConcurrentHashMap.newKeySet<String>()
            active += pickUpdateProviders(lm.getProviders(true))
            if (active.isEmpty()) {
                cont.resumeWithException(IllegalStateException("No location provider"))
                return@suspendCancellableCoroutine
            }
            // Callbacks arrive on the main thread while registration may still run on the caller's.
            val finished = AtomicBoolean(false)
            lateinit var listener: android.location.LocationListener
            listener = locationListenerCompat(
                onLocation = { location ->
                    if (isAcceptable(location) && finished.compareAndSet(false, true)) {
                        lm.removeUpdates(listener)
                        cont.resume(location)
                    }
                },
                onDisabled = { provider ->
                    active -= provider
                    if (active.isEmpty() && finished.compareAndSet(false, true)) {
                        lm.removeUpdates(listener)
                        cont.resumeWithException(IllegalStateException("Location provider disabled"))
                    }
                }
            )
            cont.invokeOnCancellation {
                finished.set(true)
                lm.removeUpdates(listener)
            }
            var failure: Exception? = null
            for (provider in active.toList()) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        // The default quality is balanced, which keeps the GPS off for the fused provider.
                        val request = LocationRequest.Builder(0L).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
                        lm.requestLocationUpdates(provider, request, context.mainExecutor, listener)
                    } else {
                        // Callers run on IO threads without a Looper; a null looper throws there before API 30.
                        lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                    }
                } catch (error: SecurityException) {
                    // Permission may be revoked after the preceding check.
                    active -= provider
                    failure = error
                } catch (error: IllegalArgumentException) {
                    // The provider disappeared.
                    active -= provider
                    failure = error
                }
            }
            failure?.let { if (active.isEmpty() && finished.compareAndSet(false, true)) cont.resumeWithException(it) }
            // A fix or a cancellation may have removed the listener before the last registration above.
            if (finished.get()) lm.removeUpdates(listener)
        }

    /** Without a fused provider, GPS and network run together: indoors only the network may ever answer. */
    private fun pickUpdateProviders(enabled: List<String>): List<String> = when {
        LocationManager.FUSED_PROVIDER in enabled -> listOf(LocationManager.FUSED_PROVIDER)
        else -> enabled.filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER }
            .ifEmpty { enabled.filter { it != LocationManager.PASSIVE_PROVIDER }.take(1) }
    }

    private fun pickBestLocation(
        candidates: List<Location>,
        maxAgeMs: Long,
        maxAccuracyMeters: Float
    ): Location? {
        val now = System.currentTimeMillis()
        return candidates
            .asSequence()
            .filter { isLocationAcceptable(it, now, maxAgeMs, maxAccuracyMeters) }
            .maxByOrNull { scoreLocation(it, now) }
    }

    private fun isLocationAcceptable(
        location: Location,
        nowMs: Long,
        maxAgeMs: Long,
        maxAccuracyMeters: Float,
        requireAccuracy: Boolean = false
    ): Boolean {
        val ageMs = LocationFixValidity.ageMs(location.latitude, location.longitude, location.deviceClockFixTimeMs(nowMs), nowMs)
            ?: return false
        if (ageMs > maxAgeMs) {
            return false
        }

        if (requireAccuracy && !location.hasAccuracy()) {
            return false
        }

        if (location.hasAccuracy() && (!location.accuracy.isFinite() || location.accuracy < 0f || location.accuracy > maxAccuracyMeters)) {
            return false
        }

        return true
    }

    private fun scoreLocation(location: Location, nowMs: Long): Double {
        val accuracyScore = if (location.hasAccuracy()) {
            10_000.0 - location.accuracy.toDouble()
        } else {
            0.0
        }
        val ageMs = (nowMs - location.deviceClockFixTimeMs(nowMs)).coerceAtLeast(0L).toDouble()
        val recencyScore = 1_000.0 - (ageMs / 1000.0)
        val providerScore = when (location.provider) {
            LocationManager.FUSED_PROVIDER -> 35.0
            LocationManager.GPS_PROVIDER -> 30.0
            LocationManager.NETWORK_PROVIDER -> 20.0
            CACHED_PROVIDER -> 15.0
            else -> 10.0
        }
        return accuracyScore + recencyScore + providerScore
    }

    private fun hasLocationPermission(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * Before API 30 only onLocationChanged has a default-less SAM conversion; the other callbacks are abstract,
 * so a lambda listener crashes with AbstractMethodError when a provider changes state.
 */
internal fun locationListenerCompat(
    onLocation: (Location) -> Unit,
    onDisabled: (String) -> Unit = {}
): android.location.LocationListener = object : android.location.LocationListener {
    override fun onLocationChanged(location: Location) = onLocation(location)
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = onDisabled(provider)
}

/** See [LocationFixValidity.deviceClockFixTimeMs]. */
internal fun Location.deviceClockFixTimeMs(nowMs: Long = System.currentTimeMillis()): Long =
    LocationFixValidity.deviceClockFixTimeMs(time, elapsedRealtimeNanos, nowMs, SystemClock.elapsedRealtimeNanos())
