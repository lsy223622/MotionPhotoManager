package com.lsy223622.motionphotomanager.core

import java.nio.charset.StandardCharsets

enum class ConversionTarget {
    ANDROID_STANDARD,
    APPLE_LIVE_PHOTO
}

enum class ConversionStatus {
    CONVERTED,
    SKIPPED_ALREADY_TARGET,
    UNSUPPORTED_CODEC,
    FAILED
}

data class MovieTiming(
    val timescale: Long,
    val duration: Long
) {
    val durationUs: Long
        get() = if (timescale > 0L) (duration * 1_000_000L) / timescale else 0L
}

object IsoBmffVideoCleaner {

    /**
     * Trims trailing top-level vendor `uuid` boxes that appear strictly after both `moov` and `mdat`
     * (e.g. vivo S60's 519 KB trailing `uuid` boxes or Honor EIS `uuid` boxes).
     * Because trimmed boxes sit after `mdat`, chunk offsets (`stco`/`co64`) remain 100% valid.
     */
    fun trimTrailingVendorUuid(source: ByteSource, videoSpan: ByteSpan): ByteSpan {
        if (videoSpan.length <= 8L || videoSpan.endExclusive > source.length) return videoSpan
        val boxes = IsoBmffScanner.listTopLevelBoxes(source, videoSpan.start, videoSpan.endExclusive)
        if (boxes.isEmpty()) return videoSpan

        val lastMediaIdx = boxes.indexOfLast { it.type == "moov" || it.type == "mdat" }
        if (lastMediaIdx < 0 || lastMediaIdx == boxes.lastIndex) return videoSpan

        var keepLastIdx = boxes.lastIndex
        while (keepLastIdx > lastMediaIdx && boxes[keepLastIdx].type == "uuid") {
            keepLastIdx--
        }
        val newEnd = boxes[keepLastIdx].endExclusive
        return ByteSpan(videoSpan.start, (newEnd - videoSpan.start).coerceAtLeast(0L))
    }

    /**
     * Reads `(timescale, duration)` from the movie header (`moov/mvhd`) of an MP4/MOV video slice.
     */
    fun readMovieTiming(source: ByteSource, videoSpan: ByteSpan): MovieTiming? {
        val boxes = IsoBmffScanner.listTopLevelBoxes(source, videoSpan.start, videoSpan.endExclusive)
        val moov = boxes.firstOrNull { it.type == "moov" } ?: return null
        val children = IsoBmffScanner.listTopLevelBoxes(source, moov.payloadOffset, moov.endExclusive)
        val mvhd = children.firstOrNull { it.type == "mvhd" } ?: return null
        val header = source.readBytes(mvhd.payloadOffset, minOf(36L, mvhd.payloadSize).toInt())
        if (header.size < 20) return null

        val version = header[0].toInt() and 0xFF
        return if (version == 1) {
            if (header.size < 32) return null
            val timescale = IsoBmffScanner.readUInt32BE(header, 20)
            val duration = IsoBmffScanner.readInt64BE(header, 24)
            if (timescale > 0L && duration >= 0L) MovieTiming(timescale, duration) else null
        } else {
            val timescale = IsoBmffScanner.readUInt32BE(header, 12)
            val duration = IsoBmffScanner.readUInt32BE(header, 16)
            if (timescale > 0L && duration >= 0L) MovieTiming(timescale, duration) else null
        }
    }

    /**
     * Inspects top-level `ftyp` major brand of a video slice.
     */
    fun readMajorBrand(source: ByteSource, videoSpan: ByteSpan): String? {
        val ftyp = IsoBmffScanner.readBoxHeader(source, videoSpan.start, videoSpan.endExclusive) ?: return null
        if (ftyp.type != "ftyp") return null
        return ftyp.majorBrand
    }

    internal fun buildBox(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        val size = out.size
        out[0] = ((size ushr 24) and 0xFF).toByte()
        out[1] = ((size ushr 16) and 0xFF).toByte()
        out[2] = ((size ushr 8) and 0xFF).toByte()
        out[3] = (size and 0xFF).toByte()
        val t = type.toByteArray(StandardCharsets.US_ASCII)
        System.arraycopy(t, 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }
}
