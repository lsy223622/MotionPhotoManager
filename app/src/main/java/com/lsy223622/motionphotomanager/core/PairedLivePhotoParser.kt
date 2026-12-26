package com.lsy223622.motionphotomanager.core

import java.io.OutputStream
import java.nio.charset.StandardCharsets

data class PairedStillProbe(
    val format: MotionPhotoFormat,
    val stillContainer: StillContainerType,
    val pairingId: String,
    val cleanLength: Long,
    val hasGainMap: Boolean = false
)

data class PairedVideoProbe(
    val format: MotionPhotoFormat,
    val videoContainer: VideoContainerType,
    val pairingId: String,
    val cleanLength: Long
)

/**
 * Detects and extracts clean payloads for dual-file (paired) Live Photos:
 * - vivo / iQOO dual-file (`.jpg` + `.mp4` with identical 223B `vivo{...}` + 15B magic footer)
 * - Apple iOS Live Photo (`.heic`/`.jpg` with Apple MakerNote Tag 17 UUID + `.mov` with
 *   `com.apple.quicktime.content.identifier` in `moov/meta/keys+ilst`)
 */
object PairedLivePhotoParser {
    private const val STREAM_BUFFER_SIZE = 64 * 1024

    // vivo dual-file 15-byte trailing magic: FF FF FF FF 1B 2A 39 48 57 66 75 84 93 A2 B3
    private val VIVO_TRAILER_MAGIC = byteArrayOf(
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0x1B, 0x2A, 0x39, 0x48, 0x57, 0x66, 0x75,
        0x84.toByte(), 0x93.toByte(), 0xA2.toByte(), 0xB3.toByte()
    )
    private val VIVO_PREFIX = "vivo{".toByteArray(StandardCharsets.US_ASCII)
    private val VIVO_LIVE_ID_REGEX = Regex(""""com\.android\.camera\.livephoto"\s*:\s*"([^"]+)"""")

    private val APPLE_MAKERNOTE_HEADER = "Apple iOS\u0000".toByteArray(StandardCharsets.US_ASCII)
    private const val APPLE_CONTENT_ID_KEY = "com.apple.quicktime.content.identifier"

    fun inspectStill(source: ByteSource): PairedStillProbe? {
        if (source.length < 32L) return null
        val container = when {
            JpegStructureScanner.isJpegAt(source, 0L) -> StillContainerType.JPEG
            HeicMotionPhotoParser.isHeicAt(source) -> StillContainerType.HEIC
            else -> return null
        }

        // 1. vivo dual-file footer check (O(1) tail read)
        parseVivoFooter(source)?.let { (liveId, footerStart) ->
            // Ensure this is NOT a single-file vivo motion photo (single-file has MP4 box, not raw "vivo{" after EOI)
            return PairedStillProbe(
                format = MotionPhotoFormat.VIVO_PAIRED,
                stillContainer = container,
                pairingId = liveId,
                cleanLength = footerStart,
                hasGainMap = false
            )
        }

        // 2. Apple Live Photo ContentIdentifier in EXIF Apple MakerNote Tag 17 (0x0011)
        parseAppleStillContentIdentifier(source, container)?.let { (uuid, hasGainMap) ->
            return PairedStillProbe(
                format = MotionPhotoFormat.APPLE_PAIRED,
                stillContainer = container,
                pairingId = uuid,
                cleanLength = source.length,
                hasGainMap = hasGainMap
            )
        }

        return null
    }

    fun inspectVideo(source: ByteSource): PairedVideoProbe? {
        if (source.length < 32L) return null
        val ftyp = IsoBmffScanner.readBoxHeader(source, 0L) ?: return null
        if (ftyp.type != "ftyp") return null
        val majorBrand = ftyp.majorBrand ?: return null

        // 1. vivo dual-file companion MP4 check
        parseVivoFooter(source)?.let { (liveId, footerStart) ->
            val videoContainer = if (majorBrand == "qt  ") VideoContainerType.QUICKTIME else VideoContainerType.MP4
            return PairedVideoProbe(
                format = MotionPhotoFormat.VIVO_PAIRED,
                videoContainer = videoContainer,
                pairingId = liveId,
                cleanLength = footerStart
            )
        }

        // 2. Apple QuickTime MOV companion video check
        if (majorBrand == "qt  ") {
            val contentId = parseAppleMovContentIdentifier(source)
            if (contentId != null) {
                return PairedVideoProbe(
                    format = MotionPhotoFormat.APPLE_PAIRED,
                    videoContainer = VideoContainerType.QUICKTIME,
                    pairingId = contentId,
                    cleanLength = source.length
                )
            }
        }

        return null
    }

    fun extractCleanStill(
        source: ByteSource,
        probe: PairedStillProbe,
        outputStream: OutputStream
    ): Boolean {
        if (probe.cleanLength <= 0L || probe.cleanLength > source.length) return false
        if (probe.format == MotionPhotoFormat.APPLE_PAIRED) {
            return extractSanitizedAppleStill(source, probe, outputStream)
        }
        return copyRange(source, 0L, probe.cleanLength, outputStream)
    }

    /**
     * Losslessly extracts a static still from an Apple Live Photo by zeroing Apple MakerNote
     * Tag 17 (`0x0011` ContentIdentifier UUID) strictly in-place so the exported still preserves
     * exact byte length, EXIF, and Apple HDRGainMap while never re-pairing with the `.mov` file.
     */
    private fun extractSanitizedAppleStill(
        source: ByteSource,
        probe: PairedStillProbe,
        outputStream: OutputStream
    ): Boolean {
        return when (probe.stillContainer) {
            StillContainerType.JPEG -> {
                val scan = JpegStructureScanner.scanHeaders(source, 0L)
                val headerLimit = (scan?.sosOffset ?: minOf(probe.cleanLength, 512L * 1024L))
                    .coerceIn(0L, probe.cleanLength)
                    .coerceAtMost(512L * 1024L)
                    .toInt()
                if (headerLimit > 0) {
                    val headerBytes = source.readBytes(0L, headerLimit)
                    if (headerBytes.size != headerLimit) return false
                    JpegMetadataRewriter.sanitizeExifInJpegHeaderBytes(
                        headerBytes = headerBytes,
                        stripXiaomi0x8897 = true,
                        stripOplusUserComment = true,
                        stripAppleContentIdentifier = true
                    )
                    outputStream.write(headerBytes)
                }
                val remaining = probe.cleanLength - headerLimit.toLong()
                if (remaining > 0L) copyRange(source, headerLimit.toLong(), remaining, outputStream) else true
            }
            StillContainerType.HEIC -> {
                val exifItem = HeicMetadataRewriter.readPrimaryExifItem(source)
                if (exifItem != null) {
                    val patchedBlob = exifItem.rawBlob.copyOf()
                    val modified = JpegMetadataRewriter.sanitizeVendorExifFlagsInPlace(
                        buf = patchedBlob,
                        tiffStart = exifItem.tiffOffsetInBlob,
                        stripXiaomi0x8897 = true,
                        stripOplusUserComment = true,
                        stripAppleContentIdentifier = true
                    )
                    if (modified) {
                        if (exifItem.fileExtents.size == 1) {
                            val ext = exifItem.fileExtents[0]
                            if (ext.start >= 0L && ext.endExclusive <= probe.cleanLength) {
                                if (ext.start > 0L && !copyRange(source, 0L, ext.start, outputStream)) return false
                                outputStream.write(patchedBlob)
                                val tailLen = probe.cleanLength - ext.endExclusive
                                return if (tailLen > 0L) copyRange(source, ext.endExclusive, tailLen, outputStream) else true
                            }
                        }
                        val patchedTiff = patchedBlob.copyOfRange(exifItem.tiffOffsetInBlob, patchedBlob.size)
                        return HeicMetadataRewriter.rewrite(
                            source = source,
                            upsertExifTiff = patchedTiff,
                            output = outputStream
                        )
                    }
                }
                copyRange(source, 0L, probe.cleanLength, outputStream)
            }
        }
    }

    fun extractCleanVideo(
        source: ByteSource,
        probe: PairedVideoProbe,
        outputStream: OutputStream
    ): Boolean {
        if (probe.cleanLength <= 0L || probe.cleanLength > source.length) return false
        return copyRange(source, 0L, probe.cleanLength, outputStream)
    }

    private fun parseVivoFooter(source: ByteSource): Pair<String, Long>? {
        val total = source.length
        if (total < VIVO_TRAILER_MAGIC.size + 20L) return null

        val magicTail = source.readBytes(total - VIVO_TRAILER_MAGIC.size, VIVO_TRAILER_MAGIC.size)
        if (!magicTail.contentEquals(VIVO_TRAILER_MAGIC)) return null

        val windowLen = minOf(1024L, total).toInt()
        val windowStart = total - windowLen
        val window = source.readBytes(windowStart, windowLen)
        val prefixIdx = lastIndexOfBytes(window, VIVO_PREFIX)
        if (prefixIdx < 0) return null

        val jsonEnd = window.size - VIVO_TRAILER_MAGIC.size
        if (jsonEnd <= prefixIdx + VIVO_PREFIX.size) return null
        val jsonText = String(window, prefixIdx + 4, jsonEnd - (prefixIdx + 4), StandardCharsets.UTF_8)
        val id = VIVO_LIVE_ID_REGEX.find(jsonText)?.groupValues?.getOrNull(1)?.trim()
        if (id.isNullOrEmpty()) return null

        val footerStart = windowStart + prefixIdx
        if (footerStart <= 0L) return null
        return id to footerStart
    }

    private fun parseAppleStillContentIdentifier(
        source: ByteSource,
        container: StillContainerType
    ): Pair<String, Boolean>? {
        if (container == StillContainerType.HEIC) {
            // Authoritatively read the active `Exif` item via `iloc` (handles both meta-before-mdat
            // and mdat-before-meta HEICs, and avoids stale orphaned Exif bytes after rewrites).
            val exifItem = HeicMetadataRewriter.readPrimaryExifItem(source) ?: return null
            val exifMn = indexOfBytes(exifItem.rawBlob, APPLE_MAKERNOTE_HEADER, 0)
            if (exifMn < 0 || exifMn + 18 > exifItem.rawBlob.size) return null
            val uuid = readAppleMakerNoteTag17(exifItem.rawBlob, exifMn) ?: return null
            val boxes = IsoBmffScanner.listTopLevelBoxes(source)
            val metaBox = boxes.firstOrNull { it.type == "meta" }
            val metaAscii = metaBox?.let {
                String(source.readBytes(it.offset, minOf(it.size, 256L * 1024L).toInt()), StandardCharsets.ISO_8859_1)
            }.orEmpty()
            val hasGm = metaAscii.contains("tmap") ||
                metaAscii.contains("hdrgainmap", ignoreCase = true) ||
                metaAscii.contains("hdrgm:")
            return uuid to hasGm
        }

        // JPEG: check 64KB cached head window first to avoid extra syscalls on non-Apple photos
        val fastLen = minOf(64L * 1024L, source.length).toInt()
        val fastHead = source.readBytes(0L, fastLen)
        var head = fastHead
        var mnStart = indexOfBytes(head, APPLE_MAKERNOTE_HEADER, 0)
        if (mnStart < 0 && source.length > fastLen) {
            // Only read deeper (up to 256KB) if "Apple" appears in the first 64KB
            val appleWord = "Apple".toByteArray(StandardCharsets.US_ASCII)
            if (indexOfBytes(fastHead, appleWord, 0) >= 0) {
                val deepLen = minOf(256L * 1024L, source.length).toInt()
                head = source.readBytes(0L, deepLen)
                mnStart = indexOfBytes(head, APPLE_MAKERNOTE_HEADER, 0)
            }
        }
        if (mnStart < 0 || mnStart + 18 > head.size) return null

        val uuid = readAppleMakerNoteTag17(head, mnStart) ?: return null
        val headAscii = String(head, StandardCharsets.ISO_8859_1)
        val hasGainMap = headAscii.contains("HDRGainMap") || headAscii.contains("hdrgm:")
        return uuid to hasGainMap
    }

    private fun readAppleMakerNoteTag17(buf: ByteArray, mnStart: Int): String? {
        // Format: "Apple iOS\0" (10B) + version (2B) + "MM"/"II" (2B) + entryCount (2B) + entries (12B each)
        val endianPos = mnStart + 12
        if (endianPos + 4 > buf.size) return null
        val bigEndian = when {
            buf[endianPos] == 'M'.code.toByte() && buf[endianPos + 1] == 'M'.code.toByte() -> true
            buf[endianPos] == 'I'.code.toByte() && buf[endianPos + 1] == 'I'.code.toByte() -> false
            else -> return null
        }

        val countPos: Int
        val entriesPos: Int
        val maybeTiffMagic = readU16(buf, endianPos + 2, bigEndian)
        if (maybeTiffMagic == 42 && endianPos + 8 <= buf.size) {
            val ifdRel = readU32(buf, endianPos + 4, bigEndian).toInt()
            countPos = endianPos + ifdRel
            entriesPos = countPos + 2
        } else {
            countPos = endianPos + 2
            entriesPos = endianPos + 4
        }
        if (countPos < 0 || countPos + 2 > buf.size) return null

        val count = readU16(buf, countPos, bigEndian)
        if (count <= 0 || count > 200) return null

        for (i in 0 until count) {
            val eo = entriesPos + i * 12
            if (eo + 12 > buf.size) break
            val tag = readU16(buf, eo, bigEndian)
            if (tag != 17) continue
            val type = readU16(buf, eo + 2, bigEndian)
            val cnt = readU32(buf, eo + 4, bigEndian).toInt()
            if (type != 2 || cnt <= 1 || cnt > 256) continue

            val rawVal: ByteArray = if (cnt <= 4) {
                buf.copyOfRange(eo + 8, eo + 8 + cnt)
            } else {
                val relOff = readU32(buf, eo + 8, bigEndian).toInt()
                val absOff = mnStart + relOff
                if (absOff < 0 || absOff + cnt > buf.size) continue
                buf.copyOfRange(absOff, absOff + cnt)
            }
            val value = String(rawVal, StandardCharsets.US_ASCII).trim('\u0000', ' ')
            if (value.isNotEmpty()) return value
        }
        return null
    }

    private fun parseAppleMovContentIdentifier(source: ByteSource): String? {
        val topBoxes = IsoBmffScanner.listTopLevelBoxes(source)
        val moov = topBoxes.firstOrNull { it.type == "moov" } ?: return null
        if (moov.size <= 8L || moov.size > 4L * 1024L * 1024L) return null

        val moovBytes = source.readBytes(moov.offset, moov.size.toInt())
        if (moovBytes.size < 16) return null

        // Walk child boxes of moov looking for `meta` boxes containing `keys` + `ilst`
        return findContentIdInContainer(moovBytes, 8, moovBytes.size)
    }

    private fun findContentIdInContainer(buf: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (pos + 8 <= end) {
            val size = readU32(buf, pos, true).toInt()
            if (size < 8 || pos + size > end) break
            val type = String(buf, pos + 4, 4, StandardCharsets.US_ASCII)
            if (type == "meta") {
                // QuickTime `meta` may be a plain container (no version/flags) or ISO FullBox (+4B)
                parseMetaKeysAndIlst(buf, pos + 8, pos + size)?.let { return it }
                if (pos + 12 < pos + size) {
                    parseMetaKeysAndIlst(buf, pos + 12, pos + size)?.let { return it }
                }
            } else if (type == "udta" || type == "trak") {
                findContentIdInContainer(buf, pos + 8, pos + size)?.let { return it }
            }
            pos += size
        }
        return null
    }

    private fun parseMetaKeysAndIlst(buf: ByteArray, start: Int, end: Int): String? {
        var targetKeyIndex = -1
        var ilstStart = -1
        var ilstEnd = -1

        var pos = start
        while (pos + 8 <= end) {
            val size = readU32(buf, pos, true).toInt()
            if (size < 8 || pos + size > end) break
            val type = String(buf, pos + 4, 4, StandardCharsets.US_ASCII)
            if (type == "keys" && pos + 16 <= pos + size) {
                val entryCount = readU32(buf, pos + 12, true).toInt()
                var kp = pos + 16
                for (idx in 1..minOf(entryCount, 256)) {
                    if (kp + 8 > pos + size) break
                    val ksize = readU32(buf, kp, true).toInt()
                    if (ksize < 8 || kp + ksize > pos + size) break
                    val kname = String(buf, kp + 8, ksize - 8, StandardCharsets.UTF_8)
                    if (kname == APPLE_CONTENT_ID_KEY) {
                        targetKeyIndex = idx
                    }
                    kp += ksize
                }
            } else if (type == "ilst") {
                ilstStart = pos + 8
                ilstEnd = pos + size
            }
            pos += size
        }

        if (targetKeyIndex <= 0 || ilstStart < 0) return null

        var ip = ilstStart
        while (ip + 8 <= ilstEnd) {
            val itemSize = readU32(buf, ip, true).toInt()
            if (itemSize < 8 || ip + itemSize > ilstEnd) break
            val itemKeyIdx = readU32(buf, ip + 4, true).toInt()
            if (itemKeyIdx == targetKeyIndex) {
                // Inside ilst entry, locate `data` atom (8B header + 4B type + 4B locale + payload)
                var dp = ip + 8
                val itemEnd = ip + itemSize
                while (dp + 16 <= itemEnd) {
                    val dsize = readU32(buf, dp, true).toInt()
                    if (dsize < 16 || dp + dsize > itemEnd) break
                    val dtype = String(buf, dp + 4, 4, StandardCharsets.US_ASCII)
                    if (dtype == "data") {
                        val value = String(buf, dp + 16, dsize - 16, StandardCharsets.UTF_8).trim('\u0000', ' ')
                        if (value.isNotEmpty()) return value
                    }
                    dp += dsize
                }
            }
            ip += itemSize
        }
        return null
    }

    private fun copyRange(source: ByteSource, start: Long, length: Long, outputStream: OutputStream): Boolean {
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        var pos = start
        var remaining = length
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = source.readAt(pos, buf, 0, toRead)
            if (read <= 0) return false
            outputStream.write(buf, 0, read)
            pos += read.toLong()
            remaining -= read.toLong()
        }
        return true
    }

    private fun readU16(buf: ByteArray, offset: Int, bigEndian: Boolean): Int {
        return if (bigEndian) {
            ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
        } else {
            (buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)
        }
    }

    private fun readU32(buf: ByteArray, offset: Int, bigEndian: Boolean): Long {
        return if (bigEndian) {
            ((buf[offset].toLong() and 0xFF) shl 24) or
                ((buf[offset + 1].toLong() and 0xFF) shl 16) or
                ((buf[offset + 2].toLong() and 0xFF) shl 8) or
                (buf[offset + 3].toLong() and 0xFF)
        } else {
            (buf[offset].toLong() and 0xFF) or
                ((buf[offset + 1].toLong() and 0xFF) shl 8) or
                ((buf[offset + 2].toLong() and 0xFF) shl 16) or
                ((buf[offset + 3].toLong() and 0xFF) shl 24)
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, start: Int): Int {
        if (needle.isEmpty() || start < 0 || start + needle.size > haystack.size) return -1
        val limit = haystack.size - needle.size
        val first = needle[0]
        var i = start
        while (i <= limit) {
            if (haystack[i] == first) {
                var j = 1
                while (j < needle.size && haystack[i + j] == needle[j]) j++
                if (j == needle.size) return i
            }
            i++
        }
        return -1
    }

    private fun lastIndexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || needle.size > haystack.size) return -1
        var i = haystack.size - needle.size
        val first = needle[0]
        while (i >= 0) {
            if (haystack[i] == first) {
                var j = 1
                while (j < needle.size && haystack[i + j] == needle[j]) j++
                if (j == needle.size) return i
            }
            i--
        }
        return -1
    }
}
