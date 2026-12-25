package com.lsy223622.motionphotomanager.core

import java.nio.charset.StandardCharsets

data class HuaweiHonorTrailerInfo(
    val format: MotionPhotoFormat,
    val trailerLength: Int,
    val declaredLength: Long,
    val videoStartOffset: Long,
    val videoLength: Long,
    val versionTag: String? = null
)

/**
 * Parses Huawei (40-byte) and Honor (60-byte versioned) ASCII trailers appended after the MP4 payload:
 * - Huawei 40B: [20B playRange][20B "LIVE_<mp4Len>"]
 * - Honor  60B: [20B "v2_fNN"][20B "startMs:durMs"][20B "LIVE_<mp4Len + 20>"]
 */
object HuaweiHonorTrailerParser {
    private const val FIELD_WIDTH = 20
    private val VERSION_TAG_REGEX = Regex("""^v\d+(?:_[A-Za-z0-9-]+)?$""")
    private val LIVE_FIELD_REGEX = Regex("""^LIVE_(\d+)$""")

    fun parse(source: ByteSource): HuaweiHonorTrailerInfo? {
        val total = source.length
        if (total < 64L) return null

        val tailSize = minOf(60L, total).toInt()
        val tail = source.readBytes(total - tailSize, tailSize)
        if (tail.size < 40) return null

        val lastField = String(tail, tail.size - FIELD_WIDTH, FIELD_WIDTH, StandardCharsets.US_ASCII).trim('\u0000', ' ')
        val liveMatch = LIVE_FIELD_REGEX.matchEntire(lastField) ?: return null
        val declaredLen = liveMatch.groupValues[1].toLongOrNull() ?: return null
        if (declaredLen <= 16L) return null

        // Check if preceding 60B window starts with an Honor version tag (e.g. "v2_f15")
        if (tail.size >= 60) {
            val versionField = String(tail, tail.size - 60, FIELD_WIDTH, StandardCharsets.US_ASCII).trim('\u0000', ' ')
            if (VERSION_TAG_REGEX.matches(versionField)) {
                val videoLen = declaredLen - FIELD_WIDTH
                val videoStart = total - 40L - declaredLen
                if (videoLen > 16L && videoStart > 0L && videoStart + videoLen <= total - 60L) {
                    return HuaweiHonorTrailerInfo(
                        format = MotionPhotoFormat.HONOR_LIVE_JPEG,
                        trailerLength = 60,
                        declaredLength = declaredLen,
                        videoStartOffset = videoStart,
                        videoLength = videoLen,
                        versionTag = versionField
                    )
                }
            }
        }

        // Huawei 40-byte legacy trailer
        val videoStart = total - 40L - declaredLen
        if (videoStart > 0L && videoStart + declaredLen <= total - 40L) {
            return HuaweiHonorTrailerInfo(
                format = MotionPhotoFormat.HUAWEI_LIVE_JPEG,
                trailerLength = 40,
                declaredLength = declaredLen,
                videoStartOffset = videoStart,
                videoLength = declaredLen
            )
        }

        return null
    }
}
