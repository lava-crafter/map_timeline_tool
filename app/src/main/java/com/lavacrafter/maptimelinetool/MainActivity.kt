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
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.SheetValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FabPosition
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lavacrafter.maptimelinetool.createPendingPointPhotoFile
import com.lavacrafter.maptimelinetool.deletePointPhotoFile
import com.lavacrafter.maptimelinetool.resolvePointPhotoFile
import com.lavacrafter.maptimelinetool.toStoredPhotoPath
import com.lavacrafter.maptimelinetool.data.toDomain
import com.lavacrafter.maptimelinetool.data.toUi
import com.lavacrafter.maptimelinetool.export.CsvExporter
import com.lavacrafter.maptimelinetool.export.CsvImporter
import com.lavacrafter.maptimelinetool.export.GeoJsonExporter
import com.lavacrafter.maptimelinetool.export.FullBackupAssembler
import com.lavacrafter.maptimelinetool.export.KmlExporter
import com.lavacrafter.maptimelinetool.export.KmzExporter
import com.lavacrafter.maptimelinetool.export.RestoreState
import com.lavacrafter.maptimelinetool.export.ZipExporter
import com.lavacrafter.maptimelinetool.ui.ExportSelection
import com.lavacrafter.maptimelinetool.ui.ExportKind
import com.lavacrafter.maptimelinetool.ui.ExportScreens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import com.lavacrafter.maptimelinetool.ui.AboutScreen
import com.lavacrafter.maptimelinetool.ui.AddPointDialog
import com.lavacrafter.maptimelinetool.ui.AppViewModel
import com.lavacrafter.maptimelinetool.ui.FileTaskKind
import com.lavacrafter.maptimelinetool.ui.FileTaskResult
import com.lavacrafter.maptimelinetool.ui.FileTaskState
import com.lavacrafter.maptimelinetool.ui.EditPointDialog
import com.lavacrafter.maptimelinetool.ui.EditTagDialog
import com.lavacrafter.maptimelinetool.ui.ListScreen
import com.lavacrafter.maptimelinetool.ui.MapCachePolicy
import com.lavacrafter.maptimelinetool.ui.TagDetailScreen
import com.lavacrafter.maptimelinetool.ui.TagListScreen
import com.lavacrafter.maptimelinetool.ui.TagSelectionDialog
import com.lavacrafter.maptimelinetool.ui.SettingsRoute
import com.lavacrafter.maptimelinetool.ui.SettingsRouteSaver
import com.lavacrafter.maptimelinetool.ui.SettingsScreen
import com.lavacrafter.maptimelinetool.ui.SettingsStore
import com.lavacrafter.maptimelinetool.ui.SettingsViewModel
import com.lavacrafter.maptimelinetool.ui.downloadTileSourceById
import com.lavacrafter.maptimelinetool.ui.ZoomButtonBehavior
import com.lavacrafter.maptimelinetool.ui.resolveMapTileAccessPolicy
import com.lavacrafter.maptimelinetool.ui.applyLanguagePreference
import com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveQuality
import com.lavacrafter.maptimelinetool.notification.ACTION_QUICK_ADD
import com.lavacrafter.maptimelinetool.notification.syncQuickAddNotification
import com.lavacrafter.maptimelinetool.quickadd.QuickAddEnableAction
import com.lavacrafter.maptimelinetool.quickadd.resolveQuickAddEnableAction
import com.lavacrafter.maptimelinetool.ui.theme.MapTimelineToolTheme
import kotlinx.coroutines.launch
import java.io.IOException
import com.lavacrafter.maptimelinetool.ui.PointWriteState
import com.lavacrafter.maptimelinetool.ui.isLocatedAfterEvent
import com.lavacrafter.maptimelinetool.text.formatPointTimestamp
import com.lavacrafter.maptimelinetool.ui.PointWriteRequest
import com.lavacrafter.maptimelinetool.ui.LocationAction
import com.lavacrafter.maptimelinetool.ui.LocationPermissionRequest
import com.lavacrafter.maptimelinetool.ui.LocationPermissionRequestSaver
import com.lavacrafter.maptimelinetool.ui.ExportSelectionSaver
import com.lavacrafter.maptimelinetool.ui.matchLocationPermissionResult
import com.lavacrafter.maptimelinetool.ui.canAdvanceAutoSave
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : AppCompatActivity() {
    private val graph by lazy { applicationContext.appGraph() }
    private val viewModel: AppViewModel by viewModels {
        AppViewModel.factory(application, graph)
    }
    private val settingsViewModel: SettingsViewModel by viewModels {
        SettingsViewModel.factory(application, graph.settingsManagementUseCase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settingsUseCase = graph.settingsManagementUseCase

        applyLanguagePreference(settingsUseCase.getLanguagePreference().toUi())

        setContent {
            val settingsState by settingsViewModel.uiState.collectAsState()
            val isSystemDark = isSystemInDarkTheme()
            MapTimelineToolTheme(darkTheme = if (settingsState.followSystemTheme) isSystemDark else settingsState.isDarkTheme) {
                val context = LocalContext.current
                val resources = LocalResources.current
                var showTagPickerForAdd by remember { mutableStateOf(false) }
                var showTagPickerForEdit by remember { mutableStateOf(false) }
                var showMapDownload by rememberSaveable { mutableStateOf(false) }
                var showExportFlow by rememberSaveable { mutableStateOf(false) }
                var showZipExportOptions by rememberSaveable { mutableStateOf(false) }
                var settingsRoute by rememberSaveable(stateSaver = SettingsRouteSaver) { mutableStateOf<SettingsRoute>(SettingsRoute.Main) }
                var newPointSelectedTagIds by rememberSaveable { mutableStateOf<Set<Long>>(emptySet()) }
                var showPinLimitDialog by remember { mutableStateOf(false) }
                var showExitDialog by remember { mutableStateOf(false) }
                var newPointTitle by rememberSaveable { mutableStateOf("") }
                var newPointNote by rememberSaveable { mutableStateOf("") }
                var pendingAddPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
                var replacedAddPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
                var pendingAddPhotoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
                var initializedAddTimestamp by rememberSaveable { mutableStateOf<Long?>(null) }
                val pointWrites = requireNotNull(viewModel.pointWrites)
                val pointWriteState by pointWrites.state.collectAsState()
                val pendingManualSaveConfirmation = pointWriteState as? PointWriteState.ConfirmLocation
                val addSaveInProgress = when (pointWriteState) {
                    is PointWriteState.Running -> true
                    is PointWriteState.Success -> true
                    is PointWriteState.Failure -> true
                    else -> false
                }
                val editWriteInProgress = pointWriteState != PointWriteState.Idle
                var tagWriteInProgress by remember { mutableStateOf(false) }
                var cacheClearInProgress by remember { mutableStateOf(false) }
                var showClearCacheConfirm by rememberSaveable { mutableStateOf(false) }
                var pendingLocationRequest by rememberSaveable(stateSaver = LocationPermissionRequestSaver) { mutableStateOf<LocationPermissionRequest?>(null) }
                var foregroundPermissionRequestId by rememberSaveable { mutableStateOf<String?>(null) }
                var notificationPermissionRequestId by rememberSaveable { mutableStateOf<String?>(null) }
                var settingsPermissionRequestId by rememberSaveable { mutableStateOf<String?>(null) }
                var centerTarget by rememberSaveable { mutableStateOf<String?>(null) }
                val centerResult by viewModel.centerResult.collectAsState()
                val quickEntryRequest by viewModel.quickEntryRequest.collectAsState()
                var remainingSeconds by rememberSaveable { mutableStateOf(settingsState.timeoutSeconds) }
                var isCountdownPaused by rememberSaveable { mutableStateOf(false) }
                var lastTypingTime by remember { mutableStateOf<Long?>(null) }
                val scaffoldState = rememberBottomSheetScaffoldState()
                val sheetState = scaffoldState.bottomSheetState
                var tab by rememberSaveable { mutableStateOf(0) }
                var showAbout by rememberSaveable { mutableStateOf(false) }
                var showDialog by rememberSaveable { mutableStateOf(false) }
                var pendingTimestamp by rememberSaveable { mutableStateOf<Long?>(null) }
                var selectedPointId by rememberSaveable { mutableStateOf<Long?>(null) }
                val pointsState = viewModel.points.collectAsState().value
                var editingPointId by rememberSaveable { mutableStateOf<Long?>(null) }
                val editingPoint = pointsState.firstOrNull { it.id == editingPointId }
                var initializedEditingPointId by rememberSaveable { mutableStateOf<Long?>(null) }
                var editingDraftTitle by rememberSaveable { mutableStateOf<String?>(null) }
                var editingDraftNote by rememberSaveable { mutableStateOf<String?>(null) }
                var editingPointTagIds by rememberSaveable { mutableStateOf<Set<Long>>(emptySet()) }
                var editingPointPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
                var editingCaptureCandidatePhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
                var editingCapturePointId by rememberSaveable { mutableStateOf<Long?>(null) }
                var pendingEditPhotoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
                // Save IDs and resolve against the live tag list, so recreation keeps the screen and a renamed or
                // deleted tag is never shown from a stale copy.
                val tagsState = viewModel.tags.collectAsState().value
                var editingTagId by rememberSaveable { mutableStateOf<Long?>(null) }
                var selectedTagId by rememberSaveable { mutableStateOf<Long?>(null) }
                var confirmDeletePointId by rememberSaveable { mutableStateOf<Long?>(null) }
                var confirmDeleteTagId by rememberSaveable { mutableStateOf<Long?>(null) }
                val editingTag = editingTagId?.let { id -> tagsState.firstOrNull { it.id == id } }
                val selectedTag = selectedTagId?.let { id -> tagsState.firstOrNull { it.id == id } }

                val recordRecentTag: (Long) -> Unit = { tagId ->
                    settingsViewModel.addRecentTagId(tagId)
                }
                val toggleDefaultTag: (Long) -> Unit = { tagId ->
                    settingsViewModel.toggleDefaultTag(tagId)
                }
                val toggleNewPointTag: (Long) -> Unit = { tagId ->
                    if (!addSaveInProgress) {
                        newPointSelectedTagIds = if (newPointSelectedTagIds.contains(tagId)) {
                            newPointSelectedTagIds - tagId
                        } else {
                            recordRecentTag(tagId)
                            newPointSelectedTagIds + tagId
                        }
                    }
                }
                val onUserTyping = {
                    lastTypingTime = System.currentTimeMillis()
                    isCountdownPaused = true
                }

                val scope = rememberCoroutineScope()
                val clearMapCache: () -> Unit = {
                    if (!cacheClearInProgress) {
                        cacheClearInProgress = true
                        scope.launch {
                            val result = try {
                                withContext(Dispatchers.IO) { clearOsmdroidTileCache() }
                            } finally {
                                cacheClearInProgress = false
                            }
                            // Downloaded areas live in the purged SQLite rows; once those are gone the area records
                            // would advertise offline coverage that no longer exists, even if a file delete failed.
                            if (result.purged) settingsViewModel.clearDownloadedAreas()
                            val messageRes = if (result.complete) R.string.toast_cache_cleared else R.string.toast_cache_clear_failed
                            Toast.makeText(context, resources.getString(messageRes), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                fun showNoAppToast() {
                    Toast.makeText(context, context.getString(R.string.toast_no_app_available), Toast.LENGTH_SHORT).show()
                }
                val showPhotoActionFailure: (PointPhotoExternalActionResult, Boolean) -> Unit = { result, isShare ->
                    val message = when (result) {
                        PointPhotoExternalActionResult.LAUNCHED -> null
                        PointPhotoExternalActionResult.PHOTO_UNAVAILABLE -> context.getString(R.string.toast_photo_unavailable)
                        PointPhotoExternalActionResult.NO_HANDLER -> context.getString(
                            if (isShare) R.string.toast_photo_share_failed else R.string.toast_no_photo_viewer
                        )
                    }
                    message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                }
                val viewPhoto: (String?) -> Unit = { photoPath ->
                    showPhotoActionFailure(launchPointPhotoViewer(context, photoPath), false)
                }
                val sharePhoto: (String?) -> Unit = { photoPath ->
                    showPhotoActionFailure(
                        launchPointPhotoShare(
                            context,
                            photoPath,
                            context.getString(R.string.photo_share_chooser_title)
                        ),
                        true
                    )
                }
                // Save only the request, never an unbounded List<Point> in the Activity state Bundle.
                var pendingExportKind by rememberSaveable { mutableStateOf<String?>(null) }
                // Exports save the selection (a flag, tag, time range or the user's manual picks) and resolve rows at
                // write time: no full ID list in the Bundle, and no dependency on the possibly still-empty UI snapshot.
                var pendingExportFilter by rememberSaveable(stateSaver = ExportSelectionSaver) { mutableStateOf<ExportSelection?>(null) }
                var pendingExportAllPoints by rememberSaveable { mutableStateOf(false) }
                var pendingImportKind by rememberSaveable { mutableStateOf<String?>(null) }
                var pendingExportSelection by rememberSaveable(stateSaver = ExportSelectionSaver) { mutableStateOf<ExportSelection?>(null) }
                val fileTaskState by viewModel.fileTasks.state.collectAsState()
                var zipIncludePoints by rememberSaveable { mutableStateOf(true) }
                var zipIncludeTags by rememberSaveable { mutableStateOf(true) }
                var zipIncludeSensors by rememberSaveable { mutableStateOf(true) }
                var zipIncludePhotos by rememberSaveable { mutableStateOf(true) }
                val networkStatus by observeNetworkStatus(context)
                fun clearExportRequest() {
                    pendingExportKind = null
                    pendingExportFilter = null
                    pendingExportAllPoints = false
                }
                fun canStartFileTask(): Boolean = pendingExportKind == null && fileTaskState == FileTaskState.Idle
                fun beginExport(kind: ExportFileKind, filter: ExportSelection? = null, allPoints: Boolean = false) {
                    check(pendingExportKind == null) { "Export already in progress" }
                    pendingExportFilter = filter
                    pendingExportAllPoints = allPoints
                    pendingExportKind = kind.name
                }
                val addPhotoLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.TakePicture()
                ) { isSuccess ->
                    val photoPath = pendingAddPhotoPath
                    if (!isSuccess || !showDialog || pendingTimestamp == null || photoPath == null) {
                        scope.launch(Dispatchers.IO) {
                            graph.photoCommitGuard.withLock {
                                if (photoPath != null && runCatching {
                                        graph.pointRepositoryGateway.isPhotoReferenced(photoPath)
                                    }.getOrDefault(true) == false) {
                                    deletePointPhotoFile(context, photoPath)
                                }
                            }
                        }
                        pendingAddPhotoPath = if (showDialog && pendingTimestamp != null) replacedAddPhotoPath else null
                    } else {
                        val obsoletePath = replacedAddPhotoPath
                        scope.launch(Dispatchers.IO) {
                            graph.photoCommitGuard.withLock {
                                if (obsoletePath != null && runCatching {
                                        graph.pointRepositoryGateway.isPhotoReferenced(obsoletePath)
                                    }.getOrDefault(true) == false) {
                                    deletePointPhotoFile(context, obsoletePath)
                                }
                            }
                        }
                    }
                    replacedAddPhotoPath = null
                    pendingAddPhotoUri = null
                }
                fun exportToDocument(uri: Uri?, kind: ExportFileKind) {
                    val requestMatches = pendingExportKind == kind.name
                    val filter = pendingExportFilter
                    val allPoints = pendingExportAllPoints
                    val zipOptions = ZipExporter.ExportOptions(zipIncludePoints, zipIncludeTags, zipIncludeSensors, zipIncludePhotos)
                    clearExportRequest()
                    if (uri == null || !requestMatches) return
                    // Captured into a ViewModel-scoped task: use only the application context, never the Activity.
                    val appContext = context.applicationContext
                    val appVersion = packageManager.getPackageInfo(packageName, 0).versionName
                    val started = viewModel.fileTasks.start(FileTaskKind.EXPORT) {
                        val count = writeCreatedDocument(appContext, uri) { output ->
                            val repository = appContext.appGraph().pointRepositoryGateway
                            val ids = filter?.let { resolveExportSelectionIds(repository, it.kind) }.orEmpty()
                            val pending = buildExportPayload(repository, kind, ids, allPoints, zipOptions)
                            val pointTagNameMap = if (kind != ExportFileKind.CSV && kind != ExportFileKind.ZIP) {
                                buildPointTagNameMap(repository, pending.points)
                            } else {
                                emptyMap()
                            }
                            when (kind) {
                                ExportFileKind.CSV -> CsvExporter.writeCsv(pending.points, output)
                                ExportFileKind.GEOJSON -> GeoJsonExporter.writeGeoJson(
                                    points = pending.points,
                                    outputStream = output,
                                    includeSensors = true,
                                    pointTagNamesByPointId = pointTagNameMap,
                                    photoRelPathResolver = { null }
                                )
                                ExportFileKind.KML -> KmlExporter.writeKml(
                                    points = pending.points,
                                    outputStream = output,
                                    includeSensors = true,
                                    pointTagNamesByPointId = pointTagNameMap,
                                    photoRelPathResolver = { null }
                                )
                                ExportFileKind.KMZ -> KmzExporter.export(
                                    points = pending.points,
                                    outputStream = output,
                                    resolvePhotoFile = { photoPath -> resolvePointPhotoFile(appContext, photoPath) },
                                    includeSensors = true,
                                    includePhotos = true,
                                    pointTagNamesByPointId = pointTagNameMap
                                )
                                ExportFileKind.ZIP -> pending.writeOrdinaryZip(
                                    outputStream = output,
                                    resolvePhotoFile = { photoPath -> resolvePointPhotoFile(appContext, photoPath) },
                                    appVersion = appVersion
                                )
                            }
                            pending.points.size
                        }
                        FileTaskResult.Exported(count)
                    }
                    if (!started) {
                        Toast.makeText(context, context.getString(R.string.toast_export_failed), Toast.LENGTH_SHORT).show()
                    }
                }
                val exportCsvLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("text/csv")
                ) { uri -> exportToDocument(uri, ExportFileKind.CSV) }
                val exportGeoJsonLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/geo+json")
                ) { uri -> exportToDocument(uri, ExportFileKind.GEOJSON) }
                val exportKmlLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/vnd.google-earth.kml+xml")
                ) { uri -> exportToDocument(uri, ExportFileKind.KML) }
                val exportKmzLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/vnd.google-earth.kmz")
                ) { uri -> exportToDocument(uri, ExportFileKind.KMZ) }
                val exportZipLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/zip")
                ) { uri -> exportToDocument(uri, ExportFileKind.ZIP) }
                val importCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (pendingImportKind != "CSV") {
                        pendingImportKind = null
                        return@rememberLauncherForActivityResult
                    }
                    pendingImportKind = null
                    if (uri == null) return@rememberLauncherForActivityResult
                    val appContext = context.applicationContext
                    // The task outlives this Activity; capture the ViewModel, never the Activity.
                    val appViewModel = viewModel
                    val started = appViewModel.fileTasks.start(FileTaskKind.CSV_IMPORT) {
                        val parsed = withContext(Dispatchers.IO) {
                            appContext.contentResolver.openInputStream(uri)?.use { input ->
                                CsvImporter.parseOrdinaryCsv(CsvImporter.strictUtf8Reader(input))
                            } ?: throw IOException("Failed to open CSV import")
                        }
                        val result = appViewModel.importPoints(parsed.points)
                        FileTaskResult.CsvImported(result.imported, parsed.skipped, parsed.warnings, result.duplicates)
                    }
                    if (!started) {
                        Toast.makeText(context, context.getString(R.string.toast_import_failed), Toast.LENGTH_SHORT).show()
                    }
                }
                val importZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (pendingImportKind != "ZIP") {
                        pendingImportKind = null
                        return@rememberLauncherForActivityResult
                    }
                    pendingImportKind = null
                    if (uri == null) return@rememberLauncherForActivityResult
                    viewModel.restoreZip(uri, graph.zipRestoreCoordinator)
                }

                (fileTaskState as? FileTaskState.Done)?.takeIf { it.result is FileTaskResult.CsvImported }?.let { done ->
                    val summary = done.result as FileTaskResult.CsvImported
                    // The result stays pending until dismissed, so recreation re-shows rather than loses it.
                    AlertDialog(
                        onDismissRequest = { viewModel.fileTasks.acknowledge(done) },
                        title = { Text(stringResource(R.string.action_import_csv)) },
                        text = {
                            Column {
                                Text(stringResource(R.string.csv_import_summary, summary.imported, summary.skipped))
                                if (summary.duplicates > 0) {
                                    Text(stringResource(R.string.csv_import_duplicates, summary.duplicates))
                                }
                                summary.warnings.forEach { warning ->
                                    val reason = when (warning.reason) {
                                        CsvImporter.SkipReason.INVALID_COORDINATES -> R.string.csv_invalid_coordinates
                                        CsvImporter.SkipReason.INVALID_TIMESTAMP -> R.string.csv_invalid_timestamp
                                        CsvImporter.SkipReason.INVALID_TEXT_ENCODING -> R.string.csv_invalid_text_encoding
                                    }
                                    Text(stringResource(R.string.csv_skipped_row, warning.row, stringResource(reason)))
                                }
                                if (summary.skipped > summary.warnings.size) {
                                    Text(stringResource(R.string.csv_more_skipped_rows, summary.skipped - summary.warnings.size))
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { viewModel.fileTasks.acknowledge(done) }) { Text(stringResource(R.string.action_ok)) }
                        }
                    )
                }

                val restoreState by viewModel.restoreState.collectAsState()
                if (restoreState == RestoreState.Validating || restoreState == RestoreState.Restoring ||
                    restoreState == RestoreState.Finalizing) {
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text(stringResource(R.string.restore_in_progress)) },
                        text = { Text(stringResource(if (restoreState == RestoreState.Finalizing)
                            R.string.restore_finalizing else R.string.restore_validating)) },
                        confirmButton = {
                            if (restoreState != RestoreState.Finalizing) {
                                TextButton(onClick = viewModel::cancelRestore) {
                                    Text(stringResource(android.R.string.cancel))
                                }
                            }
                        }
                    )
                }
                LaunchedEffect(restoreState) {
                    when (val result = restoreState) {
                        is RestoreState.Success -> {
                            settingsViewModel.reloadFromStore()
                            applyLanguagePreference(settingsViewModel.uiState.value.languagePreference)
                            Toast.makeText(context, context.getString(R.string.toast_import_success, result.points), Toast.LENGTH_SHORT).show()
                        }
                        is RestoreState.SuccessWithWarning -> {
                            settingsViewModel.reloadFromStore()
                            if (!result.settingsNotApplied) {
                                applyLanguagePreference(settingsViewModel.uiState.value.languagePreference)
                            }
                            val message = listOfNotNull(
                                context.getString(if (result.settingsNotApplied) R.string.toast_restore_settings_warning
                                    else R.string.toast_import_success, result.points),
                                if (result.photoCleanupPending) context.getString(R.string.toast_restore_cleanup_warning) else null
                            ).joinToString("\n")
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                        is RestoreState.Failure -> {
                            Log.e("MainActivity", "ZIP restore failed: ${result.reason}")
                            Toast.makeText(context, context.getString(R.string.toast_import_failed), Toast.LENGTH_SHORT).show()
                        }
                        else -> return@LaunchedEffect
                    }
                    viewModel.acknowledgeRestoreResult()
                }

                var onQuickAddEnableRequest: () -> Unit = {}
                var dispatchLocationRequest: (LocationPermissionRequest) -> Unit = {}
                val appSettingsPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) {
                    val request = pendingLocationRequest
                    val id = settingsPermissionRequestId
                    settingsPermissionRequestId = null
                    pendingLocationRequest = null
                    if (request != null && request.id == id && request.action == LocationAction.QUICK_ADD_ENABLE &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                        (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED)) {
                        onQuickAddEnableRequest()
                    }
                }
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    val request = pendingLocationRequest
                    val id = notificationPermissionRequestId
                    notificationPermissionRequestId = null
                    pendingLocationRequest = null
                    if (granted && id != null && request?.id == id && request.action == LocationAction.QUICK_ADD_ENABLE) {
                        onQuickAddEnableRequest()
                    } else {
                        settingsViewModel.setQuickAddNotificationEnabled(false)
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_quick_add_notification_permission_denied),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                val audioPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        settingsViewModel.setNoiseEnabled(true)
                    } else {
                        settingsViewModel.setNoiseEnabled(false)
                        Toast.makeText(context, context.getString(R.string.toast_noise_permission_denied), Toast.LENGTH_SHORT).show()
                    }
                }
                val locationPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { grants ->
                    val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                    val request = pendingLocationRequest
                    val id = foregroundPermissionRequestId
                    foregroundPermissionRequestId = null
                    pendingLocationRequest = null
                    val matched = matchLocationPermissionResult(request, id, granted)
                    if (matched != null) {
                        dispatchLocationRequest(matched)
                    } else if (!granted) {
                        Toast.makeText(context, context.getString(R.string.toast_permission_denied), Toast.LENGTH_SHORT).show()
                    }
                }

                // Re-sync on every resume too: Android 14+ lets users swipe the ongoing notification away, and
                // background-location / notification permissions are usually granted in system settings.
                val lifecycleOwner = LocalLifecycleOwner.current
                LaunchedEffect(settingsState.quickAddNotificationEnabled, lifecycleOwner) {
                    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        context.syncQuickAddNotification(settingsState.quickAddNotificationEnabled)
                    }
                }

                fun deletePhotoOnIo(path: String?) {
                    scope.launch(Dispatchers.IO) {
                        graph.photoCommitGuard.withLock {
                            if (path != null && runCatching {
                                    graph.pointRepositoryGateway.isPhotoReferenced(path)
                                }.getOrDefault(true) == false) {
                                deletePointPhotoFile(context, path)
                            }
                        }
                    }
                }
                val editPhotoLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.TakePicture()
                ) { isSuccess ->
                    val capturedPath = editingCaptureCandidatePhotoPath
                    val capturedPointId = editingCapturePointId
                    // Clear the saveable pending markers synchronously: if the validation coroutine below is
                    // cancelled by recreation, a restored non-null pendingEditPhotoUri would lock the dialog.
                    editingCaptureCandidatePhotoPath = null
                    editingCapturePointId = null
                    pendingEditPhotoUri = null
                    scope.launch {
                        val validPoint = if (isSuccess && capturedPath != null && capturedPointId != null &&
                            editingPointId == capturedPointId) {
                            withContext(Dispatchers.IO) {
                                runCatching { viewModel.getPointById(capturedPointId) }.getOrNull()
                            }
                        } else null
                        if (validPoint != null && editingPointId == capturedPointId) {
                            val previousUnsavedPath = editingPointPhotoPath
                            editingPointPhotoPath = capturedPath
                            if (previousUnsavedPath != validPoint.photoPath && previousUnsavedPath != capturedPath) {
                                deletePhotoOnIo(previousUnsavedPath)
                            }
                        } else {
                            deletePhotoOnIo(capturedPath)
                        }
                    }
                }
                fun photoOptions() = PhotoPersistOptions(settingsState.photoLosslessEnabled,
                    settingsState.photoCompressFormat, settingsState.photoCompressQuality)
                fun hasLocationPermission(): Boolean {
                    return ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                }

                fun hasPreciseLocationPermission(): Boolean {
                    return ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                }

                fun hasBackgroundLocationPermission(): Boolean {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        return true
                    }
                    return ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_BACKGROUND_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                }

                fun openAppSettings() {
                    appSettingsPermissionLauncher.launchOrElse(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                    ) {
                        // No result callback will arrive to release the pending request; without this every later
                        // location action would see it as still in flight and return early.
                        settingsPermissionRequestId = null
                        pendingLocationRequest = null
                        showNoAppToast()
                    }
                }

                fun requestLocationPermission() {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }

                onQuickAddEnableRequest = {
                    // Do not overwrite an unrelated permission window's metadata.
                    if (pendingLocationRequest != null) {
                        Unit
                    } else {
                    if (pendingLocationRequest == null) pendingLocationRequest = LocationPermissionRequest(LocationAction.QUICK_ADD_ENABLE)
                    when (
                        resolveQuickAddEnableAction(
                            sdkInt = Build.VERSION.SDK_INT,
                            notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) == PackageManager.PERMISSION_GRANTED,
                            preciseLocationGranted = hasPreciseLocationPermission(),
                            coarseLocationGranted = hasLocationPermission(),
                            backgroundLocationGranted = hasBackgroundLocationPermission()
                        )
                    ) {
                        QuickAddEnableAction.ENABLE -> {
                            pendingLocationRequest = null
                            settingsViewModel.setQuickAddNotificationEnabled(true)
                        }
                        QuickAddEnableAction.REQUEST_NOTIFICATION_PERMISSION -> {
                            settingsViewModel.setQuickAddNotificationEnabled(false)
                            settingsViewModel.setQuickAddNotificationPermissionRequested(true)
                            notificationPermissionRequestId = pendingLocationRequest?.id
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        QuickAddEnableAction.REQUEST_FOREGROUND_LOCATION_PERMISSION -> {
                            settingsViewModel.setQuickAddNotificationEnabled(false)
                            foregroundPermissionRequestId = pendingLocationRequest?.id
                            requestLocationPermission()
                        }
                        QuickAddEnableAction.OPEN_SETTINGS_FOR_PRECISE_LOCATION -> {
                            settingsViewModel.setQuickAddNotificationEnabled(false)
                            Toast.makeText(
                                context,
                                context.getString(R.string.toast_quick_add_precise_permission_required),
                                Toast.LENGTH_SHORT
                            ).show()
                            settingsPermissionRequestId = pendingLocationRequest?.id
                            openAppSettings()
                        }
                        QuickAddEnableAction.OPEN_SETTINGS_FOR_BACKGROUND_LOCATION -> {
                            settingsViewModel.setQuickAddNotificationEnabled(false)
                            Toast.makeText(
                                context,
                                context.getString(R.string.toast_quick_add_background_permission_required),
                                Toast.LENGTH_SHORT
                            ).show()
                            settingsPermissionRequestId = pendingLocationRequest?.id
                            openAppSettings()
                        }
                    }
                    }
                }

                fun resetPendingAddDialogState(clearPendingPhoto: Boolean = false) {
                    if (clearPendingPhoto) {
                        val pathToDelete = pendingAddPhotoPath
                        val replacedPath = replacedAddPhotoPath
                        pendingAddPhotoPath = null
                        replacedAddPhotoPath = null
                        pendingAddPhotoUri = null
                        deletePhotoOnIo(pathToDelete)
                        if (replacedPath != pathToDelete) deletePhotoOnIo(replacedPath)
                    } else {
                        pendingAddPhotoPath = null
                        replacedAddPhotoPath = null
                        pendingAddPhotoUri = null
                    }
                    showDialog = false
                    pendingTimestamp = null
                    initializedAddTimestamp = null
                    newPointSelectedTagIds = emptySet()
                    showTagPickerForAdd = false
                    remainingSeconds = settingsState.timeoutSeconds
                    isCountdownPaused = false
                    lastTypingTime = null
                    newPointTitle = ""
                    newPointNote = ""
                }

                fun saveToastRes(quality: LocationSaveQuality, autoSaved: Boolean): Int {
                    return when (quality) {
                        LocationSaveQuality.PRECISE_FRESH -> {
                            if (autoSaved) R.string.toast_point_auto_saved else R.string.toast_point_added
                        }
                        LocationSaveQuality.FRESH_BUT_LOW_ACCURACY -> {
                            if (autoSaved) R.string.toast_point_auto_saved_approximate else R.string.toast_point_added_approximate
                        }
                        LocationSaveQuality.LAST_KNOWN_RECENT -> {
                            if (autoSaved) R.string.toast_point_auto_saved_last_known else R.string.toast_point_added_last_known
                        }
                        LocationSaveQuality.LAST_KNOWN_STALE -> {
                            if (autoSaved) R.string.toast_point_auto_saved_stale else R.string.toast_point_added_stale
                        }
                        LocationSaveQuality.UNAVAILABLE -> {
                            if (autoSaved) R.string.toast_auto_save_location_failed else R.string.toast_location_unavailable_save_failed
                        }
                    }
                }

                dispatchLocationRequest = { request ->
                    when (request.action) {
                        LocationAction.NEW_POINT -> if (!showDialog && pointWriteState == PointWriteState.Idle) {
                            pendingTimestamp = request.eventTimeMs
                            newPointSelectedTagIds = settingsState.defaultTagIds
                            showDialog = true
                            pointWrites.locateDraft(request.eventTimeMs)
                        }
                        LocationAction.MAP_CENTER, LocationAction.DOWNLOAD_CENTER -> {
                            centerTarget = request.action.name
                            viewModel.requestCenterLocation(request.id)
                        }
                        LocationAction.QUICK_ADD_ENABLE -> onQuickAddEnableRequest()
                        LocationAction.QUICK_ADD_ENTRY -> viewModel.performQuickAdd(request.eventTimeMs)
                        LocationAction.BROWSE -> Unit
                    }
                }
                fun runWithLocationPermission(request: LocationPermissionRequest) {
                    if (pendingLocationRequest != null) return
                    if (hasLocationPermission()) {
                        dispatchLocationRequest(request)
                    } else {
                        pendingLocationRequest = request
                        foregroundPermissionRequestId = request.id
                        requestLocationPermission()
                    }
                }

                // No location prompt on launch: browsing works without permission, and Add / center / Quick Add
                // request it when the user asks for them (a launch prompt re-fired on every recreation after denial).

                LaunchedEffect(quickEntryRequest, pendingLocationRequest) {
                    val request = quickEntryRequest
                    if (request != null && pendingLocationRequest == null) {
                        runWithLocationPermission(request)
                        viewModel.consumeQuickAddEntry(request.id)
                    }
                }

                val clearUnsavedEditingPhoto = {
                    val basePhotoPath = editingPoint?.photoPath
                    val pathToDelete = editingPointPhotoPath
                    if (!pathToDelete.isNullOrBlank() && pathToDelete != basePhotoPath) {
                        deletePhotoOnIo(pathToDelete)
                    }
                }
                val resetEditingPointState = {
                    editingPointId = null
                    initializedEditingPointId = null
                    editingDraftTitle = null
                    editingDraftNote = null
                    editingPointTagIds = emptySet()
                    editingPointPhotoPath = null
                    editingCaptureCandidatePhotoPath = null
                    editingCapturePointId = null
                    pendingEditPhotoUri = null
                }
                LaunchedEffect(pointWriteState) {
                    when (val result = pointWriteState) {
                        is PointWriteState.Success -> {
                            if (result.request is PointWriteRequest.Add) {
                                vibrateOnce(context)
                                val toastRes = result.quality?.let { saveToastRes(it, result.request.autoSave) } ?: R.string.toast_point_added
                                Toast.makeText(context, toastRes, Toast.LENGTH_SHORT).show()
                                resetPendingAddDialogState()
                            } else resetEditingPointState()
                            pointWrites.acknowledge(result.id)
                        }
                        is PointWriteState.Failure -> {
                            Log.e("MainActivity", "Point operation failed", result.error)
                            val message = when (val request = result.request) {
                                is PointWriteRequest.Add -> {
                                    remainingSeconds = settingsState.timeoutSeconds
                                    isCountdownPaused = true
                                    lastTypingTime = null
                                    if (result.locationUnavailable) {
                                        if (request.autoSave) R.string.toast_auto_save_location_failed else R.string.toast_location_unavailable_save_failed
                                    } else R.string.toast_point_save_failed
                                }
                                is PointWriteRequest.Edit -> R.string.toast_point_update_failed
                                is PointWriteRequest.Delete -> R.string.toast_point_delete_failed
                            }
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            pointWrites.acknowledge(result.id)
                        }
                        else -> Unit
                    }
                }
                val toggleEditingPointTag: (Long) -> Unit = { tagId ->
                    if (!editWriteInProgress) editingPoint?.let {
                        val shouldAttach = !editingPointTagIds.contains(tagId)
                        editingPointTagIds = if (shouldAttach) {
                            recordRecentTag(tagId)
                            editingPointTagIds + tagId
                        } else {
                            editingPointTagIds - tagId
                        }
                    }
                }
                BackHandler(pendingManualSaveConfirmation != null) {
                    if (!addSaveInProgress) {
                        pendingManualSaveConfirmation?.let { pointWrites.dismissConfirmation(it.id) }
                        isCountdownPaused = true
                    }
                }
                BackHandler(showTagPickerForEdit) { showTagPickerForEdit = false }
                BackHandler(showTagPickerForAdd) { showTagPickerForAdd = false }
                BackHandler(editingPoint != null) {
                    if (!editWriteInProgress && pendingEditPhotoUri == null) {
                        clearUnsavedEditingPhoto()
                        resetEditingPointState()
                    }
                }
                BackHandler(editingTag != null) { if (!tagWriteInProgress) editingTagId = null }
                BackHandler(showDialog && pendingManualSaveConfirmation == null && !showTagPickerForAdd && !showTagPickerForEdit) {
                    if (!addSaveInProgress && pendingAddPhotoUri == null) {
                        resetPendingAddDialogState(clearPendingPhoto = true)
                    }
                }
                BackHandler(showAbout) { showAbout = false }
                BackHandler(showMapDownload) { showMapDownload = false }
                BackHandler(showZipExportOptions) { showZipExportOptions = false }
                BackHandler(tab == 2 && settingsRoute != SettingsRoute.Main) { settingsRoute = SettingsRoute.Main }
                BackHandler(selectedTag != null) { selectedTagId = null }
                BackHandler(!showDialog && !showTagPickerForAdd && !showTagPickerForEdit && editingPoint == null && editingTag == null && !showAbout && selectedTag == null && sheetState.currentValue != SheetValue.Expanded) {
                    showExitDialog = true
                }
                // Higher priority than the exit prompt above: Back first collapses an expanded point list.
                BackHandler(tab == 0 && !showDialog && editingPoint == null && editingTag == null && !showAbout &&
                    sheetState.currentValue == SheetValue.Expanded) {
                    scope.launch { sheetState.partialExpand() }
                }
                BackHandler(showExitDialog) {
                    finishAffinity()
                }
                LaunchedEffect(showDialog, pendingTimestamp, settingsState.timeoutSeconds) {
                    if (showDialog && pendingTimestamp != null && initializedAddTimestamp != pendingTimestamp) {
                        initializedAddTimestamp = pendingTimestamp
                        remainingSeconds = settingsState.timeoutSeconds
                        isCountdownPaused = false
                        lastTypingTime = null
                        newPointTitle = ""
                        newPointNote = ""
                        pendingAddPhotoPath = null
                        replacedAddPhotoPath = null
                        pendingAddPhotoUri = null
                    }
                }
                LaunchedEffect(lastTypingTime, showDialog) {
                    val typingAt = lastTypingTime ?: return@LaunchedEffect
                    if (!showDialog) return@LaunchedEffect
                    kotlinx.coroutines.delay(3000L)
                    if (lastTypingTime == typingAt) {
                        isCountdownPaused = false
                    }
                }
                LaunchedEffect(showDialog, isCountdownPaused, remainingSeconds, pendingTimestamp, addSaveInProgress, pendingManualSaveConfirmation, pendingAddPhotoUri) {
                    if (!showDialog || pendingTimestamp == null) return@LaunchedEffect
                    if (remainingSeconds <= 0) return@LaunchedEffect
                    if (!canAdvanceAutoSave(showDialog, pendingTimestamp, isCountdownPaused, pointWriteState, pendingAddPhotoUri != null)) return@LaunchedEffect
                    kotlinx.coroutines.delay(1000L)
                    if (canAdvanceAutoSave(showDialog, pendingTimestamp, isCountdownPaused, pointWriteState, pendingAddPhotoUri != null)) {
                        remainingSeconds -= 1
                    }
                }
                LaunchedEffect(remainingSeconds, showDialog, pendingTimestamp, addSaveInProgress, pendingManualSaveConfirmation, pendingAddPhotoUri, isCountdownPaused) {
                    if (!showDialog || pendingTimestamp == null) return@LaunchedEffect
                    if (remainingSeconds > 0) return@LaunchedEffect
                    if (!canAdvanceAutoSave(showDialog, pendingTimestamp, isCountdownPaused, pointWriteState, pendingAddPhotoUri != null)) return@LaunchedEffect
                    val createdAt = pendingTimestamp!!
                    val defaultTitle = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(createdAt))
                    val title = newPointTitle.trim().ifBlank { defaultTitle }
                    val note = newPointNote.trim()
                    val addPhotoPath = pendingAddPhotoPath
                    pointWrites.submit(PointWriteRequest.Add(title, note, createdAt, newPointSelectedTagIds,
                        addPhotoPath, photoOptions(), autoSave = true))
                }
                LaunchedEffect(pendingExportSelection) {
                    val sel = pendingExportSelection ?: return@LaunchedEffect
                    if (!canStartFileTask()) {
                        pendingExportSelection = null
                        return@LaunchedEffect
                    }
                    val baseName = buildExportBaseName()
                    if (sel.kind is ExportKind.All) beginExport(ExportFileKind.CSV, allPoints = true)
                    else beginExport(ExportFileKind.CSV, filter = sel)
                    exportCsvLauncher.launchOrElse("$baseName.csv") { clearExportRequest(); showNoAppToast() }
                    pendingExportSelection = null
                    showExportFlow = false
                    tab = 2
                    settingsRoute = SettingsRoute.Main
                }
                val quickTags = remember(tagsState, settingsState.pinnedTagIds, settingsState.recentTagIds) {
                    val pinned = tagsState.filter { settingsState.pinnedTagIds.contains(it.id) }
                    val recent = settingsState.recentTagIds.mapNotNull { id -> tagsState.firstOrNull { it.id == id } }
                    (pinned + recent).distinctBy { it.id }.take(3)
                }
                val downloadTileSource = remember(settingsState.downloadTileSourceId) { downloadTileSourceById(settingsState.downloadTileSourceId) }
                val exportCsv: () -> Unit = {
                    // Open export flow UI
                    showExportFlow = true
                }
                val exportGeoJson: () -> Unit = {
                    if (canStartFileTask()) {
                        beginExport(ExportFileKind.GEOJSON, allPoints = true)
                        exportGeoJsonLauncher.launchOrElse("${buildExportBaseName()}.geojson") { clearExportRequest(); showNoAppToast() }
                    }
                }
                val exportKml: () -> Unit = {
                    if (canStartFileTask()) {
                        beginExport(ExportFileKind.KML, allPoints = true)
                        exportKmlLauncher.launchOrElse("${buildExportBaseName()}.kml") { clearExportRequest(); showNoAppToast() }
                    }
                }
                val exportKmz: () -> Unit = {
                    if (canStartFileTask()) {
                        beginExport(ExportFileKind.KMZ, allPoints = true)
                        exportKmzLauncher.launchOrElse("${buildExportBaseName()}.kmz") { clearExportRequest(); showNoAppToast() }
                    }
                }
                val exportZip: () -> Unit = {
                    zipIncludePoints = true
                    zipIncludeTags = true
                    zipIncludeSensors = true
                    zipIncludePhotos = true
                    showZipExportOptions = true
                }
                val shareBackupZip: () -> Unit = {
                    val appContext = context.applicationContext
                    val appVersion = packageManager.getPackageInfo(packageName, 0).versionName
                    // Single-flight: a second tap cannot start a job that deletes this one's pending file.
                    if (canStartFileTask()) viewModel.fileTasks.start(FileTaskKind.SHARE_BACKUP) {
                        withContext(Dispatchers.IO) {
                            val backup = FullBackupAssembler(appContext.appGraph().pointRepositoryGateway).assemble()
                            val portableSettings = SettingsStore.exportBackupJson(appContext)
                            var missingPhotoCount = 0
                            val backupZip = createSharedBackupFile(java.io.File(appContext.filesDir, "shared_backups")) { output ->
                                missingPhotoCount = backup.writeZip(
                                    outputStream = output,
                                    resolvePhotoFile = { photoPath -> resolvePointPhotoFile(appContext, photoPath) },
                                    settingsJson = portableSettings,
                                    appVersion = appVersion
                                ).missingPhotoCount
                            }
                            val shareUri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", backupZip)
                            FileTaskResult.BackupReady(shareUri, backup.points.size, missingPhotoCount)
                        }
                    }
                }

                LaunchedEffect(fileTaskState) {
                    val done = fileTaskState as? FileTaskState.Done ?: return@LaunchedEffect
                    when (val result = done.result) {
                        is FileTaskResult.CsvImported -> return@LaunchedEffect // acknowledged by its dialog
                        is FileTaskResult.Exported ->
                            Toast.makeText(context, context.getString(R.string.toast_export_success, result.count), Toast.LENGTH_SHORT).show()
                        is FileTaskResult.BackupReady -> {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/zip"
                                putExtra(Intent.EXTRA_STREAM, result.uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            val launched = runCatching {
                                context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.action_share_backup_zip)))
                            }.isSuccess
                            val message = when {
                                !launched -> context.getString(R.string.toast_export_failed)
                                result.missingPhotoCount > 0 -> context.getString(R.string.toast_backup_missing_photos, result.missingPhotoCount)
                                else -> context.getString(R.string.toast_export_success, result.count)
                            }
                            Toast.makeText(context, message, if (result.missingPhotoCount > 0) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                        }
                        is FileTaskResult.Failed -> Toast.makeText(context, context.getString(
                            if (result.kind == FileTaskKind.CSV_IMPORT) R.string.toast_import_failed else R.string.toast_export_failed
                        ), Toast.LENGTH_SHORT).show()
                    }
                    viewModel.fileTasks.acknowledge(done)
                }

                Scaffold(
                    topBar = {
                        if (tab != 2) {
                            TopAppBar(
                                title = { Text(stringResource(R.string.app_name)) },
                                actions = { }
                            )
                        }
                    },
                    floatingActionButton = {
                        if (tab == 0) {
                            ExtendedFloatingActionButton(
                                modifier = Modifier.height(64.dp),
                                onClick = {
                                    runWithLocationPermission(LocationPermissionRequest(LocationAction.NEW_POINT))
                                }
                            ) {
                                Text(stringResource(R.string.action_add_point))
                            }
                        }
                    },
                    floatingActionButtonPosition = FabPosition.Center,
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = tab == 0,
                                onClick = { tab = 0; showExportFlow = false },
                                label = { Text(stringResource(R.string.tab_map)) },
                                icon = { }
                            )
                            NavigationBarItem(
                                selected = tab == 1,
                                onClick = { tab = 1; showExportFlow = false },
                                label = { Text(stringResource(R.string.tab_tags)) },
                                icon = { }
                            )
                            NavigationBarItem(
                                selected = tab == 2,
                                onClick = { tab = 2; showExportFlow = false },
                                label = { Text(stringResource(R.string.tab_settings)) },
                                icon = { }
                            )
                        }
                    }
                ) { padding ->
                    Box(modifier = Modifier.padding(padding)) {
                        when (tab) {
                            0 -> MapWithListSheet(
                                points = pointsState,
                                selectedPointId = selectedPointId,
                                onSelectPoint = { point ->
                                    selectedPointId = point.id
                                    scope.launch {
                                        scaffoldState.bottomSheetState.partialExpand()
                                    }
                                },
                                onLongPressPoint = { point ->
                                    editingPointId = point.id
                                },
                                onEditPointFromMap = { point -> editingPointId = point.id },
                                isActive = tab == 0,
                                zoomBehavior = settingsState.zoomBehavior,
                                markerScale = settingsState.markerScale,
                                mapAccessPolicy = run {
                                    val isSatellite = settingsState.mapTileSourceId == "eox_sentinel2_cloudless_2024"
                                    val policy = if (isSatellite) settingsState.satelliteCachePolicy else settingsState.cachePolicy
                                    resolveMapTileAccessPolicy(policy, networkStatus)
                                },
                                mapTileSourceId = settingsState.mapTileSourceId,
                                onMapTileSourceChange = settingsViewModel::setMapTileSourceId,
                                onResolveCenterLocation = { },
                                onCenterRequest = { runWithLocationPermission(LocationPermissionRequest(LocationAction.MAP_CENTER)) },
                                centerResult = centerResult.takeIf { centerTarget == LocationAction.MAP_CENTER.name },
                                onCenterResultConsumed = viewModel::consumeCenterLocation,
                                scaffoldState = scaffoldState
                            )
                            1 -> {
                                if (selectedTag != null) {
                                    val tagPointsFlow = remember(selectedTag.id) { viewModel.observePointsForTag(selectedTag.id) }
                                    val tagPoints = tagPointsFlow.collectAsState(emptyList()).value
                                    TagDetailScreen(
                                        tag = selectedTag,
                                        points = tagPoints,
                                        allPoints = pointsState,
                                        onSelectPoint = { point ->
                                            selectedPointId = point.id
                                            tab = 0
                                        },
                                        onLongPressPoint = { point -> editingPointId = point.id },
                                        onAddPointToTag = { point -> viewModel.setTagForPoint(point.id, selectedTag.id, true) },
                                        onRemovePointFromTag = { point -> viewModel.setTagForPoint(point.id, selectedTag.id, false) },
                                        onBack = { selectedTagId = null }
                                    )
                                } else {
                                    TagListScreen(
                                        tags = tagsState,
                                        pinnedTagIds = settingsState.pinnedTagIds,
                                        onAddTag = viewModel::addTag,
                                        onOpenTag = { tag -> selectedTagId = tag.id },
                                        onEditTag = { tag -> editingTagId = tag.id },
                                        onTogglePin = { tag, shouldPin ->
                                            // Releases up to 0.1.9 left deleted tags pinned; they are invisible here
                                            // and must not use up a slot.
                                            val existingIds = tagsState.mapTo(HashSet()) { it.id }
                                            val pinned = settingsState.pinnedTagIds.filterTo(LinkedHashSet()) { it in existingIds }
                                            if (shouldPin && pinned.size >= 3) {
                                                showPinLimitDialog = true
                                            } else {
                                                val updated = if (shouldPin) pinned + tag.id else pinned - tag.id
                                                settingsViewModel.setPinnedTagIds(updated)
                                            }
                                        }
                                    )
                                }
                            }
                            2 -> if (showAbout) {
                                AboutScreen(onBack = { showAbout = false })
                            } else if (showMapDownload) {
                                com.lavacrafter.maptimelinetool.ui.MapDownloadScreen(
                                    onBack = { showMapDownload = false },
                                    onAreaDownloaded = { area ->
                                        settingsViewModel.addDownloadedArea(area)
                                    },
                                    tileSource = downloadTileSource,
                                    useMultiThreadDownload = settingsState.downloadMultiThreadEnabled,
                                    downloadThreadCount = settingsState.downloadThreadCount,
                                    downloadedOnly = run {
                                        val isSatellite = downloadTileSource.id.contains("satellite", true) || downloadTileSource.id.contains("eox", true)
                                        val policy = if (isSatellite) settingsState.satelliteCachePolicy else settingsState.cachePolicy
                                        policy == MapCachePolicy.DISABLED || (policy == MapCachePolicy.WIFI_ONLY && networkStatus != NetworkStatus.WIFI)
                                    },
                                    onResolveCenterLocation = { },
                                    onCenterRequest = { runWithLocationPermission(LocationPermissionRequest(LocationAction.DOWNLOAD_CENTER)) },
                                    centerResult = centerResult.takeIf { centerTarget == LocationAction.DOWNLOAD_CENTER.name },
                                    onCenterResultConsumed = viewModel::consumeCenterLocation
                                )
                            } else {
                                SettingsScreen(
                                    isDarkTheme = settingsState.isDarkTheme,
                                    onDarkThemeChange = settingsViewModel::setDarkTheme,
                                    followSystemTheme = settingsState.followSystemTheme,
                                    onFollowSystemThemeChange = settingsViewModel::setFollowSystemTheme,
                                    languagePreference = settingsState.languagePreference,
                                    onLanguagePreferenceChange = { preference ->
                                        if (preference != settingsState.languagePreference) {
                                            settingsViewModel.setLanguagePreference(preference)
                                            restartApp()
                                        }
                                    },
                                    quickAddNotificationEnabled = settingsState.quickAddNotificationEnabled,
                                    quickAddNotificationPermissionRequested = settingsState.quickAddNotificationPermissionRequested,
                                    onQuickAddNotificationEnabledChange = { enabled ->
                                        if (!enabled) {
                                            settingsViewModel.setQuickAddNotificationEnabled(false)
                                        } else {
                                            onQuickAddEnableRequest()
                                        }
                                    },
                                    timeoutSeconds = settingsState.timeoutSeconds,
                                    onTimeoutSecondsChange = settingsViewModel::setTimeoutSeconds,
                                    cachePolicy = settingsState.cachePolicy,
                                    onCachePolicyChange = settingsViewModel::setCachePolicy,
                                    satelliteCachePolicy = settingsState.satelliteCachePolicy,
                                    onSatelliteCachePolicyChange = settingsViewModel::setSatelliteCachePolicy,
                                    networkStatus = networkStatus,
                                    selectedDownloadTileSourceId = settingsState.downloadTileSourceId,
                                    onDownloadTileSourceChange = settingsViewModel::setDownloadTileSourceId,
                                    downloadMultiThreadEnabled = settingsState.downloadMultiThreadEnabled,
                                    onDownloadMultiThreadEnabledChange = settingsViewModel::setDownloadMultiThreadEnabled,
                                    downloadThreadCount = settingsState.downloadThreadCount,
                                    onDownloadThreadCountChange = settingsViewModel::setDownloadThreadCount,
                                    photoLosslessEnabled = settingsState.photoLosslessEnabled,
                                    onPhotoLosslessEnabledChange = settingsViewModel::setPhotoLosslessEnabled,
                                    photoCompressFormat = settingsState.photoCompressFormat,
                                    onPhotoCompressFormatChange = settingsViewModel::setPhotoCompressFormat,
                                    photoCompressQuality = settingsState.photoCompressQuality,
                                    onPhotoCompressQualityChange = settingsViewModel::setPhotoCompressQuality,
                                    pressureEnabled = settingsState.pressureEnabled,
                                    onPressureEnabledChange = settingsViewModel::setPressureEnabled,
                                    ambientLightEnabled = settingsState.ambientLightEnabled,
                                    onAmbientLightEnabledChange = settingsViewModel::setAmbientLightEnabled,
                                    accelerometerEnabled = settingsState.accelerometerEnabled,
                                    onAccelerometerEnabledChange = settingsViewModel::setAccelerometerEnabled,
                                    gyroscopeEnabled = settingsState.gyroscopeEnabled,
                                    onGyroscopeEnabledChange = settingsViewModel::setGyroscopeEnabled,
                                    magnetometerEnabled = settingsState.magnetometerEnabled,
                                    onMagnetometerEnabledChange = settingsViewModel::setMagnetometerEnabled,
                                    noiseEnabled = settingsState.noiseEnabled,
                                    onNoiseEnabledChange = { enabled ->
                                        if (!enabled) {
                                            settingsViewModel.setNoiseEnabled(false)
                                        } else if (
                                            ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.RECORD_AUDIO
                                            ) == PackageManager.PERMISSION_GRANTED
                                        ) {
                                            settingsViewModel.setNoiseEnabled(true)
                                        } else {
                                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    mapTileSourceId = settingsState.mapTileSourceId,
                                    onMapTileSourceChange = settingsViewModel::setMapTileSourceId,
                                    zoomBehavior = settingsState.zoomBehavior,
                                    onZoomBehaviorChange = settingsViewModel::setZoomBehavior,
                                    markerScale = settingsState.markerScale,
                                    onMarkerScaleChange = settingsViewModel::setMarkerScale,
                                    onOpenMapDownload = { showMapDownload = true },
                                    downloadedAreas = settingsState.downloadedAreas,
                                    onRemoveDownloadedArea = settingsViewModel::removeDownloadedArea,
                                    onDeduplicateDownloadedAreas = settingsViewModel::dedupeDownloadedAreas,
                                    onExportCsv = exportCsv,
                                    onExportGeoJson = exportGeoJson,
                                    onExportKml = exportKml,
                                    onExportKmz = exportKmz,
                                    onExportZip = exportZip,
                                    onShareBackupZip = shareBackupZip,
                                    onImportCsv = {
                                        if (pendingImportKind == null) {
                                            pendingImportKind = "CSV"
                                            importCsvLauncher.launchOrElse("text/*") { pendingImportKind = null; showNoAppToast() }
                                        }
                                    },
                                    onImportZip = {
                                        if (pendingImportKind == null) {
                                            pendingImportKind = "ZIP"
                                            importZipLauncher.launchOrElse("application/zip") { pendingImportKind = null; showNoAppToast() }
                                        }
                                    },
                                    onClearCache = {
                                        // Area downloads are frozen, so offline areas cleared here cannot be fetched
                                        // again; make the user confirm before discarding them.
                                        if (settingsState.downloadedAreas.isNotEmpty()) showClearCacheConfirm = true else clearMapCache()
                                    },
                                    onOpenAbout = { showAbout = true },
                                    defaultTags = tagsState,
                                    selectedDefaultTagIds = settingsState.defaultTagIds,
                                    onToggleDefaultTag = toggleDefaultTag,
                                    route = settingsRoute,
                                    onNavigateTo = { settingsRoute = it },
                                    onNavigateBack = { settingsRoute = SettingsRoute.Main }
                                )
                            }
                        }
                        if (showExportFlow) {
                            ExportScreens(
                                points = pointsState,
                                tags = tagsState,
                                onSelectExport = { sel -> pendingExportSelection = sel },
                                onBack = { showExportFlow = false }
                            )
                        }
                        if (showZipExportOptions) {
                            ZipExportOptionsDialog(
                                includePoints = zipIncludePoints,
                                includeTags = zipIncludeTags,
                                includeSensors = zipIncludeSensors,
                                includePhotos = zipIncludePhotos,
                                onIncludePointsChange = { checked ->
                                    zipIncludePoints = checked
                                    if (!checked) {
                                        zipIncludeTags = false
                                        zipIncludeSensors = false
                                    }
                                },
                                onIncludeTagsChange = { checked ->
                                    zipIncludeTags = checked
                                    if (checked) zipIncludePoints = true
                                },
                                onIncludeSensorsChange = { checked ->
                                    zipIncludeSensors = checked
                                    if (checked) zipIncludePoints = true
                                },
                                onIncludePhotosChange = { checked ->
                                    zipIncludePhotos = checked
                                },
                                onConfirm = {
                                    if (canStartFileTask()) {
                                        beginExport(ExportFileKind.ZIP, allPoints = true)
                                        exportZipLauncher.launchOrElse("${buildExportBaseName()}.zip") { clearExportRequest(); showNoAppToast() }
                                        showZipExportOptions = false
                                    }
                                },
                                onDismiss = { showZipExportOptions = false }
                            )
                        }
                    }
                }

                LaunchedEffect(showTagPickerForAdd || showTagPickerForEdit) {
                    if (showTagPickerForAdd || showTagPickerForEdit) {
                        isCountdownPaused = true
                    }
                }

                if (showDialog && pendingTimestamp != null) {
                    val launchAddPhotoCapture = {
                        if (!addSaveInProgress) {
                            val oldPath = pendingAddPhotoPath
                            val file = createPendingPointPhotoFile(context)
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            replacedAddPhotoPath = oldPath
                            pendingAddPhotoPath = toStoredPhotoPath(file)
                            pendingAddPhotoUri = uri
                            addPhotoLauncher.launchOrElse(uri) {
                                file.delete()
                                pendingAddPhotoPath = oldPath
                                replacedAddPhotoPath = null
                                pendingAddPhotoUri = null
                                showNoAppToast()
                            }
                        }
                    }
                    AddPointDialog(
                        createdAt = pendingTimestamp!!,
                        quickTags = quickTags,
                        tags = tagsState,
                        selectedTagIds = newPointSelectedTagIds,
                        title = newPointTitle,
                        note = newPointNote,
                        remainingSeconds = remainingSeconds,
                        isCountdownPaused = isCountdownPaused || addSaveInProgress || pendingManualSaveConfirmation != null || pendingAddPhotoUri != null,
                        isSaving = addSaveInProgress || pendingAddPhotoUri != null,
                        onTitleChange = { newPointTitle = it },
                        onNoteChange = { newPointNote = it },
                        onUserTyping = onUserTyping,
                        onToggleTag = toggleNewPointTag,
                        onOpenTagPicker = { if (!addSaveInProgress) showTagPickerForAdd = true },
                        hasPhoto = !pendingAddPhotoPath.isNullOrBlank(),
                        onTakePhoto = launchAddPhotoCapture,
                        onRetakePhoto = launchAddPhotoCapture,
                        onRemovePhoto = {
                            if (!addSaveInProgress) {
                                val oldPath = pendingAddPhotoPath
                                val replacedPath = replacedAddPhotoPath
                                pendingAddPhotoPath = null
                                replacedAddPhotoPath = null
                                pendingAddPhotoUri = null
                                deletePhotoOnIo(oldPath)
                                if (replacedPath != oldPath) deletePhotoOnIo(replacedPath)
                            }
                        },
                        onViewPhoto = { viewPhoto(pendingAddPhotoPath) },
                        onSharePhoto = { sharePhoto(pendingAddPhotoPath) },
                        onDismiss = {
                            if (!addSaveInProgress && pendingAddPhotoUri == null) resetPendingAddDialogState(clearPendingPhoto = true)
                        },
                        onConfirm = { title, note, createdAt, selectedTags ->
                            if (!addSaveInProgress && pendingManualSaveConfirmation == null && pendingAddPhotoUri == null) {
                                pointWrites.submit(PointWriteRequest.Add(title, note, createdAt, selectedTags,
                                    pendingAddPhotoPath, photoOptions()))
                            }
                        }
                    )
                }

                pendingManualSaveConfirmation?.let { confirmation ->
                    AlertDialog(
                        onDismissRequest = {
                            if (!addSaveInProgress) {
                                pointWrites.dismissConfirmation(confirmation.id)
                                isCountdownPaused = true
                            }
                        },
                        title = { Text(stringResource(R.string.dialog_location_confirmation_title)) },
                        text = {
                            Text(
                                if (confirmation.isLocatedAfterEvent()) {
                                    stringResource(
                                        R.string.dialog_location_confirmation_late,
                                        formatPointTimestamp(confirmation.request.eventTimeMs)
                                    )
                                } else {
                                    stringResource(R.string.dialog_location_confirmation_approximate)
                                }
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    if (!addSaveInProgress) {
                                        pointWrites.confirmLocation(confirmation.id)
                                    }
                                },
                                enabled = !addSaveInProgress
                            ) {
                                Text(stringResource(R.string.action_save))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { pointWrites.dismissConfirmation(confirmation.id); isCountdownPaused = true }, enabled = !addSaveInProgress) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    )
                }

                if (showTagPickerForAdd || showTagPickerForEdit) {
                    TagSelectionDialog(
                        tags = tagsState,
                        selectedTagIds = if (showTagPickerForAdd) newPointSelectedTagIds else editingPointTagIds,
                        onToggleTag = if (showTagPickerForAdd) toggleNewPointTag else toggleEditingPointTag,
                        onCreateTag = viewModel::addTag,
                        onDismiss = {
                            showTagPickerForAdd = false
                            showTagPickerForEdit = false
                            if (showDialog) {
                                isCountdownPaused = false
                            }
                        },
                        onConfirm = {
                            showTagPickerForAdd = false
                            showTagPickerForEdit = false
                            if (showDialog) {
                                isCountdownPaused = false
                            }
                        }
                    )
                }


                LaunchedEffect(editingPoint?.id) {
                    editingPoint?.takeIf { it.id != initializedEditingPointId }?.let { point ->
                        // Load before marking initialized: a cancelled or failed load must not leave an
                        // "initialized" draft with no tags/photo that Save would then commit.
                        val tagIds = try {
                            viewModel.getTagIdsForPoint(point.id).toSet()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Log.e("MainActivity", "Loading point tags failed", error)
                            resetEditingPointState()
                            return@LaunchedEffect
                        }
                        editingDraftTitle = point.title
                        editingDraftNote = point.note
                        editingPointTagIds = tagIds
                        editingPointPhotoPath = point.photoPath
                        initializedEditingPointId = point.id
                    }
                }

                if (editingPoint != null) {
                    val point = editingPoint!!
                    val clearReplacedEditingPhoto = {
                        val previousUnsavedPath = editingPointPhotoPath
                        if (!previousUnsavedPath.isNullOrBlank() && previousUnsavedPath != point.photoPath) {
                            deletePhotoOnIo(previousUnsavedPath)
                        }
                    }
                    val launchEditPhotoCapture = {
                        if (!editWriteInProgress) {
                            val file = createPendingPointPhotoFile(context)
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val newPath = toStoredPhotoPath(file)
                            editingCaptureCandidatePhotoPath = newPath
                            editingCapturePointId = point.id
                            pendingEditPhotoUri = uri
                            editPhotoLauncher.launchOrElse(uri) {
                                file.delete()
                                editingCaptureCandidatePhotoPath = null
                                editingCapturePointId = null
                                pendingEditPhotoUri = null
                                showNoAppToast()
                            }
                        }
                    }
                    EditPointDialog(
                        point = point,
                        quickTags = quickTags,
                        tags = tagsState,
                        selectedTagIds = editingPointTagIds,
                        isSaving = editWriteInProgress || pendingEditPhotoUri != null,
                        onToggleTag = toggleEditingPointTag,
                        onOpenTagPicker = { if (!editWriteInProgress) showTagPickerForEdit = true },
                        currentPhotoPath = editingPointPhotoPath,
                        onTakePhoto = launchEditPhotoCapture,
                        onRetakePhoto = launchEditPhotoCapture,
                        onRemovePhoto = {
                            if (!editWriteInProgress) {
                                clearReplacedEditingPhoto()
                                editingPointPhotoPath = null
                            }
                        },
                        onViewPhoto = { viewPhoto(editingPointPhotoPath) },
                        onSharePhoto = { sharePhoto(editingPointPhotoPath) },
                        draftTitle = editingDraftTitle,
                        draftNote = editingDraftNote,
                        onDraftTitleChange = { editingDraftTitle = it },
                        onDraftNoteChange = { editingDraftNote = it },
                        onSave = { title, note, photoPath ->
                            if (!editWriteInProgress && pendingEditPhotoUri == null && initializedEditingPointId == point.id) {
                                pointWrites.submit(PointWriteRequest.Edit(point.id, title, note, editingPointTagIds,
                                    photoPath, photoOptions()))
                            }
                        },
                        onDelete = {
                            if (!editWriteInProgress && pendingEditPhotoUri == null && initializedEditingPointId == point.id) {
                                confirmDeletePointId = point.id
                            }
                        },
                        onDismiss = {
                            if (!editWriteInProgress && pendingEditPhotoUri == null) {
                                clearUnsavedEditingPhoto()
                                resetEditingPointState()
                            }
                        }
                    )
                }

                if (editingPoint != null && confirmDeletePointId == editingPoint.id) {
                    DeleteConfirmationDialog(
                        message = stringResource(
                            if (editingPoint.photoPath.isNullOrBlank()) R.string.dialog_delete_point_message
                            else R.string.dialog_delete_point_with_photo_message,
                            editingPoint.title
                        ),
                        onConfirm = {
                            confirmDeletePointId = null
                            if (!editWriteInProgress && pendingEditPhotoUri == null) {
                                pointWrites.submit(PointWriteRequest.Delete(editingPoint.id, editingPointPhotoPath))
                            }
                        },
                        onDismiss = { confirmDeletePointId = null }
                    )
                }

                if (editingTag != null) {
                    val tag = editingTag
                    EditTagDialog(
                        tag = tag,
                        isSaving = tagWriteInProgress,
                        onRename = { name ->
                            if (!tagWriteInProgress) {
                                if (name.isBlank()) {
                                    Toast.makeText(context, resources.getString(R.string.toast_tag_save_failed), Toast.LENGTH_SHORT).show()
                                } else {
                                    tagWriteInProgress = true
                                    scope.launch {
                                        try {
                                            viewModel.renameTag(tag, name)
                                            editingTagId = null
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (error: Exception) {
                                            Log.e("MainActivity", "Tag rename failed", error)
                                            Toast.makeText(context, resources.getString(R.string.toast_tag_save_failed), Toast.LENGTH_SHORT).show()
                                        } finally {
                                            tagWriteInProgress = false
                                        }
                                    }
                                }
                            }
                        },
                        onDelete = { if (!tagWriteInProgress) confirmDeleteTagId = tag.id },
                        onDismiss = { if (!tagWriteInProgress) editingTagId = null }
                    )
                    if (confirmDeleteTagId == tag.id) DeleteConfirmationDialog(
                        message = stringResource(R.string.dialog_delete_tag_message, tag.name),
                        onConfirm = {
                            confirmDeleteTagId = null
                            if (!tagWriteInProgress) {
                                tagWriteInProgress = true
                                scope.launch {
                                    try {
                                        viewModel.deleteTag(tag.id)
                                        settingsViewModel.onTagDeleted(tag.id)
                                        if (selectedTagId == tag.id) selectedTagId = null
                                        editingTagId = null
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        Log.e("MainActivity", "Tag delete failed", error)
                                        Toast.makeText(context, resources.getString(R.string.toast_tag_delete_failed), Toast.LENGTH_SHORT).show()
                                    } finally {
                                        tagWriteInProgress = false
                                    }
                                }
                            }
                        },
                        onDismiss = { confirmDeleteTagId = null }
                    )
                }

                if (showClearCacheConfirm) {
                    AlertDialog(
                        onDismissRequest = { showClearCacheConfirm = false },
                        title = { Text(stringResource(R.string.action_clear_cache)) },
                        text = { Text(stringResource(R.string.clear_cache_offline_areas_message, settingsState.downloadedAreas.size)) },
                        confirmButton = {
                            TextButton(onClick = {
                                showClearCacheConfirm = false
                                clearMapCache()
                            }) {
                                Text(stringResource(R.string.clear_cache_confirm_button))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showClearCacheConfirm = false }) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    )
                }

                if (showPinLimitDialog) {
                    AlertDialog(
                        onDismissRequest = { showPinLimitDialog = false },
                        confirmButton = {
                            TextButton(onClick = { showPinLimitDialog = false }) {
                                Text(stringResource(R.string.tag_pin_limit_button))
                            }
                        },
                        title = { Text(stringResource(R.string.tags_title)) },
                        text = { Text(stringResource(R.string.tag_pin_limit_message)) }
                    )
                }

                if (showExitDialog) {
                    AlertDialog(
                        onDismissRequest = { showExitDialog = false },
                        title = { Text(stringResource(R.string.exit_title)) },
                        text = { Text(stringResource(R.string.exit_message)) },
                        confirmButton = {
                            TextButton(onClick = { finishAffinity() }) {
                                Text(stringResource(R.string.exit_button))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showExitDialog = false }) {
                                Text(stringResource(R.string.exit_cancel_button))
                            }
                        }
                    )
                }
            }
        }
        // A recreated Activity (process death, history launch) gets its original Intent again; only a fresh
        // launch may start a Quick Add, so one tap cannot record twice.
        val launchedFromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !launchedFromHistory) handleQuickAddIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleQuickAddIntent(intent)
    }

    private fun handleQuickAddIntent(intent: Intent?) {
        if (intent?.action != ACTION_QUICK_ADD) {
            return
        }
        viewModel.queueQuickAddEntry()
        intent.action = null
        setIntent(intent)
    }

    private fun restartApp() {
        val restartIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            ?: Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        startActivity(restartIntent)
        finish()
    }
}

private fun vibrateOnce(context: Context) {
    val vibrator = context.getSystemService(Vibrator::class.java) ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE))
    } else {
        @Suppress("DEPRECATION")
        vibrator.vibrate(50)
    }
}
