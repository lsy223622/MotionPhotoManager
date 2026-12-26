package com.lsy223622.motionphotomanager.core

import java.io.OutputStream
import java.util.Locale
import java.util.UUID

/**
 * Unified lossless cross-format converter supporting two universal hub targets:
 * 1. Android Standard (Google Motion Photo 1.0 — single JPEG or HEIC preserving GainMap)
 * 2. Apple Live Photo (paired JPEG/HEIC with Apple MakerNote Tag 17 UUID + QuickTime MOV)
 */
object MotionPhotoConverter {

    private data class ResolvedConversionInput(
        val format: MotionPhotoFormat,
        val stillContainer: StillContainerType,
        val primarySpan: ByteSpan,
        val gainMapSpan: ByteSpan?,
        val hasGainMap: Boolean,
        val oldHeicXmpSpans: List<ByteSpan>,
        val videoSource: ByteSource,
        val videoSpan: ByteSpan,
        val videoContainer: VideoContainerType,
        val presentationTimestampUs: Long?
    )

    fun isAlreadyTarget(format: MotionPhotoFormat, target: ConversionTarget): Boolean {
        return when (target) {
            ConversionTarget.ANDROID_STANDARD ->
                format == MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1 ||
                    format == MotionPhotoFormat.XIAOMI_MOTION_PHOTO_JPEG
            ConversionTarget.APPLE_LIVE_PHOTO -> format == MotionPhotoFormat.APPLE_PAIRED
        }
    }

    fun convertToAndroidStandard(
        stillSource: ByteSource,
        companionVideoSource: ByteSource?,
        output: OutputStream
    ): ConversionStatus {
        val input = resolveInput(stillSource, companionVideoSource) ?: return ConversionStatus.FAILED
        if (isAlreadyTarget(input.format, ConversionTarget.ANDROID_STANDARD)) {
            return ConversionStatus.SKIPPED_ALREADY_TARGET
        }

        val ok = when (input.stillContainer) {
            StillContainerType.JPEG -> AndroidJpegMotionPhotoWriter.write(
                stillSource = stillSource,
                primarySpan = input.primarySpan,
                gainMapSpan = input.gainMapSpan,
                videoSource = input.videoSource,
                videoSpan = input.videoSpan,
                videoContainer = input.videoContainer,
                presentationTimestampUs = input.presentationTimestampUs,
                output = output
            )
            StillContainerType.HEIC -> AndroidHeicMotionPhotoWriter.write(
                heicSource = stillSource,
                hasGainMap = input.hasGainMap,
                oldMotionXmpSpans = input.oldHeicXmpSpans,
                videoSource = input.videoSource,
                videoSpan = input.videoSpan,
                videoContainer = input.videoContainer,
                presentationTimestampUs = input.presentationTimestampUs,
                output = output
            )
        }
        return if (ok) ConversionStatus.CONVERTED else ConversionStatus.FAILED
    }

    fun convertToAppleLivePhoto(
        stillSource: ByteSource,
        companionVideoSource: ByteSource?,
        stillOutput: OutputStream,
        movOutput: OutputStream,
        contentIdentifier: String = UUID.randomUUID().toString().uppercase(Locale.ROOT)
    ): ConversionStatus {
        val input = resolveInput(stillSource, companionVideoSource) ?: return ConversionStatus.FAILED
        if (isAlreadyTarget(input.format, ConversionTarget.APPLE_LIVE_PHOTO)) {
            return ConversionStatus.SKIPPED_ALREADY_TARGET
        }

        // Remux video first so unsupported codecs fail fast before writing the paired still
        val cleanVideoSpan = IsoBmffVideoCleaner.trimTrailingVendorUuid(input.videoSource, input.videoSpan)
        val muxResult = QuickTimeLivePhotoMuxer.remuxToAppleLiveMov(
            source = input.videoSource,
            videoSpan = cleanVideoSpan,
            contentIdentifier = contentIdentifier,
            stillImageTimeUs = input.presentationTimestampUs,
            output = movOutput
        )
        when (muxResult) {
            MuxResult.UNSUPPORTED_CODEC -> return ConversionStatus.UNSUPPORTED_CODEC
            MuxResult.FAILED -> return ConversionStatus.FAILED
            MuxResult.OK -> Unit
        }

        val stillOk = when (input.stillContainer) {
            StillContainerType.JPEG -> AppleMakerNoteExifWriter.writePairedStillJpeg(
                source = stillSource,
                primarySpan = input.primarySpan,
                gainMapSpan = input.gainMapSpan,
                contentIdentifier = contentIdentifier,
                output = stillOutput
            )
            StillContainerType.HEIC -> AppleMakerNoteExifWriter.writePairedStillHeic(
                source = stillSource,
                oldMotionXmpSpans = input.oldHeicXmpSpans,
                contentIdentifier = contentIdentifier,
                output = stillOutput
            )
        }
        return if (stillOk) ConversionStatus.CONVERTED else ConversionStatus.FAILED
    }

    private fun resolveInput(
        stillSource: ByteSource,
        companionVideoSource: ByteSource?
    ): ResolvedConversionInput? {
        if (companionVideoSource != null) {
            val stillProbe = PairedLivePhotoParser.inspectStill(stillSource) ?: return null
            val videoProbe = PairedLivePhotoParser.inspectVideo(companionVideoSource) ?: return null
            if (stillProbe.cleanLength <= 0L || videoProbe.cleanLength <= 16L) return null

            val primarySpan: ByteSpan
            val gainMapSpan: ByteSpan?
            val hasGainMap: Boolean
            if (stillProbe.stillContainer == StillContainerType.JPEG) {
                val primaryEnd = JpegStructureScanner.findJpegFrameEnd(stillSource, 0L, stillProbe.cleanLength)
                    .takeIf { it > 0L } ?: stillProbe.cleanLength
                primarySpan = ByteSpan(0L, primaryEnd)
                var detectedGainMap: ByteSpan? = null
                if (primaryEnd < stillProbe.cleanLength && JpegStructureScanner.isJpegAt(stillSource, primaryEnd)) {
                    val gmEnd = JpegStructureScanner.findJpegFrameEnd(stillSource, primaryEnd, stillProbe.cleanLength)
                    if (gmEnd > primaryEnd) {
                        detectedGainMap = ByteSpan(primaryEnd, gmEnd - primaryEnd)
                    }
                }
                gainMapSpan = detectedGainMap
                hasGainMap = detectedGainMap != null || stillProbe.hasGainMap
            } else {
                primarySpan = ByteSpan(0L, stillProbe.cleanLength)
                gainMapSpan = null
                hasGainMap = stillProbe.hasGainMap
            }

            return ResolvedConversionInput(
                format = stillProbe.format,
                stillContainer = stillProbe.stillContainer,
                primarySpan = primarySpan,
                gainMapSpan = gainMapSpan,
                hasGainMap = hasGainMap,
                oldHeicXmpSpans = emptyList(),
                videoSource = companionVideoSource,
                videoSpan = ByteSpan(0L, videoProbe.cleanLength),
                videoContainer = videoProbe.videoContainer,
                presentationTimestampUs = null
            )
        }

        val meta = MotionPhotoInspector.inspect(stillSource) ?: return null
        val videoSpan = meta.videoSpan ?: return null
        return ResolvedConversionInput(
            format = meta.format,
            stillContainer = meta.stillContainer,
            primarySpan = meta.primaryImageSpan,
            gainMapSpan = meta.gainMapSpan,
            hasGainMap = meta.hasGainMap,
            oldHeicXmpSpans = meta.heicXmpSanitizeSpans,
            videoSource = stillSource,
            videoSpan = videoSpan,
            videoContainer = meta.videoContainer,
            presentationTimestampUs = meta.presentationTimestampUs
        )
    }
}
