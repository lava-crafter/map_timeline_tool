package com.lavacrafter.maptimelinetool.ui

import com.lavacrafter.maptimelinetool.PhotoPersistOptions
import com.lavacrafter.maptimelinetool.PreparedPhoto
import com.lavacrafter.maptimelinetool.domain.repository.PointRepositoryGateway
import com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveDecision
import com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveFlow
import com.lavacrafter.maptimelinetool.domain.usecase.LocationSavePolicy
import com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveQuality
import com.lavacrafter.maptimelinetool.domain.usecase.PointWriteUseCase
import com.lavacrafter.maptimelinetool.text.formatPointTimestamp
import com.lavacrafter.maptimelinetool.text.sanitizePointNote
import com.lavacrafter.maptimelinetool.text.sanitizePointTitle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface PointWriteRequest {
    data class Add(val title: String, val note: String, val eventTimeMs: Long,
        val tagIds: Set<Long>, val photoPath: String?, val options: PhotoPersistOptions,
        val autoSave: Boolean = false) : PointWriteRequest
    data class Edit(val pointId: Long, val title: String, val note: String,
        val tagIds: Set<Long>, val photoPath: String?, val options: PhotoPersistOptions) : PointWriteRequest
    data class Delete(val pointId: Long, val candidatePhotoPath: String?) : PointWriteRequest
}

sealed interface PointWriteState {
    data object Idle : PointWriteState
    data class Running(val id: String, val request: PointWriteRequest, val coreCommitted: Boolean = false) : PointWriteState
    data class ConfirmLocation(val id: String, val request: PointWriteRequest.Add, val decision: LocationSaveDecision) : PointWriteState
    /** For an Add, a null [quality] means the draft had already been saved before recreation. */
    data class Success(val id: String, val request: PointWriteRequest, val quality: LocationSaveQuality?, val pointId: Long) : PointWriteState
    data class Failure(val id: String, val request: PointWriteRequest, val error: Throwable,
        val locationUnavailable: Boolean = false) : PointWriteState
}

/** The only fix available was taken well after the user tapped Add, possibly at another place. */
internal fun PointWriteState.ConfirmLocation.isLocatedAfterEvent(): Boolean =
    decision.location?.fixTimeMs?.let { it - request.eventTimeMs > MAX_DRAFT_DRIFT_MS } == true

/** Application-context photo adapter; never retains an Activity or its callbacks. */
interface PointOperationPhotos {
    suspend fun prepare(path: String?, options: PhotoPersistOptions): PreparedPhoto
    suspend fun rollbackUnlessReferenced(photo: PreparedPhoto)
    suspend fun commitCleanup(photo: PreparedPhoto)
    suspend fun deleteUnlessReferenced(path: String?)
}

/** Past this distance from its event time, a new fix may describe a different place than the point does. */
internal const val MAX_DRAFT_DRIFT_MS = 2 * 60 * 1000L
/** How long a save waits for a draft fix that is still being acquired before it resolves on its own. */
private const val DRAFT_FIX_WAIT_MS = 5_000L
/** A draft fix at least this good is used as is; otherwise a prompt save looks for a better one. */
private const val GOOD_DRAFT_ACCURACY_METERS = 25f

/** One operation owns resolve -> confirmation -> prepare -> core commit -> cleanup -> terminal state. */
class PointWriteOperations(
    private val scope: CoroutineScope,
    private val repository: PointRepositoryGateway,
    private val writer: PointWriteUseCase,
    private val resolveLocation: suspend (LocationSaveFlow) -> LocationSaveDecision,
    private val photos: PointOperationPhotos,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val saveConfirmation: (PointWriteState.ConfirmLocation?) -> Unit = {},
    initialConfirmation: PointWriteState.ConfirmLocation? = null,
    private val resolveDraftLocation: suspend (LocationSaveFlow) -> LocationSaveDecision = resolveLocation,
    private val draftFixWaitMs: Long = DRAFT_FIX_WAIT_MS
) {
    private class LocatedDraft(val decision: LocationSaveDecision, val acquiredAtMs: Long)
    private class DraftFix(val eventTimeMs: Long, val located: Deferred<LocatedDraft?>)

    private var draftFix: DraftFix? = null


    private val mutableState = MutableStateFlow<PointWriteState>(initialConfirmation ?: PointWriteState.Idle)
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    /**
     * Starts locating as soon as a new-point dialog opens. The point carries the time the user tapped Add, so it
     * must also get that place, even if the phone is locked and the draft is saved much later somewhere else.
     */
    fun locateDraft(eventTimeMs: Long) {
        draftFix?.located?.cancel()
        draftFix = DraftFix(eventTimeMs, scope.async {
            try {
                // MANUAL_ADD returns every usable quality; the saving flow judges it again.
                LocatedDraft(resolveDraftLocation(LocationSaveFlow.MANUAL_ADD), nowMs())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        })
    }

    private fun stopLocatingDraft(eventTimeMs: Long) {
        draftFix?.takeIf { it.eventTimeMs == eventTimeMs }?.let {
            it.located.cancel()
            draftFix = null
        }
    }

    /** Leaves a slow draft fix running: if this save fails, a retry can still use the place of the event. */
    private suspend fun awaitDraftFix(eventTimeMs: Long): LocatedDraft? {
        val draft = draftFix?.takeIf { it.eventTimeMs == eventTimeMs } ?: return null
        return try {
            withTimeoutOrNull(draftFixWaitMs) { draft.located.await() }
        } catch (cancelled: CancellationException) {
            // Only the draft fix was cancelled, unless this save was too.
            currentCoroutineContext().ensureActive()
            null
        }
    }

    private suspend fun resolveForDraft(eventTimeMs: Long, flow: LocationSaveFlow): LocationSaveDecision {
        val located = awaitDraftFix(eventTimeMs)
        val policy = LocationSavePolicy()
        val atEvent = located?.let {
            val precise = it.decision.quality == LocationSaveQuality.PRECISE_FRESH
            policy.evaluate(
                preciseLocation = it.decision.location.takeIf { precise },
                fallbackLocation = it.decision.location.takeUnless { precise },
                flow = flow,
                nowMs = it.acquiredAtMs
            )
        }?.takeIf { it.canSave }
        val atEventPrecise = atEvent?.takeIf { it.quality == LocationSaveQuality.PRECISE_FRESH }
        if (nowMs() - eventTimeMs > MAX_DRAFT_DRIFT_MS) {
            if (atEvent != null) return atEvent
            // Only the current place is known now. Never pair it with the old time unasked.
            if (flow != LocationSaveFlow.MANUAL_ADD) return policy.evaluate(null, null, flow, nowMs())
            val current = resolveLocation(flow)
            return current.copy(requiresManualConfirmation = current.canSave)
        }
        if (atEventPrecise?.location?.accuracyMeters?.let { it <= GOOD_DRAFT_ACCURACY_METERS } == true) return atEventPrecise
        val current = resolveLocation(flow)
        return when {
            atEventPrecise == null -> if (current.canSave) current else atEvent ?: current
            current.quality != LocationSaveQuality.PRECISE_FRESH -> atEventPrecise
            (current.location?.accuracyMeters ?: Float.MAX_VALUE) <
                (atEventPrecise.location?.accuracyMeters ?: Float.MAX_VALUE) -> current
            else -> atEventPrecise
        }
    }

    // UI entry points are main-thread confined, setting state before launching prevents same-frame double taps.
    fun submit(request: PointWriteRequest): Boolean {
        if (mutableState.value != PointWriteState.Idle || job?.isActive == true) return false
        val snapshot = when (request) {
            is PointWriteRequest.Add -> request.copy(tagIds = request.tagIds.toSet())
            is PointWriteRequest.Edit -> request.copy(tagIds = request.tagIds.toSet())
            is PointWriteRequest.Delete -> request
        }
        val id = UUID.randomUUID().toString()
        mutableState.value = PointWriteState.Running(id, snapshot)
        job = scope.launch { execute(id, snapshot) }
        return true
    }

    fun confirmLocation(id: String) {
        val pending = mutableState.value as? PointWriteState.ConfirmLocation ?: return
        if (pending.id != id || job?.isActive == true) return
        saveConfirmation(null)
        mutableState.value = PointWriteState.Running(id, pending.request)
        job = scope.launch { execute(id, pending.request, pending.decision) }
    }

    fun dismissConfirmation(id: String) {
        val pending = mutableState.value as? PointWriteState.ConfirmLocation ?: return
        if (pending.id == id) {
            saveConfirmation(null)
            mutableState.value = PointWriteState.Idle
        }
    }

    /** Consume a terminal result only after the matching draft has been reset or left available for retry. */
    fun acknowledge(id: String) {
        val terminalId = when (val current = mutableState.value) {
            is PointWriteState.Success -> current.id
            is PointWriteState.Failure -> current.id
            else -> null
        }
        if (terminalId == id) mutableState.value = PointWriteState.Idle
    }

    /** The title exactly as [PointWriteUseCase.addPointWithTags] will store it. */
    private fun draftTitle(request: PointWriteRequest.Add): String =
        sanitizePointTitle(request.title.trim().ifBlank { formatPointTimestamp(request.eventTimeMs) })
            .ifBlank { formatPointTimestamp(request.eventTimeMs) }

    private suspend fun execute(id: String, request: PointWriteRequest, confirmed: LocationSaveDecision? = null) {
        var prepared: PreparedPhoto? = null
        var committed = false
        var pointId = when (request) {
            is PointWriteRequest.Edit -> request.pointId
            is PointWriteRequest.Delete -> request.pointId
            else -> 0L
        }
        var quality: LocationSaveQuality? = null
        var failure: Throwable? = null
        var unavailable = false
        fun coreSaved(savedId: Long = pointId) {
            committed = true
            pointId = savedId
            mutableState.value = PointWriteState.Running(id, request, coreCommitted = true)
        }
        try {
            when (request) {
                is PointWriteRequest.Add -> {
                    // A dialog restored after process death can resubmit a draft whose row already
                    // committed; its event time plus its own text identify that row, so report it instead of
                    // duplicating. A point that merely shares the millisecond (restored or imported) is not it.
                    repository.findByTimestamp(request.eventTimeMs)?.takeIf { it.title == draftTitle(request) &&
                        it.note == sanitizePointNote(request.note.trim()) }?.let { existing ->
                        stopLocatingDraft(request.eventTimeMs)
                        withContext(NonCancellable) { photos.deleteUnlessReferenced(request.photoPath) }
                        mutableState.value = PointWriteState.Success(id, request, quality = null, pointId = existing.id)
                        return
                    }
                    val flow = if (request.autoSave) LocationSaveFlow.AUTO_SAVE else LocationSaveFlow.MANUAL_ADD
                    val decision = if (confirmed == null) resolveForDraft(request.eventTimeMs, flow) else {
                        // A fix from around the event keeps describing it however long the prompt stays open;
                        // one taken later describes "now" and expires.
                        val fixTimeMs = confirmed.location?.fixTimeMs
                        val judgedAtMs = if (fixTimeMs != null && fixTimeMs - request.eventTimeMs <= MAX_DRAFT_DRIFT_MS) {
                            maxOf(fixTimeMs, request.eventTimeMs)
                        } else nowMs()
                        LocationSavePolicy().evaluate(preciseLocation = null, fallbackLocation = confirmed.location,
                            flow = flow, nowMs = judgedAtMs)
                    }
                    if (!decision.canSave || decision.location == null) {
                        unavailable = true
                        throw IllegalStateException("Location is no longer suitable for saving")
                    }
                    quality = decision.quality
                    if (confirmed == null && decision.requiresManualConfirmation) {
                        val pending = PointWriteState.ConfirmLocation(id, request, decision)
                        saveConfirmation(pending)
                        mutableState.value = pending
                        return
                    }
                    prepared = photos.prepare(request.photoPath, request.options)
                    writer.addPointWithTags(draftTitle(request),
                        request.note.trim(), decision.location, request.eventTimeMs, request.tagIds,
                        prepared.storedPath, onCoreSaved = { coreSaved(it) })
                }
                is PointWriteRequest.Edit -> {
                    val current = checkNotNull(repository.getById(request.pointId)) { "Point no longer exists" }
                    prepared = if (current.photoPath == request.photoPath) PreparedPhoto(request.photoPath, null, null)
                        else photos.prepare(request.photoPath, request.options)
                    writer.updatePoint(current, request.title, request.note, prepared.storedPath,
                        request.tagIds, onCoreSaved = { coreSaved() })
                }
                is PointWriteRequest.Delete -> {
                    val current = checkNotNull(repository.getById(request.pointId)) { "Point no longer exists" }
                    writer.deletePoint(current, onCoreSaved = { coreSaved() })
                }
            }
        } catch (error: Throwable) {
            failure = error
        } finally {
            withContext(NonCancellable) {
                prepared?.let { photo ->
                    try {
                        if (committed) photos.commitCleanup(photo) else photos.rollbackUnlessReferenced(photo)
                    } catch (cleanupError: Exception) {
                        // A committed row remains successful; the photo adapter logs cleanup errors.
                        failure?.addSuppressed(cleanupError)
                    }
                }
                if (committed && request is PointWriteRequest.Delete) {
                    try { photos.deleteUnlessReferenced(request.candidatePhotoPath) }
                    catch (cleanupError: Exception) { failure?.addSuppressed(cleanupError) }
                }
            }
        }
        if (committed && request is PointWriteRequest.Add) stopLocatingDraft(request.eventTimeMs)
        if (committed) mutableState.value = PointWriteState.Success(id, request, quality, pointId)
        else mutableState.value = PointWriteState.Failure(id, request,
            failure ?: IllegalStateException("Point write did not commit"), unavailable)
        (failure as? CancellationException)?.let { throw it }
    }
}
