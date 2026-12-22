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
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import com.lavacrafter.maptimelinetool.data.PointEntity
import com.lavacrafter.maptimelinetool.domain.model.GeoPoint
import com.lavacrafter.maptimelinetool.notification.hasPreciseLocationPermission
import com.lavacrafter.maptimelinetool.quickadd.QuickAddEnableAction
import com.lavacrafter.maptimelinetool.quickadd.resolveQuickAddEnableAction
import com.lavacrafter.maptimelinetool.ui.ListScreen
import com.lavacrafter.maptimelinetool.ui.MapScreen
import com.lavacrafter.maptimelinetool.ui.MapViewport
import com.lavacrafter.maptimelinetool.ui.CenterLocationResult
import com.lavacrafter.maptimelinetool.ui.MapTileAccessPolicy
import com.lavacrafter.maptimelinetool.ui.ZoomButtonBehavior
import java.io.File
import kotlinx.coroutines.delay
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.modules.SqlTileWriter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MapWithListSheet(
    points: List<PointEntity>,
    selectedPointId: Long?,
    selectionRequest: Int,
    viewport: MapViewport,
    onSelectPoint: (PointEntity) -> Unit,
    onLongPressPoint: (PointEntity) -> Unit,
    onEditPointFromMap: (PointEntity) -> Unit,
    isActive: Boolean,
    zoomBehavior: ZoomButtonBehavior,
    markerScale: Float,
    mapAccessPolicy: MapTileAccessPolicy,
    mapTileSourceId: String,
    onMapTileSourceChange: (String) -> Unit,
    onResolveCenterLocation: ((GeoPoint?) -> Unit) -> Unit,
    scaffoldState: BottomSheetScaffoldState,
    onCenterRequest: (() -> Unit)? = null,
    centerResult: CenterLocationResult? = null,
    onCenterResultConsumed: (String) -> Unit = {}
) {
    BottomSheetScaffold(
        scaffoldState = scaffoldState,
        sheetPeekHeight = 72.dp,
        sheetContent = {
            Column(modifier = Modifier.padding(8.dp)) {
                Text(text = stringResource(R.string.tab_list))
                Spacer(modifier = Modifier.height(8.dp))
                ListScreen(
                    points = points,
                    onSelect = onSelectPoint,
                    onLongPress = onLongPressPoint
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            MapScreen(
                points = points,
                selectedPointId = selectedPointId,
                selectionRequest = selectionRequest,
                viewport = viewport,
                onEditPoint = onEditPointFromMap,
                isActive = isActive,
                zoomBehavior = zoomBehavior,
                markerScale = markerScale,
                mapAccessPolicy = mapAccessPolicy,
                mapTileSourceId = mapTileSourceId,
                onMapTileSourceChange = onMapTileSourceChange,
                onResolveCenterLocation = onResolveCenterLocation,
                onCenterRequest = onCenterRequest,
                centerResult = centerResult,
                onCenterResultConsumed = onCenterResultConsumed
            )
        }
    }
}

@Composable
internal fun ZipExportOptionsDialog(
    includePoints: Boolean,
    includeTags: Boolean,
    includeSensors: Boolean,
    includePhotos: Boolean,
    onIncludePointsChange: (Boolean) -> Unit,
    onIncludeTagsChange: (Boolean) -> Unit,
    onIncludeSensorsChange: (Boolean) -> Unit,
    onIncludePhotosChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val canExport = includePoints

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_zip_options_title)) },
        text = {
            Column {
                Row {
                    Checkbox(
                        checked = includePoints,
                        onCheckedChange = onIncludePointsChange
                    )
                    Text(stringResource(R.string.export_zip_option_points))
                }
                Row {
                    Checkbox(
                        checked = includeTags,
                        onCheckedChange = onIncludeTagsChange
                    )
                    Text(stringResource(R.string.export_zip_option_tags))
                }
                Row {
                    Checkbox(
                        checked = includeSensors,
                        onCheckedChange = onIncludeSensorsChange
                    )
                    Text(stringResource(R.string.export_zip_option_sensors))
                }
                Row {
                    Checkbox(
                        checked = includePhotos,
                        onCheckedChange = onIncludePhotosChange,
                        enabled = includePoints
                    )
                    Text(stringResource(R.string.export_zip_option_photos))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = canExport
            ) {
                Text(stringResource(R.string.action_export_zip))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

enum class NetworkStatus { WIFI, CELLULAR, NONE }

@Composable
internal fun observeNetworkStatus(context: Context): State<NetworkStatus> {
    val state = remember { mutableStateOf(getNetworkStatus(context)) }
    DisposableEffect(context) {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                state.value = getNetworkStatus(context)
            }

            override fun onLost(network: Network) {
                state.value = getNetworkStatus(context)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                state.value = when {
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkStatus.WIFI
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkStatus.CELLULAR
                    networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> resolveVpnNetworkStatus(connectivityManager)
                    else -> NetworkStatus.NONE
                }
            }
        }
        connectivityManager.registerDefaultNetworkCallback(callback)
        onDispose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }
    return state
}

@Suppress("DEPRECATION")
private fun resolveVpnNetworkStatus(connectivityManager: ConnectivityManager): NetworkStatus {
    val underlying = connectivityManager.allNetworks.find { network ->
        val capabilities = connectivityManager.getNetworkCapabilities(network)
        capabilities != null &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
    if (underlying != null) {
        val capabilities = connectivityManager.getNetworkCapabilities(underlying)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            return NetworkStatus.WIFI
        }
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) {
            return NetworkStatus.CELLULAR
        }
    }
    return NetworkStatus.CELLULAR
}

private fun getNetworkStatus(context: Context): NetworkStatus {
    val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivityManager.activeNetwork ?: return NetworkStatus.NONE
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return NetworkStatus.NONE
    return when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkStatus.WIFI
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkStatus.CELLULAR
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> resolveVpnNetworkStatus(connectivityManager)
        else -> NetworkStatus.NONE
    }
}

/**
 * Empties the osmdroid tile cache. The SQLite cache file is shared through a static handle that a live tile
 * provider may hold open, so its rows are purged instead of deleting the file underneath that handle.
 */
internal data class TileCacheClearResult(
    /** The SQLite tile rows (where downloaded areas live) were removed. */
    val purged: Boolean,
    val filesDeleted: Boolean
) {
    val complete: Boolean get() = purged && filesDeleted
}

internal fun clearOsmdroidTileCache(): TileCacheClearResult {
    val config = Configuration.getInstance()
    val purged = runCatching { SqlTileWriter().purgeCache() }.getOrDefault(false)
    val cacheDirs = listOfNotNull(
        config.osmdroidTileCache,
        config.osmdroidBasePath?.let { File(it, "tiles") }
    ).distinctBy { it.absolutePath }
    val deleted = runCatching {
        cacheDirs.all { dir ->
            dir.listFiles().orEmpty()
                .filterNot { it.name.startsWith(SqlTileWriter.DATABASE_FILENAME) }
                .all { it.deleteRecursively() }
        }
    }.getOrDefault(false)
    return TileCacheClearResult(purged = purged, filesDeleted = deleted)
}

/** Camera/document pickers can be missing (kiosk, managed profiles); report instead of crashing. */
internal fun <I> ActivityResultLauncher<I>.launchOrElse(input: I, onNoHandler: () -> Unit): Boolean =
    try {
        launch(input)
        true
    } catch (_: ActivityNotFoundException) {
        onNoHandler()
        false
    }

@Composable
internal fun DeleteConfirmationDialog(message: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_delete_title)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

/** The next step towards enabling Quick Add, judged by the current permissions. */
internal fun resolveQuickAddEnableAction(context: Context): QuickAddEnableAction = resolveQuickAddEnableAction(
    notificationPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
    notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled(),
    preciseLocationGranted = context.hasPreciseLocationPermission(),
    coarseLocationGranted = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
)

/** Blocks other file actions while one runs; short tasks finish before it appears. */
@Composable
internal fun FileTaskProgressDialog() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(400L)
        visible = true
    }
    if (!visible) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.file_task_running_title)) },
        text = {
            Column {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(16.dp))
                Text(stringResource(R.string.file_task_running_message))
            }
        },
        confirmButton = {}
    )
}

/**
 * Android 15+ draws the app behind transparent system bars and keeps their icons light by default, which hides
 * them on the light theme. The in-app theme can differ from the system's, so resources cannot decide this.
 */
@Composable
internal fun SystemBarIconColors(darkTheme: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
    val activity = LocalActivity.current ?: return
    val view = LocalView.current
    LaunchedEffect(activity, view, darkTheme) {
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }
}
