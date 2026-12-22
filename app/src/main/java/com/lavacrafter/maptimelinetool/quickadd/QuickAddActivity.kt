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

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.lavacrafter.maptimelinetool.MainActivity
import com.lavacrafter.maptimelinetool.R
import com.lavacrafter.maptimelinetool.appGraph
import com.lavacrafter.maptimelinetool.data.toUi
import com.lavacrafter.maptimelinetool.notification.hasPreciseLocationPermission
import com.lavacrafter.maptimelinetool.ui.syncLanguagePreferenceAtStart
import com.lavacrafter.maptimelinetool.ui.theme.MapTimelineToolTheme
import com.lavacrafter.maptimelinetool.vibrateOnce
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val CLOSE_AFTER_SAVE_MS = 2_000L

/**
 * The window behind the Quick Add notification. It locates and saves while visible and stops locating when the
 * user leaves it, so Quick Add needs no background location access.
 */
class QuickAddActivity : AppCompatActivity() {
    /** A tap on the notification that the user has not seen the window for yet. */
    private var startRequested = false

    private val viewModel: QuickAddViewModel by viewModels {
        QuickAddViewModel.factory(appGraph()) { hasPreciseLocationPermission() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // This window may start the process, before MainActivity could apply the in-app language.
        syncLanguagePreferenceAtStart(appGraph().settingsManagementUseCase.getLanguagePreference().toUi())
        if (savedInstanceState != null) viewModel.recover()

        // Not a composition effect: those pause while the window is stopped.
        lifecycleScope.launch {
            viewModel.state.collectLatest { state ->
                // The screen timeout may be shorter than a cold GPS start, and a dark screen would cancel the
                // request. A finished request must let it turn off: a failed window stays open.
                if (state == QuickAddState.Locating || state == QuickAddState.Saving) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                if (state is QuickAddState.Saved) {
                    if (savedInstanceState == null) vibrateOnce(this@QuickAddActivity)
                    delay(CLOSE_AFTER_SAVE_MS)
                    finishAndRemoveTask()
                }
            }
        }

        val settings = appGraph().settingsManagementUseCase
        setContent {
            val darkTheme = if (settings.getFollowSystemTheme()) isSystemInDarkTheme() else settings.getDarkTheme()
            MapTimelineToolTheme(darkTheme = darkTheme) {
                val state by viewModel.state.collectAsState()
                BackHandler(enabled = state == QuickAddState.Saving) { /* The point is being written. */ }
                QuickAddContent(
                    state = state,
                    onClose = ::finishAndRemoveTask,
                    onRetry = viewModel::start,
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finishAndRemoveTask()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startRequested = true
        if (hasWindowFocus()) startWhenVisible()
    }

    /** Focus means the user really sees the window; onCreate to onResume also run behind the lock screen. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) startWhenVisible()
    }

    private fun startWhenVisible() {
        if (!startRequested && viewModel.state.value != QuickAddState.Idle) return
        startRequested = false
        viewModel.start()
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        // After a tap on the lock screen the system stops the window once while unlocking, then shows it.
        if (viewModel.state.value == QuickAddState.Idle) return
        if (viewModel.cancelLocating()) {
            Toast.makeText(applicationContext, getString(R.string.quick_add_cancelled), Toast.LENGTH_SHORT).show()
        }
        if (viewModel.state.value != QuickAddState.Saving) finishAndRemoveTask()
    }
}

@Composable
internal fun QuickAddContent(
    state: QuickAddState,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onOpenApp: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
        Card(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(stringResource(R.string.notification_title), style = MaterialTheme.typography.titleLarge)
                Row(
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state == QuickAddState.Locating || state == QuickAddState.Saving) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    }
                    Text(
                        when (state) {
                            QuickAddState.Idle, QuickAddState.Locating -> stringResource(R.string.quick_add_locating)
                            QuickAddState.Saving -> stringResource(R.string.quick_add_saving)
                            is QuickAddState.Saved -> state.accuracyMeters
                                ?.let { stringResource(R.string.quick_add_saved_with_accuracy, it) }
                                ?: stringResource(R.string.toast_point_added)
                            is QuickAddState.Failed -> stringResource(state.messageRes)
                            QuickAddState.PreciseLocationRequired ->
                                stringResource(R.string.toast_quick_add_precise_permission_required)
                            QuickAddState.Cancelled -> stringResource(R.string.quick_add_cancelled)
                        }
                    )
                }
                if (state == QuickAddState.Locating) {
                    Text(
                        stringResource(R.string.quick_add_foreground_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    when (state) {
                        QuickAddState.Idle, QuickAddState.Locating ->
                            TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) }
                        QuickAddState.Saving -> Unit
                        is QuickAddState.Failed -> {
                            TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) }
                            TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                        }
                        QuickAddState.PreciseLocationRequired -> {
                            TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) }
                            TextButton(onClick = onOpenApp) { Text(stringResource(R.string.quick_add_open_app)) }
                        }
                        is QuickAddState.Saved, QuickAddState.Cancelled ->
                            TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) }
                    }
                }
            }
        }
    }
}
