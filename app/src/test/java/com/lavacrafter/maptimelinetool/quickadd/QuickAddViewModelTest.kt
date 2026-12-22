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

import androidx.lifecycle.SavedStateHandle
import com.lavacrafter.maptimelinetool.R
import com.lavacrafter.maptimelinetool.domain.model.GeoPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickAddViewModelTest {
    private val saved = mutableListOf<Long>()
    private var located = CompletableDeferred<GeoPoint?>()
    private var write = CompletableDeferred<Unit>()
    private var now = 1_000L
    private val fix = GeoPoint(1.0, 2.0, accuracyMeters = 7f)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(state: SavedStateHandle = SavedStateHandle(), precise: Boolean = true) = QuickAddViewModel(
        savedState = state,
        hasPreciseLocation = { precise },
        isSaved = { it in saved },
        savePoint = { eventTimeMs, onLocated, onCoreSaved ->
            val location = located.await()
            if (location == null) {
                QuickAddResult.FAILED_NO_FRESH_ACCURATE_LOCATION
            } else {
                onLocated(location)
                write.await()
                saved += eventTimeMs
                onCoreSaved()
                QuickAddResult.SAVED_FROM_FRESH_REQUEST
            }
        },
        nowMs = { now }
    )

    @Test fun `repeated taps while a save runs are one request`() {
        val model = viewModel()
        model.start()
        now = 1_400L
        model.start()
        located.complete(fix)
        model.start()
        assertEquals(QuickAddState.Saving, model.state.value)
        write.complete(Unit)
        assertEquals(listOf(1_000L), saved)
        assertEquals(QuickAddState.Saved(7f), model.state.value)
    }

    @Test fun `leaving while locating saves nothing even if a fix arrives later`() {
        val model = viewModel()
        model.start()
        assertTrue(model.cancelLocating())
        located.complete(fix)
        write.complete(Unit)
        assertTrue(saved.isEmpty())
        assertEquals(QuickAddState.Cancelled, model.state.value)
    }

    @Test fun `leaving after a location was found lets the write finish`() {
        val model = viewModel()
        model.start()
        located.complete(fix)
        assertFalse(model.cancelLocating())
        write.complete(Unit)
        assertEquals(listOf(1_000L), saved)
        assertEquals(QuickAddState.Saved(7f), model.state.value)
    }

    @Test fun `failure can be retried with a new event time`() {
        val model = viewModel()
        model.start()
        located.complete(null)
        assertEquals(QuickAddState.Failed(R.string.toast_quick_add_failed_no_fresh_accurate_location), model.state.value)
        located = CompletableDeferred(fix)
        write.complete(Unit)
        now = 9_000L
        model.start()
        assertEquals(listOf(9_000L), saved)
    }

    @Test fun `recreation after process death reports the outcome and never saves again`() {
        val state = SavedStateHandle()
        viewModel(state).start()
        located = CompletableDeferred(fix)
        write.complete(Unit)

        val lost = viewModel(state)
        lost.recover()
        assertEquals(QuickAddState.Failed(R.string.toast_quick_add_save_failed), lost.state.value)
        assertTrue(saved.isEmpty())

        saved += 1_000L
        val committed = viewModel(state)
        committed.recover()
        assertEquals(QuickAddState.Saved(null), committed.state.value)
        assertEquals(listOf(1_000L), saved)
    }

    @Test fun `window stopped by the lock screen before it was seen can still start`() {
        val model = viewModel()
        assertFalse(model.cancelLocating())
        model.recover()
        assertEquals(QuickAddState.Idle, model.state.value)
        model.start()
        assertEquals(QuickAddState.Locating, model.state.value)
    }

    @Test fun `approximate permission explains itself instead of locating`() {
        val model = viewModel(precise = false)
        model.start()
        assertEquals(QuickAddState.PreciseLocationRequired, model.state.value)
        assertFalse(model.cancelLocating())
    }
}
