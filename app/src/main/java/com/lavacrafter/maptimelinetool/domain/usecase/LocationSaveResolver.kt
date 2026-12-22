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

package com.lavacrafter.maptimelinetool.domain.usecase

import com.lavacrafter.maptimelinetool.domain.port.LocationProvider
import com.lavacrafter.maptimelinetool.LocationDeadline
import kotlinx.coroutines.CancellationException

class LocationSaveResolver(
    private val locationProvider: LocationProvider,
    private val policy: LocationSavePolicy = LocationSavePolicy()
) {
    /**
     * Fallbacks may answer at once with a last-known place up to an hour old. By default they get 40% of
     * [timeoutMs]; a caller that can wait passes a small [fallbackBudgetMs] to keep locating until then.
     */
    suspend fun resolve(
        flow: LocationSaveFlow,
        timeoutMs: Long,
        nowMs: Long? = null,
        fallbackBudgetMs: Long? = null
    ): LocationSaveDecision {
        val deadline = LocationDeadline.after(timeoutMs)

        val preciseLocation = locationOrNull {
            locationProvider.getPreciseLocation(
                fallbackBudgetMs?.let { (deadline.remainingMs() - it).coerceAtLeast(1L) } ?: deadline.preferredBudgetMs()
            )
        }
        if (preciseLocation != null) {
            val decision = policy.evaluate(preciseLocation, null, flow, nowMs ?: System.currentTimeMillis())
            if (decision.canSave) return decision
        }

        val remainingMs = deadline.remainingMs()
        val fallbackLocation = if (remainingMs > 0L) {
            locationOrNull { locationProvider.getBestEffortLocation(remainingMs) }
        } else {
            null
        }
        return policy.evaluate(null, fallbackLocation, flow, nowMs ?: System.currentTimeMillis())
    }

    private suspend fun locationOrNull(block: suspend () -> com.lavacrafter.maptimelinetool.domain.model.GeoPoint?): com.lavacrafter.maptimelinetool.domain.model.GeoPoint? {
        return try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }
}
