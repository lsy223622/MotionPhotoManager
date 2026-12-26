package com.lsy223622.motionphotomanager.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.lsy223622.motionphotomanager.core.ByteSource
import com.lsy223622.motionphotomanager.core.CachedHeadTailByteSource
import com.lsy223622.motionphotomanager.core.ConversionStatus
import com.lsy223622.motionphotomanager.core.ConversionTarget
import com.lsy223622.motionphotomanager.core.FileChannelByteSource
import com.lsy223622.motionphotomanager.core.MotionPhotoConverter
import com.lsy223622.motionphotomanager.core.MotionPhotoFormat
import com.lsy223622.motionphotomanager.core.MotionPhotoInspector
import com.lsy223622.motionphotomanager.core.MotionPhotoMetadata
import com.lsy223622.motionphotomanager.core.MotionPhotoProcessor
import com.lsy223622.motionphotomanager.core.PairedLivePhotoParser
import com.lsy223622.motionphotomanager.core.PairedStillProbe
import com.lsy223622.motionphotomanager.core.PairedVideoProbe
import com.lsy223622.motionphotomanager.core.StillContainerType
import com.lsy223622.motionphotomanager.core.VideoContainerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

enum class ProcessPhotoOutcome {
    SUCCESS,
    SKIPPED_ALREADY_TARGET,
    UNSUPPORTED_CODEC,
    FAILED
}

class MotionPhotoRepository(private val context: Context) {
    private val tag = "MotionPhotoRepository"
    private val scanCache = MotionPhotoScanCache(File(context.cacheDir, SCAN_CACHE_FILENAME)).also {
        runCatching { File(context.cacheDir, LEGACY_SCAN_CACHE_FILENAME).delete() }
    }

    private data class ImageCandidate(
        val id: Long,
        val uri: Uri,
        val name: String,
        val mimeType: String,
        val size: Long,
        val dateTaken: Long,
        val dateModified: Long,
        val width: Int,
        val height: Int,
        val relativePath: String
    )

    private data class CompanionVideoCandidate(
        val id: Long,
        val uri: Uri,
        val name: String,
        val size: Long,
        val format: MotionPhotoFormat,
        val videoContainer: VideoContainerType,
        val cleanLength: Long,
        val pairingId: String
    )

    suspend fun fetchMotionPhotos(relativePathFilter: String? = null): List<MotionPhoto> = withContext(Dispatchers.IO) {
        val cacheLock = Any()
        synchronized(cacheLock) { scanCache.load() }
        val motionPhotos = Collections.synchronizedList(mutableListOf<MotionPhoto>())
        val pairedStillCandidates = Collections.synchronizedList(mutableListOf<Pair<ImageCandidate, CachedImageProbe>>())
        val validImageIds = HashSet<Long>()
        val uncachedImages = mutableListOf<ImageCandidate>()

        val canReadVideos = hasVideoReadPermission()

        // 1. Scan all JPEG / HEIC / HEIF images without filename prefix whitelist
        val imageProjection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.MIME_TYPE)
            add(MediaStore.Images.Media.SIZE)
            add(MediaStore.Images.Media.DATE_TAKEN)
            add(MediaStore.Images.Media.DATE_MODIFIED)
            add(MediaStore.Images.Media.WIDTH)
            add(MediaStore.Images.Media.HEIGHT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Images.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        val imageSelection = buildString {
            append("${MediaStore.Images.Media.MIME_TYPE} IN (?, ?, ?)")
            append(" AND ${MediaStore.Images.Media.SIZE} >= ?")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                append(" AND ${MediaStore.MediaColumns.IS_TRASHED} = 0")
            }
            if (!relativePathFilter.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                append(" AND ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?")
            }
        }
        val imageSelectionArgs = buildList {
            add("image/jpeg")
            add("image/heic")
            add("image/heif")
            add(MIN_IMAGE_SIZE_BYTES.toString())
            if (!relativePathFilter.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add("%$relativePathFilter%")
            }
        }.toTypedArray()
        val sortOrder = "${MediaStore.Images.Media.DATE_TAKEN} DESC"

        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            imageProjection,
            imageSelection,
            imageSelectionArgs,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val dateTakenCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val dateModifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
            val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
            val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
            } else {
                -1
            }

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol).orEmpty()
                val mime = cursor.getString(mimeCol).orEmpty()
                val size = cursor.getLong(sizeCol)
                val dateTaken = cursor.getLong(dateTakenCol)
                val dateModified = cursor.getLong(dateModifiedCol)
                val width = cursor.getInt(widthCol)
                val height = cursor.getInt(heightCol)
                val relPath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

                validImageIds.add(id)
                val candidate = ImageCandidate(
                    id = id,
                    uri = uri,
                    name = name,
                    mimeType = mime,
                    size = size,
                    dateTaken = dateTaken,
                    dateModified = dateModified,
                    width = width,
                    height = height,
                    relativePath = relPath
                )

                val cached = synchronized(cacheLock) { scanCache.getImage(id, dateModified, size) }
                if (cached != null) {
                    collectImageProbeResult(candidate, cached, canReadVideos, motionPhotos, pairedStillCandidates)
                } else {
                    uncachedImages.add(candidate)
                }
            }
        }

        // Probe uncached images concurrently with 8 IO workers using 2-syscall CachedHeadTailByteSource
        if (uncachedImages.isNotEmpty()) {
            val semaphore = Semaphore(SCAN_CONCURRENCY)
            coroutineScope {
                uncachedImages.map { candidate ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val probe = probeImage(candidate)
                            synchronized(cacheLock) {
                                if (probe.kind == CachedProbeKind.NONE) {
                                    scanCache.putNegativeImage(candidate.id, candidate.dateModified, candidate.size)
                                } else {
                                    scanCache.putPositiveImage(candidate.id, candidate.dateModified, candidate.size, probe)
                                }
                            }
                            collectImageProbeResult(candidate, probe, canReadVideos, motionPhotos, pairedStillCandidates)
                        }
                    }
                }.awaitAll()
            }
        }

        // 2. If video permission is granted AND we found paired still candidates (vivo / Apple),
        //    scan companion videos (MP4/MOV <= 50 MB) and pair by exact pairingId!
        var validVideoIds: Set<Long>? = null
        if (canReadVideos && pairedStillCandidates.isNotEmpty()) {
            val (videoMap, seenVideoIds) = scanCompanionVideos(cacheLock, relativePathFilter)
            validVideoIds = seenVideoIds
            for ((img, imgProbe) in pairedStillCandidates) {
                val key = Pair(imgProbe.format, imgProbe.pairingId)
                val companion = videoMap[key] ?: continue
                motionPhotos.add(
                    MotionPhoto(
                        id = img.id,
                        uri = img.uri,
                        name = img.name,
                        size = img.size,
                        dateTaken = img.dateTaken,
                        dateModified = img.dateModified,
                        videoOffset = companion.cleanLength,
                        width = img.width,
                        height = img.height,
                        relativePath = img.relativePath,
                        mimeType = imgProbe.stillContainer.mimeType,
                        format = companion.format,
                        stillContainer = imgProbe.stillContainer,
                        videoContainer = companion.videoContainer,
                        stillSizeBytes = imgProbe.stillSizeBytes,
                        videoSizeBytes = companion.cleanLength,
                        videoStartOffset = 0L,
                        hasGainMap = imgProbe.hasGainMap,
                        companionVideoUri = companion.uri,
                        companionVideoSize = companion.size,
                        companionVideoName = companion.name
                    )
                )
            }
        }

        synchronized(cacheLock) {
            if (relativePathFilter.isNullOrBlank()) {
                scanCache.pruneMissing(validImageIds, validVideoIds)
            }
            scanCache.save()
        }

        val sorted = motionPhotos.toMutableList()
        sorted.sortByDescending { photo ->
            when {
                photo.dateTaken > 0L -> photo.dateTaken
                photo.dateModified > 0L -> photo.dateModified * 1000L
                else -> 0L
            }
        }
        sorted
    }

    private fun collectImageProbeResult(
        candidate: ImageCandidate,
        probe: CachedImageProbe,
        canReadVideos: Boolean,
        motionPhotos: MutableList<MotionPhoto>,
        pairedStillCandidates: MutableList<Pair<ImageCandidate, CachedImageProbe>>
    ) {
        when (probe.kind) {
            CachedProbeKind.SINGLE_FILE -> {
                val format = probe.format ?: MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1
                val videoOffsetFromEnd = if (probe.videoStartOffset > 0L) {
                    (candidate.size - probe.videoStartOffset).coerceAtLeast(0L)
                } else {
                    probe.videoSizeBytes
                }
                motionPhotos.add(
                    MotionPhoto(
                        id = candidate.id,
                        uri = candidate.uri,
                        name = candidate.name,
                        size = candidate.size,
                        dateTaken = candidate.dateTaken,
                        dateModified = candidate.dateModified,
                        videoOffset = videoOffsetFromEnd,
                        width = candidate.width,
                        height = candidate.height,
                        relativePath = candidate.relativePath,
                        mimeType = probe.stillContainer.mimeType,
                        format = format,
                        stillContainer = probe.stillContainer,
                        videoContainer = probe.videoContainer,
                        stillSizeBytes = probe.stillSizeBytes,
                        videoSizeBytes = probe.videoSizeBytes,
                        videoStartOffset = probe.videoStartOffset,
                        hasGainMap = probe.hasGainMap
                    )
                )
            }
            CachedProbeKind.PAIRED_STILL -> {
                if (canReadVideos && !probe.pairingId.isNullOrEmpty()) {
                    pairedStillCandidates.add(candidate to probe)
                }
            }
            else -> Unit
        }
    }

    private fun probeImage(candidate: ImageCandidate): CachedImageProbe {
        return openByteSource(candidate.uri)?.use { rawSrc ->
            val src = CachedHeadTailByteSource(rawSrc)
            val singleMeta = MotionPhotoInspector.inspect(src)
            if (singleMeta != null && singleMeta.videoSpan != null) {
                return@use CachedImageProbe(
                    kind = CachedProbeKind.SINGLE_FILE,
                    format = singleMeta.format,
                    stillContainer = singleMeta.stillContainer,
                    videoContainer = singleMeta.videoContainer,
                    stillSizeBytes = singleMeta.stillOutputLength,
                    videoStartOffset = singleMeta.videoSpan.start,
                    videoSizeBytes = singleMeta.videoSpan.length,
                    hasGainMap = singleMeta.hasGainMap
                )
            }

            val pairedStill = PairedLivePhotoParser.inspectStill(src)
            if (pairedStill != null) {
                return@use CachedImageProbe(
                    kind = CachedProbeKind.PAIRED_STILL,
                    format = pairedStill.format,
                    stillContainer = pairedStill.stillContainer,
                    videoContainer = if (pairedStill.format == MotionPhotoFormat.APPLE_PAIRED) {
                        VideoContainerType.QUICKTIME
                    } else {
                        VideoContainerType.MP4
                    },
                    stillSizeBytes = pairedStill.cleanLength,
                    videoStartOffset = -1L,
                    videoSizeBytes = 0L,
                    hasGainMap = pairedStill.hasGainMap,
                    pairingId = pairedStill.pairingId
                )
            }

            CachedImageProbe(kind = CachedProbeKind.NONE)
        } ?: CachedImageProbe(kind = CachedProbeKind.NONE)
    }

    private fun scanCompanionVideos(
        cacheLock: Any,
        relativePathFilter: String? = null
    ): Pair<Map<Pair<MotionPhotoFormat?, String?>, CompanionVideoCandidate>, Set<Long>> {
        val result = HashMap<Pair<MotionPhotoFormat?, String?>, CompanionVideoCandidate>()
        val seenIds = HashSet<Long>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED
        )
        val selection = buildString {
            append("${MediaStore.Video.Media.MIME_TYPE} IN (?, ?)")
            append(" AND ${MediaStore.Video.Media.SIZE} BETWEEN ? AND ?")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                append(" AND ${MediaStore.MediaColumns.IS_TRASHED} = 0")
            }
            if (!relativePathFilter.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                append(" AND ${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?")
            }
        }
        val selectionArgs = buildList {
            add("video/mp4")
            add("video/quicktime")
            add(MIN_VIDEO_SIZE_BYTES.toString())
            add(MAX_COMPANION_VIDEO_SIZE_BYTES.toString())
            if (!relativePathFilter.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add("%$relativePathFilter%")
            }
        }.toTypedArray()

        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol).orEmpty()
                val size = cursor.getLong(sizeCol)
                val mod = cursor.getLong(modCol)
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                seenIds.add(id)

                val cached = synchronized(cacheLock) { scanCache.getVideo(id, mod, size) }
                val probe = if (cached != null) {
                    cached
                } else {
                    openByteSource(uri)?.use { rawSrc ->
                        val src = CachedHeadTailByteSource(rawSrc)
                        val vp = PairedLivePhotoParser.inspectVideo(src)
                        if (vp != null) {
                            val entry = CachedVideoProbe(
                                kind = CachedProbeKind.PAIRED_VIDEO,
                                format = vp.format,
                                videoContainer = vp.videoContainer,
                                cleanLength = vp.cleanLength,
                                pairingId = vp.pairingId
                            )
                            synchronized(cacheLock) { scanCache.putPairedVideo(id, mod, size, entry) }
                            entry
                        } else {
                            synchronized(cacheLock) { scanCache.putNegativeVideo(id, mod, size) }
                            CachedVideoProbe(kind = CachedProbeKind.NONE)
                        }
                    } ?: CachedVideoProbe(kind = CachedProbeKind.NONE)
                }

                if (probe.kind == CachedProbeKind.PAIRED_VIDEO && probe.format != null && !probe.pairingId.isNullOrEmpty()) {
                    result[Pair(probe.format, probe.pairingId)] = CompanionVideoCandidate(
                        id = id,
                        uri = uri,
                        name = name,
                        size = size,
                        format = probe.format,
                        videoContainer = probe.videoContainer,
                        cleanLength = probe.cleanLength,
                        pairingId = probe.pairingId
                    )
                }
            }
        }
        return result to seenIds
    }

    suspend fun preparePreviewVideo(photo: MotionPhoto): String? = withContext(Dispatchers.IO) {
        try {
            val ext = photo.videoContainer.extension
            val previewFile = File(context.cacheDir, "preview_${photo.id}.$ext")
            if (previewFile.exists() && previewFile.length() > 0L) {
                previewFile.setLastModified(System.currentTimeMillis())
                return@withContext previewFile.absolutePath
            }

            val success = if (photo.companionVideoUri != null) {
                openByteSource(photo.companionVideoUri)?.use { vidSrc ->
                    val probe = PairedLivePhotoParser.inspectVideo(vidSrc)
                    previewFile.outputStream().use { out ->
                        if (probe != null) {
                            PairedLivePhotoParser.extractCleanVideo(vidSrc, probe, out)
                        } else {
                            copyEntireSource(vidSrc, out)
                        }
                    }
                } ?: false
            } else {
                openByteSource(photo.uri)?.use { src ->
                    val meta = MotionPhotoInspector.inspect(src) ?: return@use false
                    previewFile.outputStream().use { out ->
                        MotionPhotoProcessor.extractVideo(src, meta, out)
                    }
                } ?: false
            }

            if (success && previewFile.length() > 0L) {
                trimPreviewVideoCache(maxFiles = MAX_PREVIEW_CACHE_FILES)
                previewFile.absolutePath
            } else {
                runCatching { previewFile.delete() }
                null
            }
        } catch (e: Exception) {
            Log.e(tag, "Error preparing preview for ${photo.uri}", e)
            null
        }
    }

    suspend fun processPhoto(
        photo: MotionPhoto,
        mode: MotionPhotoProcessingMode
    ): ProcessPhotoOutcome = withContext(Dispatchers.IO) {
        try {
            val conversionTarget = mode.conversionTarget
            if (conversionTarget != null) {
                if (MotionPhotoConverter.isAlreadyTarget(photo.format, conversionTarget)) {
                    return@withContext ProcessPhotoOutcome.SKIPPED_ALREADY_TARGET
                }
                val sourceRelativePath = querySourceRelativePath(photo.uri)
                val originalUri = runCatching { MediaStore.setRequireOriginal(photo.uri) }
                    .getOrDefault(photo.uri)
                val originalVideoUri = photo.companionVideoUri?.let { compUri ->
                    runCatching { MediaStore.setRequireOriginal(compUri) }.getOrDefault(compUri)
                }
                return@withContext convertPhoto(
                    photo = photo,
                    stillSourceUri = originalUri,
                    videoSourceUri = originalVideoUri,
                    target = conversionTarget,
                    relativePath = sourceRelativePath
                )
            }

            val sourceRelativePath = querySourceRelativePath(photo.uri)
            val originalUri = runCatching { MediaStore.setRequireOriginal(photo.uri) }
                .getOrDefault(photo.uri)

            if (photo.companionVideoUri != null) {
                val originalVideoUri = runCatching { MediaStore.setRequireOriginal(photo.companionVideoUri) }
                    .getOrDefault(photo.companionVideoUri)
                val ok = processPairedPhoto(
                    photo = photo,
                    stillSourceUri = originalUri,
                    videoSourceUri = originalVideoUri,
                    mode = mode,
                    relativePath = sourceRelativePath
                )
                return@withContext if (ok) ProcessPhotoOutcome.SUCCESS else ProcessPhotoOutcome.FAILED
            }

            openByteSource(originalUri)?.use { src ->
                val meta = MotionPhotoInspector.inspect(src) ?: return@withContext ProcessPhotoOutcome.FAILED
                val ok = when (mode) {
                    MotionPhotoProcessingMode.PHOTO_ONLY -> exportSingleStill(photo, src, meta, sourceRelativePath)
                    MotionPhotoProcessingMode.VIDEO_ONLY -> exportSingleVideo(photo, src, meta, sourceRelativePath)
                    MotionPhotoProcessingMode.SPLIT_BOTH -> exportSingleBoth(photo, src, meta, sourceRelativePath)
                    MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD,
                    MotionPhotoProcessingMode.CONVERT_APPLE_LIVE_PHOTO -> false
                }
                return@withContext if (ok) ProcessPhotoOutcome.SUCCESS else ProcessPhotoOutcome.FAILED
            } ?: ProcessPhotoOutcome.FAILED
        } catch (e: Exception) {
            Log.e(tag, "Error processing photo ${photo.uri}", e)
            ProcessPhotoOutcome.FAILED
        }
    }

    private fun convertPhoto(
        photo: MotionPhoto,
        stillSourceUri: Uri,
        videoSourceUri: Uri?,
        target: ConversionTarget,
        relativePath: String?
    ): ProcessPhotoOutcome {
        val stillSrc = openByteSource(stillSourceUri) ?: return ProcessPhotoOutcome.FAILED
        val companionSrc = if (videoSourceUri != null) {
            openByteSource(videoSourceUri) ?: run {
                stillSrc.close()
                return ProcessPhotoOutcome.FAILED
            }
        } else {
            null
        }

        return stillSrc.use { sSrc ->
            try {
                when (target) {
                    ConversionTarget.ANDROID_STANDARD -> {
                        val targetUri = createPendingImage(
                            displayName = MotionPhotoNaming.buildAndroidMotionPhotoName(photo.name, photo.stillContainer),
                            mimeType = photo.stillContainer.mimeType,
                            photo = photo,
                            relativePath = relativePath
                        ) ?: return ProcessPhotoOutcome.FAILED

                        val status = context.contentResolver.openOutputStream(targetUri)?.use { out ->
                            MotionPhotoConverter.convertToAndroidStandard(sSrc, companionSrc, out)
                        } ?: ConversionStatus.FAILED

                        if (status == ConversionStatus.CONVERTED && publishPendingImage(targetUri)) {
                            ProcessPhotoOutcome.SUCCESS
                        } else {
                            context.contentResolver.delete(targetUri, null, null)
                            status.toOutcome()
                        }
                    }

                    ConversionTarget.APPLE_LIVE_PHOTO -> {
                        val stillUri = createPendingImage(
                            displayName = MotionPhotoNaming.buildAppleLiveStillName(photo.name, photo.stillContainer),
                            mimeType = photo.stillContainer.mimeType,
                            photo = photo,
                            relativePath = relativePath
                        ) ?: return ProcessPhotoOutcome.FAILED
                        val videoUri = createPendingVideo(
                            displayName = MotionPhotoNaming.buildAppleLiveVideoName(photo.name),
                            mimeType = VideoContainerType.QUICKTIME.mimeType,
                            photo = photo,
                            relativePath = relativePath
                        ) ?: run {
                            context.contentResolver.delete(stillUri, null, null)
                            return ProcessPhotoOutcome.FAILED
                        }

                        val status = context.contentResolver.openOutputStream(stillUri)?.use { stillOut ->
                            context.contentResolver.openOutputStream(videoUri)?.use { movOut ->
                                MotionPhotoConverter.convertToAppleLivePhoto(
                                    stillSource = sSrc,
                                    companionVideoSource = companionSrc,
                                    stillOutput = stillOut,
                                    movOutput = movOut
                                )
                            }
                        } ?: ConversionStatus.FAILED

                        if (status == ConversionStatus.CONVERTED &&
                            publishPendingImage(stillUri) &&
                            publishPendingVideo(videoUri)
                        ) {
                            ProcessPhotoOutcome.SUCCESS
                        } else {
                            context.contentResolver.delete(stillUri, null, null)
                            context.contentResolver.delete(videoUri, null, null)
                            status.toOutcome()
                        }
                    }
                }
            } finally {
                runCatching { companionSrc?.close() }
            }
        }
    }

    private fun ConversionStatus.toOutcome(): ProcessPhotoOutcome = when (this) {
        ConversionStatus.CONVERTED -> ProcessPhotoOutcome.FAILED // publish failed
        ConversionStatus.SKIPPED_ALREADY_TARGET -> ProcessPhotoOutcome.SKIPPED_ALREADY_TARGET
        ConversionStatus.UNSUPPORTED_CODEC -> ProcessPhotoOutcome.UNSUPPORTED_CODEC
        ConversionStatus.FAILED -> ProcessPhotoOutcome.FAILED
    }

    private fun processPairedPhoto(
        photo: MotionPhoto,
        stillSourceUri: Uri,
        videoSourceUri: Uri,
        mode: MotionPhotoProcessingMode,
        relativePath: String?
    ): Boolean {
        return when (mode) {
            MotionPhotoProcessingMode.PHOTO_ONLY -> exportPairedStill(photo, stillSourceUri, relativePath)
            MotionPhotoProcessingMode.VIDEO_ONLY -> exportPairedVideo(photo, videoSourceUri, relativePath)
            MotionPhotoProcessingMode.SPLIT_BOTH -> {
                val stillUri = createPendingImage(
                    displayName = MotionPhotoNaming.buildStillName(photo.name, photo.stillContainer),
                    mimeType = photo.stillContainer.mimeType,
                    photo = photo,
                    relativePath = relativePath
                ) ?: return false
                val videoUri = createPendingVideo(
                    displayName = MotionPhotoNaming.buildVideoName(photo.name, photo.videoContainer),
                    mimeType = photo.videoContainer.mimeType,
                    photo = photo,
                    relativePath = relativePath
                ) ?: run {
                    context.contentResolver.delete(stillUri, null, null)
                    return false
                }

                val stillOk = writePairedStillToUri(stillSourceUri, stillUri)
                val videoOk = writePairedVideoToUri(videoSourceUri, videoUri)
                if (stillOk && videoOk && publishPendingImage(stillUri) && publishPendingVideo(videoUri)) {
                    true
                } else {
                    context.contentResolver.delete(stillUri, null, null)
                    context.contentResolver.delete(videoUri, null, null)
                    false
                }
            }
            MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD,
            MotionPhotoProcessingMode.CONVERT_APPLE_LIVE_PHOTO -> false
        }
    }

    private fun exportSingleStill(
        photo: MotionPhoto,
        src: ByteSource,
        meta: MotionPhotoMetadata,
        relativePath: String?
    ): Boolean {
        val targetUri = createPendingImage(
            displayName = MotionPhotoNaming.buildStillName(photo.name, meta.stillContainer),
            mimeType = meta.stillContainer.mimeType,
            photo = photo,
            relativePath = relativePath
        ) ?: return false

        val success = context.contentResolver.openOutputStream(targetUri)?.use { out ->
            MotionPhotoProcessor.extractStaticImage(src, meta, out)
        } ?: false

        return finalizePending(targetUri, success, isImage = true)
    }

    private fun exportSingleVideo(
        photo: MotionPhoto,
        src: ByteSource,
        meta: MotionPhotoMetadata,
        relativePath: String?
    ): Boolean {
        val targetUri = createPendingVideo(
            displayName = MotionPhotoNaming.buildVideoName(photo.name, meta.videoContainer),
            mimeType = meta.videoContainer.mimeType,
            photo = photo,
            relativePath = relativePath
        ) ?: return false

        val success = context.contentResolver.openOutputStream(targetUri)?.use { out ->
            MotionPhotoProcessor.extractVideo(src, meta, out)
        } ?: false

        return finalizePending(targetUri, success, isImage = false)
    }

    private fun exportSingleBoth(
        photo: MotionPhoto,
        src: ByteSource,
        meta: MotionPhotoMetadata,
        relativePath: String?
    ): Boolean {
        val imageUri = createPendingImage(
            displayName = MotionPhotoNaming.buildStillName(photo.name, meta.stillContainer),
            mimeType = meta.stillContainer.mimeType,
            photo = photo,
            relativePath = relativePath
        ) ?: return false
        val videoUri = createPendingVideo(
            displayName = MotionPhotoNaming.buildVideoName(photo.name, meta.videoContainer),
            mimeType = meta.videoContainer.mimeType,
            photo = photo,
            relativePath = relativePath
        ) ?: run {
            context.contentResolver.delete(imageUri, null, null)
            return false
        }

        val imageOk = context.contentResolver.openOutputStream(imageUri)?.use { out ->
            MotionPhotoProcessor.extractStaticImage(src, meta, out)
        } ?: false
        val videoOk = context.contentResolver.openOutputStream(videoUri)?.use { out ->
            MotionPhotoProcessor.extractVideo(src, meta, out)
        } ?: false

        return if (imageOk && videoOk && publishPendingImage(imageUri) && publishPendingVideo(videoUri)) {
            true
        } else {
            context.contentResolver.delete(imageUri, null, null)
            context.contentResolver.delete(videoUri, null, null)
            false
        }
    }

    private fun exportPairedStill(photo: MotionPhoto, stillSourceUri: Uri, relativePath: String?): Boolean {
        val targetUri = createPendingImage(
            displayName = MotionPhotoNaming.buildStillName(photo.name, photo.stillContainer),
            mimeType = photo.stillContainer.mimeType,
            photo = photo,
            relativePath = relativePath
        ) ?: return false
        val ok = writePairedStillToUri(stillSourceUri, targetUri)
        return finalizePending(targetUri, ok, isImage = true)
    }

    private fun exportPairedVideo(photo: MotionPhoto, videoSourceUri: Uri, relativePath: String?): Boolean {
        val targetUri = createPendingVideo(
            displayName = MotionPhotoNaming.buildVideoName(photo.name, photo.videoContainer),
            mimeType = photo.videoContainer.mimeType,
            photo = photo,
            relativePath = relativePath
        ) ?: return false
        val ok = writePairedVideoToUri(videoSourceUri, targetUri)
        return finalizePending(targetUri, ok, isImage = false)
    }

    private fun writePairedStillToUri(sourceUri: Uri, targetUri: Uri): Boolean {
        return openByteSource(sourceUri)?.use { src ->
            val probe: PairedStillProbe? = PairedLivePhotoParser.inspectStill(src)
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                if (probe != null) {
                    PairedLivePhotoParser.extractCleanStill(src, probe, out)
                } else {
                    copyEntireSource(src, out)
                }
            }
        } ?: false
    }

    private fun writePairedVideoToUri(sourceUri: Uri, targetUri: Uri): Boolean {
        return openByteSource(sourceUri)?.use { src ->
            val probe: PairedVideoProbe? = PairedLivePhotoParser.inspectVideo(src)
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                if (probe != null) {
                    PairedLivePhotoParser.extractCleanVideo(src, probe, out)
                } else {
                    copyEntireSource(src, out)
                }
            }
        } ?: false
    }

    private fun finalizePending(targetUri: Uri, writeSuccess: Boolean, isImage: Boolean): Boolean {
        return if (writeSuccess) {
            val published = if (isImage) publishPendingImage(targetUri) else publishPendingVideo(targetUri)
            if (published) {
                true
            } else {
                context.contentResolver.delete(targetUri, null, null)
                false
            }
        } else {
            context.contentResolver.delete(targetUri, null, null)
            false
        }
    }

    private fun createPendingImage(
        displayName: String,
        mimeType: String,
        photo: MotionPhoto,
        relativePath: String?
    ): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.DATE_TAKEN, photo.dateTaken)
            put(MediaStore.Images.Media.DATE_ADDED, photo.dateTaken / 1000)
            put(MediaStore.Images.Media.DATE_MODIFIED, photo.dateModified)
            put(MediaStore.Images.Media.RELATIVE_PATH, relativePath ?: (Environment.DIRECTORY_DCIM + "/Camera"))
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        return context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    }

    private fun createPendingVideo(
        displayName: String,
        mimeType: String,
        photo: MotionPhoto,
        relativePath: String?
    ): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, mimeType)
            put(MediaStore.Video.Media.DATE_TAKEN, photo.dateTaken)
            put(MediaStore.Video.Media.DATE_ADDED, photo.dateTaken / 1000)
            put(MediaStore.Video.Media.DATE_MODIFIED, photo.dateModified)
            put(MediaStore.Video.Media.RELATIVE_PATH, relativePath ?: (Environment.DIRECTORY_DCIM + "/Camera"))
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        return context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
    }

    private fun publishPendingImage(uri: Uri): Boolean {
        val values = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        return context.contentResolver.update(uri, values, null, null) > 0
    }

    private fun publishPendingVideo(uri: Uri): Boolean {
        val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
        return context.contentResolver.update(uri, values, null, null) > 0
    }

    private fun openByteSource(uri: Uri): ByteSource? {
        return runCatching {
            val afd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: return null
            val fis = afd.createInputStream()
            val channel = fis.channel
            val length = if (afd.length > 0L) afd.length else channel.size()
            FileChannelByteSource(
                channel = channel,
                length = length,
                owner = java.io.Closeable {
                    runCatching { fis.close() }
                    runCatching { afd.close() }
                }
            )
        }.getOrNull()
    }

    private fun copyEntireSource(src: ByteSource, out: java.io.OutputStream): Boolean {
        val buf = ByteArray(64 * 1024)
        var pos = 0L
        while (pos < src.length) {
            val toRead = minOf(buf.size.toLong(), src.length - pos).toInt()
            val read = src.readAt(pos, buf, 0, toRead)
            if (read <= 0) return false
            out.write(buf, 0, read)
            pos += read.toLong()
        }
        return true
    }

    private fun hasVideoReadPermission(): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            }
            else -> {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            }
        }
    }

    private fun trimPreviewVideoCache(maxFiles: Int) {
        val cachedFiles = context.cacheDir.listFiles { file ->
            file.isFile && file.name.startsWith("preview_") &&
                (file.name.endsWith(".mp4") || file.name.endsWith(".mov"))
        } ?: return
        if (cachedFiles.size <= maxFiles) return

        cachedFiles
            .sortedByDescending { it.lastModified() }
            .drop(maxFiles)
            .forEach { staleFile -> runCatching { staleFile.delete() } }
    }

    private fun querySourceRelativePath(uri: Uri): String? {
        val projection = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH)
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val index = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            if (index == -1) return null
            return cursor.getString(index)
        }
        return null
    }

    private companion object {
        const val LEGACY_SCAN_CACHE_FILENAME = "motion_photo_scan_cache_v1.tsv"
        const val SCAN_CACHE_FILENAME = "motion_photo_scan_cache_v2.tsv"
        const val SCAN_CONCURRENCY = 8
        const val MIN_IMAGE_SIZE_BYTES = 64L * 1024L
        const val MIN_VIDEO_SIZE_BYTES = 16L * 1024L
        const val MAX_COMPANION_VIDEO_SIZE_BYTES = 50L * 1024L * 1024L
        const val MAX_PREVIEW_CACHE_FILES = 20
    }
}
