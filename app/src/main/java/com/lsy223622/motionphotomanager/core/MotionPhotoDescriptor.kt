package com.lsy223622.motionphotomanager.core

enum class StillContainerType(val mimeType: String, val extension: String) {
    JPEG("image/jpeg", "jpg"),
    HEIC("image/heic", "heic")
}

enum class VideoContainerType(val mimeType: String, val extension: String) {
    MP4("video/mp4", "mp4"),
    QUICKTIME("video/quicktime", "mov")
}

enum class MotionPhotoFormat {
    GOOGLE_MOTION_PHOTO_V1,
    GOOGLE_MICRO_VIDEO_V1,
    XIAOMI_MOTION_PHOTO_JPEG,
    XIAOMI_MICRO_VIDEO_JPEG,
    SAMSUNG_SEF_JPEG,
    SAMSUNG_HEIC,
    OPPO_OLIVE_JPEG,
    VIVO_SINGLE_JPEG,
    VIVO_PAIRED,
    HUAWEI_LIVE_JPEG,
    HONOR_LIVE_JPEG,
    MEIZU_LEGACY_JPEG,
    APPLE_PAIRED
}

data class ByteSpan(
    val start: Long,
    val length: Long
) {
    val endExclusive: Long
        get() = start + length
}

/**
 * Semantic structural description of a Motion Photo / Live Photo.
 * Designed both for lossless extraction (preserving Ultra HDR GainMaps) and
 * future cross-format conversion/remuxing.
 */
data class MotionPhotoMetadata(
    val format: MotionPhotoFormat,
    val stillContainer: StillContainerType,
    val videoContainer: VideoContainerType,
    val totalLength: Long,
    val primaryImageSpan: ByteSpan,
    val stillSpan: ByteSpan,
    val gainMapSpan: ByteSpan? = null,
    val videoSpan: ByteSpan? = null,
    val primaryHeaderEnd: Long = primaryImageSpan.length,
    val presentationTimestampUs: Long? = null,
    val pairingId: String? = null,
    val heicRemoveBoxSpans: List<ByteSpan> = emptyList(),
    val heicXmpSanitizeSpans: List<ByteSpan> = emptyList(),
    val heicHasGainMap: Boolean = false
) {
    val hasGainMap: Boolean
        get() = gainMapSpan != null || heicHasGainMap

    val isPairedFormat: Boolean
        get() = format == MotionPhotoFormat.VIVO_PAIRED || format == MotionPhotoFormat.APPLE_PAIRED

    val stillOutputLength: Long
        get() = when (stillContainer) {
            StillContainerType.JPEG -> stillSpan.length
            StillContainerType.HEIC -> (totalLength - heicRemoveBoxSpans.sumOf { it.length }).coerceAtLeast(0L)
        }

    val videoOffsetFromEnd: Long
        get() = videoSpan?.let { totalLength - it.start } ?: 0L
}
