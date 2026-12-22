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

package com.lavacrafter.maptimelinetool.quickadd

import com.lavacrafter.maptimelinetool.LocationDeadline
import com.lavacrafter.maptimelinetool.domain.model.GeoPoint
import com.lavacrafter.maptimelinetool.domain.port.LocationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class QuickAddResult {
    SAVED_FROM_RECENT_CACHE,
    SAVED_FROM_FRESH_REQUEST,
    FAILED_NO_FRESH_ACCURATE_LOCATION
}

class QuickAddResolver(
    private val locationProvider: LocationProvider,
    private val locationCache: QuickAddLocationCache,
    private val addPoint: suspend (title: String, location: GeoPoint, timestamp: Long, onCoreSaved: () -> Unit) -> Unit,
    private val wallClockMs: () -> Long = System::currentTimeMillis,
    private val elapsedRealtimeNanos: () -> Long? = { null },
    private val monotonicNowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val retryDelayMs: Long = 500L,
    private val titleFormatter: (Long) -> String = { timestampMs ->
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
    }
) {
    /** [onLocated] runs once a location is chosen, before the point is written. */
    suspend fun savePoint(
        timeoutMs: Long,
        clickTimeMs: Long = wallClockMs(),
        onLocated: (GeoPoint) -> Unit = {},
        onCoreSaved: (QuickAddResult) -> Unit = {}
    ): QuickAddResult {
        val deadline = LocationDeadline.after(timeoutMs, monotonicNowMs)
        // A first fix is often a rough network one; keep asking until one is accurate enough or time is up.
        while (true) {
            requestStrictLocation(deadline.remainingMs().coerceAtLeast(1L))?.let { location ->
                save(location, clickTimeMs, QuickAddResult.SAVED_FROM_FRESH_REQUEST, onLocated, onCoreSaved)
                locationCache.update(location)
                return QuickAddResult.SAVED_FROM_FRESH_REQUEST
            }
            locationCache.getQualifiedLocation()?.let { location ->
                save(location, clickTimeMs, QuickAddResult.SAVED_FROM_RECENT_CACHE, onLocated, onCoreSaved)
                return QuickAddResult.SAVED_FROM_RECENT_CACHE
            }
            if (deadline.remainingMs() <= retryDelayMs) return QuickAddResult.FAILED_NO_FRESH_ACCURATE_LOCATION
            delay(retryDelayMs)
        }
    }

    private suspend fun save(
        location: QuickAddLocation,
        clickTimeMs: Long,
        result: QuickAddResult,
        onLocated: (GeoPoint) -> Unit,
        onCoreSaved: (QuickAddResult) -> Unit
    ) {
        val point = location.toGeoPoint()
        onLocated(point)
        addPoint(titleFormatter(clickTimeMs), point, clickTimeMs) { onCoreSaved(result) }
    }

    private suspend fun requestStrictLocation(timeoutMs: Long): QuickAddLocation? {
        val location = try {
            locationProvider.getPreciseLocation(timeoutMs)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        return location
            ?.toQuickAddLocation(
                observedAtMs = wallClockMs(),
                observedElapsedRealtimeNanos = elapsedRealtimeNanos()
            )
            ?.takeIf { locationCache.isQualified(it) }
    }
}
