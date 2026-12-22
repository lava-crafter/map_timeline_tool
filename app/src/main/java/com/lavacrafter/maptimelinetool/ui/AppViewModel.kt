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

package com.lavacrafter.maptimelinetool.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lavacrafter.maptimelinetool.data.toDomain
import com.lavacrafter.maptimelinetool.data.toEntity
import com.lavacrafter.maptimelinetool.data.PointEntity
import com.lavacrafter.maptimelinetool.data.TagEntity
import com.lavacrafter.maptimelinetool.AppGraph
import com.lavacrafter.maptimelinetool.notification.performQuickAdd
import com.lavacrafter.maptimelinetool.domain.model.GeoPoint
import com.lavacrafter.maptimelinetool.domain.model.Point
import com.lavacrafter.maptimelinetool.domain.model.Tag
import com.lavacrafter.maptimelinetool.domain.port.LocationProvider
import com.lavacrafter.maptimelinetool.domain.repository.PointRepositoryGateway
import com.lavacrafter.maptimelinetool.domain.usecase.ImportPointMatcher
import com.lavacrafter.maptimelinetool.domain.usecase.PointWriteUseCase
import com.lavacrafter.maptimelinetool.domain.usecase.TagManagementUseCase
import com.lavacrafter.maptimelinetool.export.ZipImporter
import com.lavacrafter.maptimelinetool.export.ZipRestoreCoordinator
import com.lavacrafter.maptimelinetool.export.RestoreState
import android.net.Uri
import com.lavacrafter.maptimelinetool.text.formatPointTimestamp
import com.lavacrafter.maptimelinetool.text.sanitizePointNote
import com.lavacrafter.maptimelinetool.text.sanitizePointTitle
import com.lavacrafter.maptimelinetool.text.sanitizeTagName
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

class AppViewModel(
    app: Application,
    private val repo: PointRepositoryGateway,
    private val pointWriteUseCase: PointWriteUseCase,
    private val tagManagementUseCase: TagManagementUseCase,
    private val locationProvider: LocationProvider,
    private val savedStateHandle: SavedStateHandle? = null,
    operationPhotos: PointOperationPhotos? = null,
    resolveSaveLocation: (suspend (com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveFlow) -> com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveDecision)? = null,
    resolveDraftLocation: (suspend (com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveFlow) -> com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveDecision)? = resolveSaveLocation
) : AndroidViewModel(app) {
    data class ZipImportResult(
        val legacyTagIdToActualId: Map<Long, Long>
    )

    val points = repo.observeAll().map { list -> list.map { it.toEntity() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tags = tagManagementUseCase.observeTags().map { list -> list.map { it.toEntity() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val fileTasks = FileTasks(viewModelScope) { kind, error ->
        android.util.Log.e("AppViewModel", "File task $kind failed", error)
    }
    private val _restoreState = MutableStateFlow<RestoreState>(RestoreState.Idle)
    val restoreState = _restoreState.asStateFlow()
    private var restoreJob: kotlinx.coroutines.Job? = null

    val pointWrites: PointWriteOperations? = operationPhotos?.let { photos ->
        PointWriteOperations(viewModelScope, repo, pointWriteUseCase, requireNotNull(resolveSaveLocation), photos,
            saveConfirmation = { savedStateHandle?.set("point_confirmation", it?.toBundle()) },
            initialConfirmation = confirmationFromBundle(savedStateHandle?.get("point_confirmation")),
            resolveDraftLocation = requireNotNull(resolveDraftLocation))
    }
    private val _centerResult = MutableStateFlow<CenterLocationResult?>(null)
    val centerResult = _centerResult.asStateFlow()
    private var centerJob: kotlinx.coroutines.Job? = null
    fun requestCenterLocation(id: String) {
        centerJob?.cancel()
        centerJob = viewModelScope.launch {
            val location = try { getBestEffortLocation(5_000L) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            _centerResult.value = CenterLocationResult(id, location)
        }
    }
    fun consumeCenterLocation(id: String) {
        if (_centerResult.value?.id == id) _centerResult.value = null
    }
    private var quickEntryJob: kotlinx.coroutines.Job? = null
    private val _quickEntryRequest = MutableStateFlow(actionFromBundle(savedStateHandle?.get("quick_entry")))
    val quickEntryRequest = _quickEntryRequest.asStateFlow()
    fun queueQuickAddEntry() {
        if (_quickEntryRequest.value != null || quickEntryJob?.isActive == true) return
        val request = LocationPermissionRequest(LocationAction.QUICK_ADD_ENTRY)
        savedStateHandle?.set("quick_entry", request.toActionBundle())
        _quickEntryRequest.value = request
    }
    fun consumeQuickAddEntry(id: String) {
        if (_quickEntryRequest.value?.id == id) {
            savedStateHandle?.set<android.os.Bundle?>("quick_entry", null)
            _quickEntryRequest.value = null
        }
    }
    fun performQuickAdd(eventTimeMs: Long) {
        if (quickEntryJob?.isActive == true) return
        quickEntryJob = viewModelScope.launch {
            getApplication<Application>().performQuickAdd(clickTimeMs = eventTimeMs)
        }
    }

    /** Called once the UI has shown a terminal restore result, so recreation does not replay it. */
    fun acknowledgeRestoreResult() {
        val current = _restoreState.value
        if (current.isTerminal()) {
            _restoreState.compareAndSet(current, RestoreState.Idle)
        }
    }

    fun restoreZip(uri: Uri, coordinator: ZipRestoreCoordinator) {
        if (restoreJob?.isActive == true) return
        restoreJob = viewModelScope.launch {
            try {
                coordinator.restore(uri, _restoreState) { stats, movePhotos -> importZipData(stats, movePhotos) }
            } catch (cancelled: CancellationException) {
                // A cancel that lands during the non-cancellable commit still lets it finish and publish its
                // result; keep that result so the UI reloads settings instead of reporting a cancelled restore.
                _restoreState.update { current -> if (current.isTerminal()) current else RestoreState.Idle }
            } catch (error: Exception) {
                _restoreState.value = RestoreState.Failure(error.message ?: "Restore failed")
            }
        }
    }

    private fun RestoreState.isTerminal(): Boolean =
        this is RestoreState.Success || this is RestoreState.SuccessWithWarning || this is RestoreState.Failure

    fun cancelRestore() {
        restoreJob?.cancel()
    }

    suspend fun addPointWithTags(
        title: String,
        note: String,
        location: GeoPoint,
        timestamp: Long,
        tagIds: Set<Long>,
        photoPath: String? = null,
        onCoreSaved: (Long) -> Unit = {}
    ): Long {
        return pointWriteUseCase.addPointWithTags(title, note, location, timestamp, tagIds, photoPath, onCoreSaved = onCoreSaved)
    }

    suspend fun updatePoint(
        point: PointEntity, title: String, note: String, photoPath: String?, tagIds: Set<Long>,
        onCoreSaved: () -> Unit = {}
    ) = pointWriteUseCase.updatePoint(point.toDomain(), title, note, photoPath, tagIds, onCoreSaved)

    suspend fun deletePoint(point: PointEntity) = pointWriteUseCase.deletePoint(point.toDomain())

    suspend fun addTag(name: String): Long = tagManagementUseCase.addTag(name)

    suspend fun renameTag(tag: TagEntity, name: String) = tagManagementUseCase.renameTag(tag.toDomain(), name)

    suspend fun deleteTag(tagId: Long) = tagManagementUseCase.deleteTag(tagId)

    suspend fun importPoints(pointsList: List<Point>): PointWriteUseCase.ImportResult = pointWriteUseCase.importPoints(pointsList)

    suspend fun importZipData(
        importStats: ZipImporter.ImportStats,
        beforeTransactionEnd: suspend (Set<String>) -> Unit = {}
    ): ZipImportResult {
        return repo.inTransaction {
            val pointIdByIndex = if (importStats.manifest.sections.tags) mutableMapOf<Int, Long>() else null
            val matcher = ImportPointMatcher(repo.getAll())
            val retiredPhotoPaths = mutableSetOf<String>()
            importStats.points.forEachIndexed { index, point ->
                val normalizedPoint = point.copy(
                    title = sanitizePointTitle(point.title).ifBlank { formatPointTimestamp(point.timestamp) },
                    note = sanitizePointNote(point.note)
                )
                val existing = matcher.match(normalizedPoint)
                val actualId = if (existing != null) {
                    val merged = mergeImportedPoint(existing, normalizedPoint, importStats.manifest)
                    existing.photoPath?.takeIf { it != merged.photoPath }?.let(retiredPhotoPaths::add)
                    repo.update(merged)
                    existing.id
                } else {
                    val newId = repo.insert(normalizedPoint.copy(id = 0))
                    newId
                }
                pointIdByIndex?.set(index, actualId)
            }

            val legacyTagIdToActualId = mutableMapOf<Long, Long>()
            if (importStats.manifest.sections.tags) {
                val existingTagsByName = repo.getAllTags().groupBy { sanitizeTagName(it.name).lowercase(Locale.US) }
                val matchedTagIds = mutableSetOf<Long>()
                importStats.tags.forEach { importedTag ->
                    val normalizedName = sanitizeTagName(importedTag.name)
                    if (normalizedName.isBlank()) return@forEach
                    val normalizedKey = normalizedName.lowercase(Locale.US)
                    val actualId = existingTagsByName[normalizedKey].orEmpty()
                        .firstOrNull { it.id !in matchedTagIds }?.id
                        ?: repo.insertTag(Tag(name = normalizedName))
                    matchedTagIds += actualId
                    legacyTagIdToActualId[importedTag.legacyId] = actualId
                }

                val insertedPairs = mutableSetOf<Pair<Long, Long>>()
                importStats.pointTags.forEach { importedPointTag ->
                    val pointId = requireNotNull(pointIdByIndex?.get(importedPointTag.pointIndex)) { "Invalid point-tag point index" }
                    val tagId = requireNotNull(legacyTagIdToActualId[importedPointTag.legacyTagId]) { "Invalid point-tag tag ID" }
                    val key = pointId to tagId
                    if (insertedPairs.add(key)) {
                        repo.insertPointTag(pointId, tagId)
                    }
                }
            }
            // The coordinator persists these candidates before moving files/committing Room.
            beforeTransactionEnd(retiredPhotoPaths)
            ZipImportResult(legacyTagIdToActualId = legacyTagIdToActualId)
        }
    }

    private fun mergeImportedPoint(
        existing: Point,
        imported: Point,
        manifest: com.lavacrafter.maptimelinetool.export.BackupManifest
    ): Point {
        val overwriteSensors = manifest.version >= 2 && manifest.sections.sensors
        // Archives before version 2 may predate the location-quality columns.
        val overwriteLocationQuality = manifest.version >= 2
        fun <T> sensor(importedValue: T?, existingValue: T?): T? =
            if (overwriteSensors) importedValue else importedValue ?: existingValue
        return imported.copy(
            id = existing.id,
            // The row may have matched by second only; the stored time is the more precise one.
            timestamp = existing.timestamp,
            locationAccuracyMeters = if (overwriteLocationQuality) imported.locationAccuracyMeters
                else imported.locationAccuracyMeters ?: existing.locationAccuracyMeters,
            locationFixTimeMs = if (overwriteLocationQuality) imported.locationFixTimeMs
                else imported.locationFixTimeMs ?: existing.locationFixTimeMs,
            locationProvider = if (overwriteLocationQuality) imported.locationProvider
                else imported.locationProvider ?: existing.locationProvider,
            pressureHpa = sensor(imported.pressureHpa, existing.pressureHpa),
            ambientLightLux = sensor(imported.ambientLightLux, existing.ambientLightLux),
            accelerometerX = sensor(imported.accelerometerX, existing.accelerometerX),
            accelerometerY = sensor(imported.accelerometerY, existing.accelerometerY),
            accelerometerZ = sensor(imported.accelerometerZ, existing.accelerometerZ),
            gyroscopeX = sensor(imported.gyroscopeX, existing.gyroscopeX),
            gyroscopeY = sensor(imported.gyroscopeY, existing.gyroscopeY),
            gyroscopeZ = sensor(imported.gyroscopeZ, existing.gyroscopeZ),
            magnetometerX = sensor(imported.magnetometerX, existing.magnetometerX),
            magnetometerY = sensor(imported.magnetometerY, existing.magnetometerY),
            magnetometerZ = sensor(imported.magnetometerZ, existing.magnetometerZ),
            noiseDb = sensor(imported.noiseDb, existing.noiseDb),
            photoPath = if (manifest.sections.photos && !imported.photoPath.isNullOrBlank()) {
                imported.photoPath
            } else {
                existing.photoPath
            }
        )
    }

    fun setTagForPoint(pointId: Long, tagId: Long, enabled: Boolean) {
        viewModelScope.launch {
            tagManagementUseCase.setTagForPoint(pointId, tagId, enabled)
        }
    }

    suspend fun getTagIdsForPoint(pointId: Long): List<Long> = tagManagementUseCase.getTagIdsForPoint(pointId)

    fun observePointsForTag(tagId: Long) = tagManagementUseCase.observePointsForTag(tagId).map { list -> list.map { it.toEntity() } }

    fun getLastKnownLocation(): GeoPoint? = locationProvider.getLastKnownLocation()

    suspend fun getPreciseLocation(timeoutMs: Long): GeoPoint? = locationProvider.getPreciseLocation(timeoutMs)

    suspend fun getFreshLocation(timeoutMs: Long): GeoPoint? = locationProvider.getFreshLocation(timeoutMs)

    suspend fun getBestEffortLocation(timeoutMs: Long): GeoPoint? = locationProvider.getBestEffortLocation(timeoutMs)

    suspend fun getAllPoints(): List<PointEntity> = repo.getAll().map { it.toEntity() }

    suspend fun getPointById(pointId: Long): PointEntity? = repo.getById(pointId)?.toEntity()

    suspend fun getAllTags(): List<TagEntity> = repo.getAllTags().map { it.toEntity() }

    companion object {
        fun factory(app: Application, graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                AppViewModel(
                    app = app,
                    repo = graph.pointRepositoryGateway,
                    pointWriteUseCase = graph.pointWriteUseCase,
                    tagManagementUseCase = graph.tagManagementUseCase,
                    locationProvider = graph.locationProvider,
                    savedStateHandle = createSavedStateHandle(),
                    operationPhotos = com.lavacrafter.maptimelinetool.AndroidPointOperationPhotos(app, graph.pointRepositoryGateway, graph.photoCommitGuard),
                    resolveSaveLocation = { flow -> graph.locationSaveResolver.resolve(flow, 5_000L) },
                    // Runs while the user types, so a cold GPS start gets more time than a save may take.
                    resolveDraftLocation = { flow -> graph.locationSaveResolver.resolve(flow, 15_000L) }
                )
            }
        }
    }
}
