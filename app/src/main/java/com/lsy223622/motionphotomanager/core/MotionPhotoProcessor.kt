package com.lsy223622.motionphotomanager.core

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

object MotionPhotoProcessor {
    private const val TAG = "MotionPhotoProcessor"
    private const val STREAM_BUFFER_SIZE = 64 * 1024

    /**
     * Losslessly extracts the static image (preserving Ultra HDR GainMap when present)
     * according to the parsed [MotionPhotoMetadata].
     *
     * For JPEG containers, sanitization is applied strictly in-place within the primary JPEG
     * header segments (preserving byte offsets so MPF pointers into the GainMap JPEG remain
     * byte-exact), and all trailing SEF/AutoPlay/MP4/jxrs data after [MotionPhotoMetadata.stillSpan]
     * is stripped cleanly.
     */
    fun extractStaticImage(
        source: ByteSource,
        metadata: MotionPhotoMetadata,
        outputStream: OutputStream
    ): Boolean {
        return try {
            when (metadata.stillContainer) {
                StillContainerType.JPEG -> extractStaticJpeg(source, metadata, outputStream)
                StillContainerType.HEIC -> extractStaticHeic(source, metadata, outputStream)
            }
        } catch (e: Exception) {
            safeLogError("Error extracting static image", e)
            false
        }
    }

    /**
     * Losslessly extracts the exact clean primary video stream `[videoSpan.start, videoSpan.endExclusive)`,
     * excluding any trailing vendor metadata (Samsung SEFT, OPPO jxrs/subVideo, Huawei/Honor LIVE_, etc.).
     */
    fun extractVideo(
        source: ByteSource,
        metadata: MotionPhotoMetadata,
        outputStream: OutputStream
    ): Boolean {
        val videoSpan = metadata.videoSpan ?: return false
        if (videoSpan.start < 0L || videoSpan.length <= 0L || videoSpan.endExclusive > source.length) {
            return false
        }
        return try {
            copySpan(source, videoSpan.start, videoSpan.length, outputStream)
        } catch (e: Exception) {
            safeLogError("Error extracting video", e)
            false
        }
    }

    private fun extractStaticJpeg(
        source: ByteSource,
        metadata: MotionPhotoMetadata,
        outputStream: OutputStream
    ): Boolean {
        val stillSpan = metadata.stillSpan
        if (stillSpan.start != 0L || stillSpan.length <= 4L || stillSpan.endExclusive > source.length) {
            return false
        }

        // Only read & sanitize the primary JPEG header (before SOS, clamped to primaryImageSpan)
        val headerLimit = metadata.primaryHeaderEnd
            .coerceIn(0L, metadata.primaryImageSpan.length)
            .coerceAtMost(512L * 1024L)
            .toInt()

        if (headerLimit > 0) {
            val headerBytes = source.readBytes(0L, headerLimit)
            if (headerBytes.size != headerLimit) return false
            val sanitized = sanitizeXmpHeader(headerBytes)
            outputStream.write(sanitized)
        }

        // Stream the remainder of Primary JPEG + complete Ultra HDR GainMap JPEG untouched!
        val remainingOffset = headerLimit.toLong()
        val remainingLength = stillSpan.length - remainingOffset
        if (remainingLength > 0L) {
            if (!copySpan(source, remainingOffset, remainingLength, outputStream)) {
                return false
            }
        }
        return true
    }

    /**
     * Losslessly strips `mpvd` and `sefd` top-level boxes from a HEIC Motion Photo while
     * performing strictly equal-length XMP sanitization on MotionPhoto XMP blocks so that
     * all HEIC `iloc` item offsets, HEVC image tiles, and Ultra HDR GainMap (`tmap`/`hdrgm`)
     * remain 100% byte-accurate.
     */
    private fun extractStaticHeic(
        source: ByteSource,
        metadata: MotionPhotoMetadata,
        outputStream: OutputStream
    ): Boolean {
        val removeSorted = metadata.heicRemoveBoxSpans.sortedBy { it.start }
        val sanitizeSorted = metadata.heicXmpSanitizeSpans.sortedBy { it.start }

        // Also check if the HEIC Exif item carries any vendor-private motion flag (e.g. Xiaomi 0x8897,
        // OPPO oplus_*, or Apple MakerNote Tag 17) and prepare an equal-length in-place patch if needed.
        val exifPatch: Pair<ByteSpan, ByteArray>? = HeicMetadataRewriter.readPrimaryExifItem(source)?.let { item ->
            if (item.fileExtents.size == 1) {
                val copy = item.rawBlob.copyOf()
                val modified = JpegMetadataRewriter.sanitizeVendorExifFlagsInPlace(
                    buf = copy,
                    tiffStart = item.tiffOffsetInBlob,
                    stripXiaomi0x8897 = true,
                    stripOplusUserComment = true,
                    stripAppleContentIdentifier = true
                )
                if (modified) item.fileExtents[0] to copy else null
            } else {
                null
            }
        }

        val keptRanges = mutableListOf<ByteSpan>()
        var cursor = 0L
        for (rm in removeSorted) {
            if (rm.start > cursor) {
                keptRanges.add(ByteSpan(cursor, rm.start - cursor))
            }
            cursor = maxOf(cursor, rm.endExclusive)
        }
        if (cursor < source.length) {
            keptRanges.add(ByteSpan(cursor, source.length - cursor))
        }
        if (keptRanges.isEmpty()) return false

        data class PatchSpan(val span: ByteSpan, val precomputedBytes: ByteArray?)
        val allPatches = buildList {
            for (s in sanitizeSorted) add(PatchSpan(s, null))
            if (exifPatch != null) add(PatchSpan(exifPatch.first, exifPatch.second))
        }.sortedBy { it.span.start }

        for (range in keptRanges) {
            var pos = range.start
            val rangeEnd = range.endExclusive
            val overlappingPatches = allPatches.filter { it.span.start >= range.start && it.span.endExclusive <= rangeEnd }
            for (patch in overlappingPatches) {
                if (patch.span.start < pos) continue // skip overlapping safeguard
                if (patch.span.start > pos) {
                    if (!copySpan(source, pos, patch.span.start - pos, outputStream)) return false
                }
                val bytesToWrite = patch.precomputedBytes ?: run {
                    val rawXmp = source.readBytes(patch.span.start, patch.span.length.toInt())
                    if (rawXmp.size != patch.span.length.toInt()) return false
                    sanitizeXmpTextOnly(rawXmp)
                }
                outputStream.write(bytesToWrite)
                pos = patch.span.endExclusive
            }
            if (pos < rangeEnd) {
                if (!copySpan(source, pos, rangeEnd - pos, outputStream)) return false
            }
        }
        return true
    }

    private fun copySpan(
        source: ByteSource,
        startOffset: Long,
        length: Long,
        outputStream: OutputStream
    ): Boolean {
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var pos = startOffset
        var remaining = length
        while (remaining > 0L) {
            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
            val read = source.readAt(pos, buffer, 0, toRead)
            if (read <= 0) return false
            outputStream.write(buffer, 0, read)
            pos += read.toLong()
            remaining -= read.toLong()
        }
        return true
    }

    // ---- Legacy stream overloads (kept until Batch 5 migrates MotionPhotoRepository) ----

    fun extractStaticImage(
        inputStream: InputStream,
        outputStream: OutputStream,
        videoOffset: Long,
        totalLength: Long
    ): Boolean {
        try {
            val imageLength = totalLength - videoOffset
            if (imageLength <= 0) return false
            if (imageLength > Int.MAX_VALUE) return false

            val imageBuffer = ByteArrayOutputStream(imageLength.toInt())
            val buffer = ByteArray(8192)
            var bytesRemaining = imageLength

            while (bytesRemaining > 0) {
                val toRead =
                    if (bytesRemaining > buffer.size) buffer.size else bytesRemaining.toInt()
                val read = inputStream.read(buffer, 0, toRead)
                if (read == -1) return false
                imageBuffer.write(buffer, 0, read)
                bytesRemaining -= read
            }

            val sanitized = sanitizeXmpHeader(imageBuffer.toByteArray())
            outputStream.write(sanitized)
            return true
        } catch (e: Exception) {
            safeLogError("Error extracting static image", e)
            return false
        }
    }

    fun extractVideo(
        inputStream: InputStream,
        outputStream: OutputStream,
        videoOffset: Long,
        totalLength: Long
    ): Boolean {
        return try {
            val imageLength = totalLength - videoOffset
            if (imageLength <= 0L || videoOffset <= 0L) return false
            if (!skipFully(inputStream, imageLength)) return false

            val buffer = ByteArray(8192)
            while (true) {
                val read = inputStream.read(buffer)
                if (read == -1) break
                outputStream.write(buffer, 0, read)
            }
            true
        } catch (e: Exception) {
            safeLogError("Error extracting video", e)
            false
        }
    }

    private fun skipFully(inputStream: InputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        val buffer = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = inputStream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
                continue
            }
            val read = inputStream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read == -1) return false
            remaining -= read.toLong()
        }
        return true
    }

    /**
     * Strictly length-preserving in-place sanitization of EXIF/XMP motion flags.
     * Preserves Ultra HDR `hdrgm:*` metadata, `Primary` and `GainMap` directory entries,
     * and keeps all byte offsets (EXIF IFD, MPF -> GainMap JPEG) 100% invariant.
     */
    internal fun sanitizeXmpHeader(imageData: ByteArray): ByteArray {
        val scanLength = imageData.size
        if (scanLength <= 0) return imageData

        // 1. Structural in-place sanitization of vendor-private EXIF motion flags
        // (Xiaomi 0x8897 for any TIFF type/endianness/value, OPPO ColorOS UserComment oplus_*)
        JpegMetadataRewriter.sanitizeExifInJpegHeaderBytes(
            headerBytes = imageData,
            stripXiaomi0x8897 = true,
            stripOplusUserComment = true,
            stripAppleContentIdentifier = false
        )

        // 2. Length-preserving text sanitization of MakerNote JSON & XMP motion declarations
        return sanitizeXmpTextOnly(imageData)
    }

    private fun sanitizeXmpTextOnly(data: ByteArray): ByteArray {
        val scanLength = data.size
        if (scanLength <= 0) return data

        var header = String(data, 0, scanLength, Charsets.ISO_8859_1)

        val jsonRegexes = listOf(
            Regex("""("isDynamic"\s*:\s*)(true|1)"""),
            Regex("""("isMicroVideo"\s*:\s*)(true|1)"""),
            Regex("""("microVideo"\s*:\s*)(true|1)""")
        )
        jsonRegexes.forEach { regex ->
            header = regex.replace(header) { match ->
                val prefix = match.groupValues[1]
                val value = match.groupValues[2]
                val replacement = if (value == "true") "null" else "0"
                prefix + replacement.padEnd(value.length, ' ')
            }
        }

        // Remove MotionPhoto / MicroVideo / Oplus / vivo / Xiaomi / Meizu motion attributes
        val attrRegex = Regex(
            """(?:[A-Za-z0-9_]+:(?:MotionPhoto|MicroVideo|IsDynamicPhoto|VMotionPhoto|VMediaKitVersion|OLivePhoto|LivePhoto|LiveCover|LiveCrop|LiveMute)[A-Za-z0-9_]*|OpCamera:VideoLength|MiCamera:XMPMeta)\s*=\s*["'][^"']*["']"""
        )
        header = attrRegex.replace(header) { " ".repeat(it.value.length) }

        val elementRegex = Regex(
            """(?s)<(?:[A-Za-z0-9_]+:(?:MotionPhoto|MicroVideo|IsDynamicPhoto|VMotionPhoto|VMediaKitVersion|OLivePhoto|LivePhoto|LiveCover|LiveCrop|LiveMute)[A-Za-z0-9_]*|OpCamera:VideoLength|MiCamera:XMPMeta)[^>]*>.*?</(?:[A-Za-z0-9_]+:(?:MotionPhoto|MicroVideo|IsDynamicPhoto|VMotionPhoto|VMediaKitVersion|OLivePhoto|LivePhoto|LiveCover|LiveMute)[A-Za-z0-9_]*|OpCamera:VideoLength|MiCamera:XMPMeta)[^>]*>"""
        )
        header = elementRegex.replace(header) { " ".repeat(it.value.length) }

        val selfClosingRegex = Regex(
            """<(?:[A-Za-z0-9_]+:(?:MotionPhoto|MicroVideo|IsDynamicPhoto|VMotionPhoto|VMediaKitVersion|OLivePhoto|LivePhoto|LiveCover|LiveMute)[A-Za-z0-9_]*|OpCamera:VideoLength|MiCamera:XMPMeta)[^>]*/>"""
        )
        header = selfClosingRegex.replace(header) { " ".repeat(it.value.length) }

        // Remove only the MotionPhoto video <rdf:li> entry (preserving Primary & GainMap entries!)
        val motionItemRegex = Regex(
            """(?s)<rdf:li\b[^>]*>(?:(?!</rdf:li>).)*(?:Item:Semantic\s*=\s*["']MotionPhoto["']|Item:Mime\s*=\s*["']video/[^"']*["'])(?:(?!</rdf:li>).)*</rdf:li>"""
        )
        header = motionItemRegex.replace(header) { " ".repeat(it.value.length) }

        // Reset non-zero Item:Padding (e.g. Samsung S26U Primary Padding="503499" for stripped SEF/AutoPlay)
        val nonZeroPaddingRegex = Regex("""(Item:Padding\s*=\s*["'])([1-9]\d*)(["'])""")
        header = nonZeroPaddingRegex.replace(header) { match ->
            val fullLen = match.value.length
            val replaced = "${match.groupValues[1]}0${match.groupValues[3]}"
            replaced.padEnd(fullLen, ' ')
        }

        val patchedHeader = header.toByteArray(Charsets.ISO_8859_1)
        if (patchedHeader.size == scanLength) {
            System.arraycopy(patchedHeader, 0, data, 0, scanLength)
        }

        return data
    }

    private fun safeLogError(msg: String, e: Throwable) {
        runCatching { Log.e(TAG, msg, e) }
    }
}
