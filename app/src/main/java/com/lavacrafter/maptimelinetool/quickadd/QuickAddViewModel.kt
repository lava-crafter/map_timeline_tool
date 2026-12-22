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

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lavacrafter.maptimelinetool.AppGraph
import com.lavacrafter.maptimelinetool.R
import com.lavacrafter.maptimelinetool.domain.model.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface QuickAddState {
    data object Idle : QuickAddState
    data object Locating : QuickAddState
    /** The location is known and the point is being written; this phase always runs to its end. */
    data object Saving : QuickAddState
    data class Saved(val accuracyMeters: Float?) : QuickAddState
    data class Failed(@param:StringRes val messageRes: Int) : QuickAddState
    data object PreciseLocationRequired : QuickAddState
    data object Cancelled : QuickAddState
}

/** Saves one point per user request while the Quick Add window is visible. */
class QuickAddViewModel(
    private val savedState: SavedStateHandle,
    private val hasPreciseLocation: () -> Boolean,
    private val isSaved: suspend (eventTimeMs: Long) -> Boolean,
    private val savePoint: suspend (eventTimeMs: Long, onLocated: (GeoPoint) -> Unit, onCoreSaved: () -> Unit) -> QuickAddResult,
    private val nowMs: () -> Long = System::currentTimeMillis
) : ViewModel() {
    private val mutableState = MutableStateFlow<QuickAddState>(QuickAddState.Idle)
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    /** Only for an explicit tap on the notification or Retry. A tap while a save runs is the same request. */
    fun start() {
        if (job?.isActive == true) return
        if (!hasPreciseLocation()) {
            mutableState.value = QuickAddState.PreciseLocationRequired
            return
        }
        val eventTimeMs = nowMs()
        savedState[KEY_EVENT] = eventTimeMs
        mutableState.value = QuickAddState.Locating
        job = viewModelScope.launch { save(eventTimeMs) }
    }

    /**
     * The window was recreated. After process death the request must not run again by itself: report whether the
     * interrupted one was written.
     */
    fun recover() {
        if (mutableState.value != QuickAddState.Idle || job?.isActive == true) return
        // Recreated before the request began: nothing was interrupted, so it can still start normally.
        val eventTimeMs = savedState.get<Long>(KEY_EVENT) ?: return
        job = viewModelScope.launch {
            val saved = try {
                isSaved(eventTimeMs)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            mutableState.value = if (saved) QuickAddState.Saved(null)
                else QuickAddState.Failed(R.string.toast_quick_add_save_failed)
        }
    }

    /** Location is used only while the window is visible, so leaving it ends a pending request. */
    fun cancelLocating(): Boolean {
        if (!mutableState.compareAndSet(QuickAddState.Locating, QuickAddState.Cancelled)) return false
        job?.cancel()
        return true
    }

    private suspend fun save(eventTimeMs: Long) {
        var accuracyMeters: Float? = null
        var committed = false
        val result = try {
            savePoint(
                eventTimeMs,
                { location ->
                    accuracyMeters = location.accuracyMeters
                    if (!mutableState.compareAndSet(QuickAddState.Locating, QuickAddState.Saving)) {
                        throw CancellationException("Quick Add was cancelled")
                    }
                },
                { committed = true }
            )
        } catch (cancelled: CancellationException) {
            if (!committed) throw cancelled
            null
        } catch (_: Exception) {
            // Optional work after the commit may fail; the point itself is what counts.
            null
        }
        mutableState.value = when {
            committed -> QuickAddState.Saved(accuracyMeters)
            result == QuickAddResult.FAILED_NO_FRESH_ACCURATE_LOCATION ->
                QuickAddState.Failed(R.string.toast_quick_add_failed_no_fresh_accurate_location)
            else -> QuickAddState.Failed(R.string.toast_quick_add_save_failed)
        }
    }

    companion object {
        private const val KEY_EVENT = "quick_add_event_time"
        /** Enough for a cold GPS start; the window shows progress and can be cancelled. */
        private const val LOCATION_TIMEOUT_MS = 25_000L

        fun factory(graph: AppGraph, hasPreciseLocation: () -> Boolean): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                QuickAddViewModel(
                    savedState = createSavedStateHandle(),
                    hasPreciseLocation = hasPreciseLocation,
                    isSaved = { eventTimeMs -> graph.pointRepositoryGateway.findByTimestamp(eventTimeMs) != null },
                    savePoint = { eventTimeMs, onLocated, onCoreSaved ->
                        withContext(Dispatchers.IO) {
                            graph.quickAddResolver.savePoint(LOCATION_TIMEOUT_MS, eventTimeMs, onLocated) { onCoreSaved() }
                        }
                    }
                )
            }
        }
    }
}
