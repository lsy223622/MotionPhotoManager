package com.lsy223622.motionphotomanager.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.data.MotionPhotoProcessingMode
import com.lsy223622.motionphotomanager.data.MotionPhotoRepository
import com.lsy223622.motionphotomanager.data.MotionPhotoWorkMode
import com.lsy223622.motionphotomanager.data.ProcessPhotoOutcome
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

enum class PhotoSortMode {
    DATE_DESC,
    DATE_ASC,
    VIDEO_SIZE_DESC,
    PHOTO_SIZE_DESC,
    FILE_SIZE_DESC
}

data class BatchCompletionSummary(
    val mode: MotionPhotoProcessingMode,
    val convertedCount: Int,
    val skippedCount: Int,
    val unsupportedCodecCount: Int,
    val failedCount: Int
)

data class UiState(
    val photos: List<MotionPhoto> = emptyList(),
    val isLoading: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val selectedReclaimedBytes: Long = 0L,
    val isProcessing: Boolean = false,
    val processingPhotoIds: List<Long> = emptyList(),
    val currentProcessingPhotoId: Long? = null,
    val processedReclaimedBytes: Long = 0L,
    val processedOriginalBytes: Long = 0L,
    val processedConvertedBytes: Long = 0L,
    val processedPhotoBytes: Long = 0L,
    val processedVideoBytes: Long = 0L,
    val isStopRequested: Boolean = false,
    val progress: Int = 0,
    val totalToProcess: Int = 0,
    val isConfirming: Boolean = false,
    val previewPhoto: MotionPhoto? = null,
    val previewVideoPaths: Map<Long, String> = emptyMap(),
    val isPreviewLoading: Boolean = false,
    val workMode: MotionPhotoWorkMode = MotionPhotoWorkMode.EXTRACT,
    val processingMode: MotionPhotoProcessingMode = MotionPhotoProcessingMode.PHOTO_ONLY,
    val deleteOriginalAfterProcessing: Boolean = true,
    val sortMode: PhotoSortMode = PhotoSortMode.DATE_DESC,
    val batchCompletionSummary: BatchCompletionSummary? = null
) {
    val previewVideoPath: String?
        get() = previewPhoto?.id?.let { previewVideoPaths[it] }
}

class MotionPhotoViewModel(application: Application) : AndroidViewModel(application) {
    private val tag = "MotionPhotoViewModel"
    private val repository = MotionPhotoRepository(application)
    private var pendingTrashUris: List<Uri> = emptyList()
    private var previewVideoJob: Job? = null
    private var lastExtractMode: MotionPhotoProcessingMode = MotionPhotoProcessingMode.PHOTO_ONLY
    private var lastConvertMode: MotionPhotoProcessingMode = MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    fun loadPhotos() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                repository.fetchMotionPhotos()
            }.onSuccess { photos ->
                val currentState = _uiState.value
                val selectedIds = currentState.selectedIds.intersect(photos.map { it.id }.toSet())
                val selectedReclaimedBytes = calculateReclaimedBytes(
                    photos = photos,
                    selectedIds = selectedIds,
                    mode = currentState.processingMode,
                    deleteOriginalAfterProcessing = currentState.deleteOriginalAfterProcessing
                )
                _uiState.update {
                    it.copy(
                        photos = photos,
                        selectedIds = selectedIds,
                        selectedReclaimedBytes = selectedReclaimedBytes,
                        isLoading = false
                    )
                }
            }.onFailure { throwable ->
                Log.e(tag, "Failed to load motion photos", throwable)
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun toggleSelection(photoId: Long) {
        _uiState.update { state ->
            val newSelected = if (state.selectedIds.contains(photoId)) {
                state.selectedIds - photoId
            } else {
                state.selectedIds + photoId
            }
            state.copy(
                selectedIds = newSelected,
                selectedReclaimedBytes = calculateReclaimedBytes(
                    photos = state.photos,
                    selectedIds = newSelected,
                    mode = state.processingMode,
                    deleteOriginalAfterProcessing = state.deleteOriginalAfterProcessing
                ),
                isConfirming = false
            )
        }
    }

    fun setSelection(selectedIds: Set<Long>) {
        _uiState.update { state ->
            val validIds = state.photos.asSequence().map { it.id }.toSet()
            val normalized = selectedIds.intersect(validIds)
            if (normalized == state.selectedIds) {
                state
            } else {
                state.copy(
                    selectedIds = normalized,
                    selectedReclaimedBytes = calculateReclaimedBytes(
                        photos = state.photos,
                        selectedIds = normalized,
                        mode = state.processingMode,
                        deleteOriginalAfterProcessing = state.deleteOriginalAfterProcessing
                    ),
                    isConfirming = false
                )
            }
        }
    }

    fun toggleSelectionForIds(photoIds: Set<Long>) {
        if (photoIds.isEmpty()) return

        _uiState.update { state ->
            val allSelected = photoIds.all { it in state.selectedIds }
            val newSelected = if (allSelected) {
                state.selectedIds - photoIds
            } else {
                state.selectedIds + photoIds
            }

            state.copy(
                selectedIds = newSelected,
                selectedReclaimedBytes = calculateReclaimedBytes(
                    photos = state.photos,
                    selectedIds = newSelected,
                    mode = state.processingMode,
                    deleteOriginalAfterProcessing = state.deleteOriginalAfterProcessing
                ),
                isConfirming = false
            )
        }
    }

    fun setSortMode(mode: PhotoSortMode) {
        _uiState.update { state ->
            if (state.sortMode == mode) state else state.copy(sortMode = mode)
        }
    }

    fun clearSelection() {
        setSelection(emptySet())
    }

    fun setWorkMode(workMode: MotionPhotoWorkMode) {
        _uiState.update { state ->
            if (state.workMode == workMode) return@update state
            val targetMode = when (workMode) {
                MotionPhotoWorkMode.EXTRACT -> lastExtractMode
                MotionPhotoWorkMode.CONVERT -> lastConvertMode
            }
            state.copy(
                workMode = workMode,
                processingMode = targetMode,
                selectedReclaimedBytes = calculateReclaimedBytes(
                    photos = state.photos,
                    selectedIds = state.selectedIds,
                    mode = targetMode,
                    deleteOriginalAfterProcessing = state.deleteOriginalAfterProcessing
                ),
                isConfirming = false
            )
        }
    }

    fun setProcessingMode(mode: MotionPhotoProcessingMode) {
        if (mode.isConvertMode) {
            lastConvertMode = mode
        } else {
            lastExtractMode = mode
        }
        _uiState.update { state ->
            state.copy(
                workMode = mode.workMode,
                processingMode = mode,
                selectedReclaimedBytes = calculateReclaimedBytes(
                    photos = state.photos,
                    selectedIds = state.selectedIds,
                    mode = mode,
                    deleteOriginalAfterProcessing = state.deleteOriginalAfterProcessing
                ),
                isConfirming = false
            )
        }
    }

    fun consumeBatchSummary() {
        _uiState.update { state ->
            if (state.batchCompletionSummary == null) state else state.copy(batchCompletionSummary = null)
        }
    }

    fun setDeleteOriginalAfterProcessing(deleteOriginalAfterProcessing: Boolean) {
        _uiState.update { state ->
            state.copy(
                deleteOriginalAfterProcessing = deleteOriginalAfterProcessing,
                selectedReclaimedBytes = calculateReclaimedBytes(
                    photos = state.photos,
                    selectedIds = state.selectedIds,
                    mode = state.processingMode,
                    deleteOriginalAfterProcessing = deleteOriginalAfterProcessing
                ),
                isConfirming = false
            )
        }
    }

    fun openPreview(photo: MotionPhoto) {
        previewVideoJob?.cancel()
        previewVideoJob = null
        _uiState.update { state ->
            state.copy(
                previewPhoto = photo,
                isPreviewLoading = photo.id !in state.previewVideoPaths
            )
        }
    }

    fun updatePreviewWindow(currentPhoto: MotionPhoto, neighborPhotos: List<MotionPhoto>) {
        previewVideoJob?.cancel()
        if (_uiState.value.previewPhoto?.id != currentPhoto.id) return

        val keepIds = buildSet {
            add(currentPhoto.id)
            neighborPhotos.forEach { add(it.id) }
        }
        _uiState.update { state ->
            state.copy(
                previewVideoPaths = state.previewVideoPaths.filterKeys { it in keepIds },
                isPreviewLoading = currentPhoto.id !in state.previewVideoPaths
            )
        }

        previewVideoJob = viewModelScope.launch {
            if (currentPhoto.id !in _uiState.value.previewVideoPaths) {
                val currentPath = runCatching { repository.preparePreviewVideo(currentPhoto) }
                    .onFailure { throwable -> Log.e(tag, "Failed to prepare preview", throwable) }
                    .getOrNull()

                _uiState.update { state ->
                    if (state.previewPhoto?.id == currentPhoto.id) {
                        val updatedPaths = if (currentPath != null) {
                            (state.previewVideoPaths + (currentPhoto.id to currentPath)).filterKeys { it in keepIds }
                        } else {
                            state.previewVideoPaths.filterKeys { it in keepIds }
                        }
                        state.copy(
                            previewVideoPaths = updatedPaths,
                            isPreviewLoading = false
                        )
                    } else {
                        state
                    }
                }
            }

            for (neighbor in neighborPhotos) {
                if (_uiState.value.previewPhoto?.id != currentPhoto.id) break
                if (neighbor.id in _uiState.value.previewVideoPaths) continue

                val neighborPath = runCatching { repository.preparePreviewVideo(neighbor) }
                    .onFailure { throwable -> Log.e(tag, "Failed to preload neighbor preview", throwable) }
                    .getOrNull() ?: continue

                _uiState.update { state ->
                    if (state.previewPhoto?.id == currentPhoto.id) {
                        state.copy(
                            previewVideoPaths = (state.previewVideoPaths + (neighbor.id to neighborPath))
                                .filterKeys { it in keepIds }
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun closePreview() {
        previewVideoJob?.cancel()
        previewVideoJob = null
        _uiState.update {
            it.copy(
                previewPhoto = null,
                previewVideoPaths = emptyMap(),
                isPreviewLoading = false
            )
        }
    }

    fun setConfirming(confirming: Boolean) {
        _uiState.update { it.copy(isConfirming = confirming) }
    }

    fun startProcessing(intentLauncher: ActivityResultLauncher<IntentSenderRequest>) {
        val state = _uiState.value
        val selectedPhotos = state.photos.filter { it.id in state.selectedIds }
        if (selectedPhotos.isEmpty()) return

        _uiState.update {
            it.copy(
                isProcessing = true,
                processingPhotoIds = selectedPhotos.map { photo -> photo.id },
                currentProcessingPhotoId = selectedPhotos.firstOrNull()?.id,
                processedReclaimedBytes = 0L,
                processedOriginalBytes = 0L,
                processedConvertedBytes = 0L,
                processedPhotoBytes = 0L,
                processedVideoBytes = 0L,
                isStopRequested = false,
                progress = 0,
                totalToProcess = selectedPhotos.size
            )
        }

        viewModelScope.launch {
            var completedSummary: BatchCompletionSummary? = null
            runCatching {
                val successfulUris = mutableListOf<Uri>()
                var processedReclaimedBytes = 0L
                var processedOriginalBytes = 0L
                var processedConvertedBytes = 0L
                var processedPhotoBytes = 0L
                var processedVideoBytes = 0L
                var convertedCount = 0
                var skippedCount = 0
                var unsupportedCodecCount = 0
                var failedCount = 0
                val batchMode = _uiState.value.processingMode

                for (photo in selectedPhotos) {
                    if (_uiState.value.isStopRequested) break

                    _uiState.update { currentState ->
                        currentState.copy(currentProcessingPhotoId = photo.id)
                    }

                    val currentMode = _uiState.value.processingMode
                    val deleteOriginalAfterProcessing = _uiState.value.deleteOriginalAfterProcessing
                    when (repository.processPhoto(photo, currentMode)) {
                        ProcessPhotoOutcome.SUCCESS -> {
                            convertedCount++
                            successfulUris.add(photo.uri)
                            photo.companionVideoUri?.let { successfulUris.add(it) }
                            processedPhotoBytes += calculatePhotoBytes(photo)
                            processedVideoBytes += calculateVideoBytes(photo)
                            processedOriginalBytes += calculateOriginalBytes(photo)
                            processedConvertedBytes += calculateConvertedBytes(photo, currentMode)
                            processedReclaimedBytes += calculateReclaimedBytes(
                                photo = photo,
                                mode = currentMode,
                                deleteOriginalAfterProcessing = deleteOriginalAfterProcessing
                            )
                        }
                        ProcessPhotoOutcome.SKIPPED_ALREADY_TARGET -> {
                            skippedCount++
                        }
                        ProcessPhotoOutcome.UNSUPPORTED_CODEC -> {
                            unsupportedCodecCount++
                        }
                        ProcessPhotoOutcome.FAILED -> {
                            failedCount++
                        }
                    }

                    val stopRequested = _uiState.value.isStopRequested
                    _uiState.update { currentState ->
                        val remainingProcessingIds = currentState.processingPhotoIds.filterNot { it == photo.id }
                        currentState.copy(
                            processingPhotoIds = remainingProcessingIds,
                            currentProcessingPhotoId = if (stopRequested) null else remainingProcessingIds.firstOrNull(),
                            processedReclaimedBytes = processedReclaimedBytes,
                            processedOriginalBytes = processedOriginalBytes,
                            processedConvertedBytes = processedConvertedBytes,
                            processedPhotoBytes = processedPhotoBytes,
                            processedVideoBytes = processedVideoBytes,
                            progress = currentState.progress + 1
                        )
                    }

                    if (stopRequested) break
                }

                val deleteOriginalAfterProcessing = _uiState.value.deleteOriginalAfterProcessing
                val requestedTrash = successfulUris.isNotEmpty() && deleteOriginalAfterProcessing
                if (requestedTrash) {
                    pendingTrashUris = successfulUris.toList()
                    requestTrash(successfulUris, intentLauncher)
                }

                val hasNonSuccess = skippedCount > 0 || unsupportedCodecCount > 0 || failedCount > 0
                if (hasNonSuccess || (batchMode.isConvertMode && convertedCount > 0 && !requestedTrash)) {
                    completedSummary = BatchCompletionSummary(
                        mode = batchMode,
                        convertedCount = convertedCount,
                        skippedCount = skippedCount,
                        unsupportedCodecCount = unsupportedCodecCount,
                        failedCount = failedCount
                    )
                }

                requestedTrash
            }.onFailure { throwable ->
                Log.e(tag, "Failed during processing", throwable)
            }.onSuccess { requestedTrash ->
                if (!requestedTrash) {
                    loadPhotos()
                }
            }

            _uiState.update {
                it.copy(
                    isProcessing = false,
                    processingPhotoIds = emptyList(),
                    currentProcessingPhotoId = null,
                    processedReclaimedBytes = 0L,
                    processedOriginalBytes = 0L,
                    processedConvertedBytes = 0L,
                    processedPhotoBytes = 0L,
                    processedVideoBytes = 0L,
                    isStopRequested = false,
                    progress = 0,
                    totalToProcess = 0,
                    selectedIds = emptySet(),
                    selectedReclaimedBytes = 0L,
                    isConfirming = false,
                    batchCompletionSummary = completedSummary ?: it.batchCompletionSummary
                )
            }
        }
    }

    fun requestStopProcessing() {
        _uiState.update { state ->
            if (!state.isProcessing) state else state.copy(isStopRequested = true)
        }
    }

    fun onTrashRequestResult() {
        pendingTrashUris = emptyList()
        loadPhotos()
    }

    private fun requestTrash(uris: List<Uri>, intentLauncher: ActivityResultLauncher<IntentSenderRequest>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manufacturer = Build.MANUFACTURER.lowercase(Locale.ROOT)
            val pendingIntent = if (manufacturer.contains("xiaomi")) {
                MediaStore.createDeleteRequest(
                    getApplication<Application>().contentResolver,
                    uris
                )
            } else {
                MediaStore.createTrashRequest(
                    getApplication<Application>().contentResolver,
                    uris,
                    true
                )
            }
            intentLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
        } else {
            // For older versions, we might need a different approach or just skip trashing for now.
        }
    }

    private fun calculateReclaimedBytes(
        photos: List<MotionPhoto>,
        selectedIds: Set<Long>,
        mode: MotionPhotoProcessingMode,
        deleteOriginalAfterProcessing: Boolean
    ): Long {
        return photos
            .asSequence()
            .filter { it.id in selectedIds }
            .sumOf {
                calculateReclaimedBytes(
                    photo = it,
                    mode = mode,
                    deleteOriginalAfterProcessing = deleteOriginalAfterProcessing
                )
            }
    }

    private fun calculateReclaimedBytes(
        photo: MotionPhoto,
        mode: MotionPhotoProcessingMode,
        deleteOriginalAfterProcessing: Boolean
    ): Long {
        if (!deleteOriginalAfterProcessing) return 0L
        val original = calculateOriginalBytes(photo)
        val converted = calculateConvertedBytes(photo, mode)
        return (original - converted).coerceAtLeast(0L)
    }

    private fun calculateOriginalBytes(photo: MotionPhoto): Long {
        return photo.totalAssetBytes
    }

    private fun calculatePhotoBytes(photo: MotionPhoto): Long {
        return photo.effectivePhotoBytes
    }

    private fun calculateVideoBytes(photo: MotionPhoto): Long {
        return photo.effectiveVideoBytes
    }

    private fun calculateConvertedBytes(
        photo: MotionPhoto,
        mode: MotionPhotoProcessingMode
    ): Long {
        val videoBytes = calculateVideoBytes(photo)
        val photoBytes = calculatePhotoBytes(photo)
        return when (mode) {
            MotionPhotoProcessingMode.PHOTO_ONLY -> photoBytes
            MotionPhotoProcessingMode.VIDEO_ONLY -> videoBytes
            MotionPhotoProcessingMode.SPLIT_BOTH,
            MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD,
            MotionPhotoProcessingMode.CONVERT_APPLE_LIVE_PHOTO -> photoBytes + videoBytes
        }
    }
}
