package com.lsy223622.motionphotomanager.core

import java.io.OutputStream
import java.nio.charset.StandardCharsets

/**
 * Lossless JPEG header segment rewriter.
 * Replaces or inserts APP1 XMP / APP1 EXIF segments in a primary JPEG without re-encoding
 * pixel data, and automatically recomputes APP2 MPF (Multi-Picture Format) Entry 0 size &
 * Entry 1 relative offset so Ultra HDR GainMap JPEGs remain 100% byte-accurate.
 */
object JpegMetadataRewriter {
    private val XMP_PREFIX = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val EXIF_PREFIX = "Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val MPF_PREFIX = byteArrayOf('M'.code.toByte(), 'P'.code.toByte(), 'F'.code.toByte(), 0x00)
    private const val STREAM_BUFFER_SIZE = 64 * 1024

    private data class Segment(
        val marker: Int,
        var payload: ByteArray
    ) {
        val totalBytes: Int
            get() = 4 + payload.size
    }

    /**
     * Rewrites the primary JPEG `[primarySpan.start, primarySpan.endExclusive)` to [output],
     * replacing/inserting XMP and/or EXIF, optionally stripping vendor-private motion EXIF flags
     * (Xiaomi `0x8897`, OPPO `UserComment` `oplus_*`, Apple MakerNote Tag 17), and updating
     * APP2 MPF entries if [gainMapLength] is non-null.
     *
     * @return exact number of bytes written for the rewritten primary JPEG, or -1L on failure.
     */
    fun rewritePrimaryJpeg(
        source: ByteSource,
        primarySpan: ByteSpan,
        gainMapLength: Long? = null,
        newXmpXml: String? = null,
        newExifTiff: ByteArray? = null,
        stripVendorMotionExifFlags: Boolean = false,
        output: OutputStream
    ): Long {
        if (primarySpan.length < 4L || primarySpan.endExclusive > source.length) return -1L
        if (!JpegStructureScanner.isJpegAt(source, primarySpan.start)) return -1L

        val segments = mutableListOf<Segment>()
        var pos = primarySpan.start + 2L
        val limit = primarySpan.endExclusive
        var sosOffset = -1L

        while (pos + 2L <= limit) {
            val pair = source.readBytes(pos, 2)
            if (pair.size < 2 || pair[0] != 0xFF.toByte()) return -1L
            var marker = pair[1].toInt() and 0xFF
            val markerStart = pos
            pos += 2L
            while (marker == 0xFF && pos < limit) {
                val next = source.readBytes(pos, 1)
                if (next.isEmpty()) return -1L
                marker = next[0].toInt() and 0xFF
                pos++
            }
            if (marker == 0xDA || marker == 0xD9) {
                sosOffset = markerStart
                break
            }
            if (marker == 0x01 || marker in 0xD0..0xD7) continue
            if (pos + 2L > limit) return -1L
            val lenBytes = source.readBytes(pos, 2)
            if (lenBytes.size < 2) return -1L
            val segLen = ((lenBytes[0].toInt() and 0xFF) shl 8) or (lenBytes[1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > limit) return -1L
            val payload = source.readBytes(pos + 2L, segLen - 2)
            if (payload.size != segLen - 2) return -1L
            segments.add(Segment(marker, payload))
            pos += segLen.toLong()
        }

        if (sosOffset < 0L) return -1L

        // 1. Replace or insert APP1 EXIF
        if (newExifTiff != null) {
            val exifPayload = EXIF_PREFIX + newExifTiff
            if (exifPayload.size + 2 > 0xFFFF) return -1L
            val exifIdx = segments.indexOfFirst { it.marker == 0xE1 && startsWith(it.payload, EXIF_PREFIX) }
            if (exifIdx >= 0) {
                segments[exifIdx].payload = exifPayload
            } else {
                // Insert after APP0 JFIF if present, else at index 0
                val insertAt = if (segments.isNotEmpty() && segments[0].marker == 0xE0) 1 else 0
                segments.add(insertAt, Segment(0xE1, exifPayload))
            }
        } else if (stripVendorMotionExifFlags) {
            val exifSeg = segments.firstOrNull { it.marker == 0xE1 && startsWith(it.payload, EXIF_PREFIX) }
            if (exifSeg != null) {
                sanitizeVendorExifFlagsInPlace(
                    buf = exifSeg.payload,
                    tiffStart = EXIF_PREFIX.size,
                    stripXiaomi0x8897 = true,
                    stripOplusUserComment = true,
                    stripAppleContentIdentifier = true
                )
            }
        }

        // 2. Replace or insert APP1 XMP
        if (newXmpXml != null) {
            val xmpPayload = XMP_PREFIX + newXmpXml.toByteArray(StandardCharsets.UTF_8)
            if (xmpPayload.size + 2 > 0xFFFF) return -1L
            val xmpIdx = segments.indexOfFirst { it.marker == 0xE1 && startsWith(it.payload, XMP_PREFIX) }
            if (xmpIdx >= 0) {
                segments[xmpIdx].payload = xmpPayload
            } else {
                val exifIdx = segments.indexOfFirst { it.marker == 0xE1 && startsWith(it.payload, EXIF_PREFIX) }
                val insertAt = when {
                    exifIdx >= 0 -> exifIdx + 1
                    segments.isNotEmpty() && segments[0].marker == 0xE0 -> 1
                    else -> 0
                }
                segments.add(insertAt, Segment(0xE1, xmpPayload))
            }
        }

        // 3. Calculate exact final primary JPEG size and recompute APP2 MPF entries if GainMap is present
        val headerTotalBytes = 2L + segments.sumOf { it.totalBytes.toLong() }
        val sosToEoiLength = primarySpan.endExclusive - sosOffset
        val newPrimaryLength = headerTotalBytes + sosToEoiLength

        if (gainMapLength != null && gainMapLength > 0L) {
            var segOffset = 2L
            for (seg in segments) {
                if (seg.marker == 0xE2 && startsWith(seg.payload, MPF_PREFIX)) {
                    val mpfTiffBaseAbs = segOffset + 4L + MPF_PREFIX.size
                    patchMpfSegment(
                        mpfPayload = seg.payload,
                        newPrimarySize = newPrimaryLength,
                        newGainMapSize = gainMapLength,
                        newGainMapRelOffset = newPrimaryLength - mpfTiffBaseAbs
                    )
                    break
                }
                segOffset += seg.totalBytes.toLong()
            }
        }

        // 4. Write SOI + rewritten header segments + original SOS..EOI
        output.write(0xFF)
        output.write(0xD8)
        for (seg in segments) {
            val segLen = seg.payload.size + 2
            output.write(0xFF)
            output.write(seg.marker)
            output.write((segLen ushr 8) and 0xFF)
            output.write(segLen and 0xFF)
            output.write(seg.payload)
        }
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        var readPos = sosOffset
        var remaining = sosToEoiLength
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = source.readAt(readPos, buf, 0, toRead)
            if (read <= 0) return -1L
            output.write(buf, 0, read)
            readPos += read.toLong()
            remaining -= read.toLong()
        }
        return newPrimaryLength
    }

    /**
     * Extracts raw TIFF bytes (after `"Exif\0\0"`) from the primary JPEG's APP1 EXIF segment, if present.
     */
    fun extractExifTiff(source: ByteSource, startOffset: Long = 0L): ByteArray? {
        if (!JpegStructureScanner.isJpegAt(source, startOffset)) return null
        var pos = startOffset + 2L
        val limit = source.length
        var count = 0
        while (pos + 2L <= limit && count < 256) {
            val pair = source.readBytes(pos, 2)
            if (pair.size < 2 || pair[0] != 0xFF.toByte()) break
            var marker = pair[1].toInt() and 0xFF
            pos += 2L
            while (marker == 0xFF && pos < limit) {
                val n = source.readBytes(pos, 1)
                if (n.isEmpty()) break
                marker = n[0].toInt() and 0xFF
                pos++
            }
            if (marker == 0xDA || marker == 0xD9) break
            if (marker == 0x01 || marker in 0xD0..0xD7) continue
            val lenBytes = source.readBytes(pos, 2)
            if (lenBytes.size < 2) break
            val segLen = ((lenBytes[0].toInt() and 0xFF) shl 8) or (lenBytes[1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > limit) break
            if (marker == 0xE1 && segLen - 2 > EXIF_PREFIX.size) {
                val prefix = source.readBytes(pos + 2L, EXIF_PREFIX.size)
                if (prefix.contentEquals(EXIF_PREFIX)) {
                    return source.readBytes(pos + 2L + EXIF_PREFIX.size, segLen - 2 - EXIF_PREFIX.size)
                }
            }
            pos += segLen.toLong()
            count++
        }
        return null
    }

    /**
     * Reads APP2 MPF entries from a JPEG byte array, returning `(absoluteOffset, imageSize)` pairs.
     */
    fun readMpfEntries(jpegBytes: ByteArray): List<Pair<Long, Long>> {
        if (jpegBytes.size < 16 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) {
            return emptyList()
        }
        var pos = 2
        while (pos + 4 <= jpegBytes.size) {
            if (jpegBytes[pos] != 0xFF.toByte()) break
            val marker = jpegBytes[pos + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) break
            val segLen = ((jpegBytes[pos + 2].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 3].toInt() and 0xFF)
            if (segLen < 2 || pos + 2 + segLen > jpegBytes.size) break
            val payloadStart = pos + 4
            val payloadLen = segLen - 2
            if (marker == 0xE2 && payloadLen > 12 && startsWithAt(jpegBytes, payloadStart, MPF_PREFIX)) {
                val tiffBase = payloadStart + MPF_PREFIX.size
                return parseMpfEntries(jpegBytes, tiffBase, payloadStart + payloadLen)
            }
            pos += 2 + segLen
        }
        return emptyList()
    }

    private fun parseMpfEntries(buf: ByteArray, tiffBase: Int, end: Int): List<Pair<Long, Long>> {
        if (tiffBase + 8 > end) return emptyList()
        val bigEndian = when {
            buf[tiffBase] == 'M'.code.toByte() && buf[tiffBase + 1] == 'M'.code.toByte() -> true
            buf[tiffBase] == 'I'.code.toByte() && buf[tiffBase + 1] == 'I'.code.toByte() -> false
            else -> return emptyList()
        }
        val ifdRel = readU32(buf, tiffBase + 4, bigEndian).toInt()
        val ifdPos = tiffBase + ifdRel
        if (ifdPos < tiffBase || ifdPos + 2 > end) return emptyList()
        val count = readU16(buf, ifdPos, bigEndian)
        for (i in 0 until count) {
            val eo = ifdPos + 2 + i * 12
            if (eo + 12 > end) break
            val tag = readU16(buf, eo, bigEndian)
            if (tag == 0xB002) {
                val byteCount = readU32(buf, eo + 4, bigEndian).toInt()
                val relOff = readU32(buf, eo + 8, bigEndian).toInt()
                val entryStart = tiffBase + relOff
                val numImages = byteCount / 16
                val out = mutableListOf<Pair<Long, Long>>()
                for (imgIdx in 0 until numImages) {
                    val mpPos = entryStart + imgIdx * 16
                    if (mpPos + 16 > end) break
                    val imgSize = readU32(buf, mpPos + 4, bigEndian)
                    val dataOff = readU32(buf, mpPos + 8, bigEndian)
                    val absOff = if (imgIdx == 0) 0L else tiffBase.toLong() + dataOff
                    out.add(absOff to imgSize)
                }
                return out
            }
        }
        return emptyList()
    }

    private fun patchMpfSegment(
        mpfPayload: ByteArray,
        newPrimarySize: Long,
        newGainMapSize: Long,
        newGainMapRelOffset: Long
    ) {
        val tiffBase = MPF_PREFIX.size
        if (tiffBase + 8 > mpfPayload.size) return
        val bigEndian = when {
            mpfPayload[tiffBase] == 'M'.code.toByte() && mpfPayload[tiffBase + 1] == 'M'.code.toByte() -> true
            mpfPayload[tiffBase] == 'I'.code.toByte() && mpfPayload[tiffBase + 1] == 'I'.code.toByte() -> false
            else -> return
        }
        val ifdRel = readU32(mpfPayload, tiffBase + 4, bigEndian).toInt()
        val ifdPos = tiffBase + ifdRel
        if (ifdPos < tiffBase || ifdPos + 2 > mpfPayload.size) return
        val count = readU16(mpfPayload, ifdPos, bigEndian)
        for (i in 0 until count) {
            val eo = ifdPos + 2 + i * 12
            if (eo + 12 > mpfPayload.size) break
            val tag = readU16(mpfPayload, eo, bigEndian)
            if (tag == 0xB002) {
                val byteCount = readU32(mpfPayload, eo + 4, bigEndian).toInt()
                val relOff = readU32(mpfPayload, eo + 8, bigEndian).toInt()
                val entryStart = tiffBase + relOff
                if (byteCount >= 32 && entryStart >= tiffBase && entryStart + 32 <= mpfPayload.size) {
                    // Entry 0: Primary image size & offset 0
                    writeU32(mpfPayload, entryStart + 4, newPrimarySize, bigEndian)
                    writeU32(mpfPayload, entryStart + 8, 0L, bigEndian)
                    // Entry 1: GainMap image size & relative offset from MPF TIFF base
                    writeU32(mpfPayload, entryStart + 16 + 4, newGainMapSize, bigEndian)
                    writeU32(mpfPayload, entryStart + 16 + 8, newGainMapRelOffset.coerceAtLeast(0L), bigEndian)
                }
                return
            }
        }
    }

    private val APPLE_MAKERNOTE_PREFIX = "Apple iOS\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val OPLUS_USER_COMMENT_REGEX = Regex("""(?i)\boplus_\d+\b""")

    /**
     * Walks JPEG header segments in [headerBytes] up to SOS/EOI and applies strictly
     * length-preserving in-place sanitization to any APP1 EXIF (`Exif\0\0`) segment.
     */
    internal fun sanitizeExifInJpegHeaderBytes(
        headerBytes: ByteArray,
        stripXiaomi0x8897: Boolean = true,
        stripOplusUserComment: Boolean = true,
        stripAppleContentIdentifier: Boolean = false
    ): Boolean {
        if (headerBytes.size < 16 || headerBytes[0] != 0xFF.toByte() || headerBytes[1] != 0xD8.toByte()) {
            return false
        }
        var modified = false
        var pos = 2
        while (pos + 2 <= headerBytes.size) {
            if (headerBytes[pos] != 0xFF.toByte()) break
            var marker = headerBytes[pos + 1].toInt() and 0xFF
            pos += 2
            while (marker == 0xFF && pos < headerBytes.size) {
                marker = headerBytes[pos].toInt() and 0xFF
                pos++
            }
            if (marker == 0xDA || marker == 0xD9) break
            if (marker == 0x01 || marker in 0xD0..0xD7) continue
            if (pos + 2 > headerBytes.size) break
            val segLen = ((headerBytes[pos].toInt() and 0xFF) shl 8) or (headerBytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > headerBytes.size) break
            val payloadStart = pos + 2
            val payloadEnd = pos + segLen
            if (marker == 0xE1 && payloadEnd - payloadStart > EXIF_PREFIX.size &&
                startsWithAt(headerBytes, payloadStart, EXIF_PREFIX)
            ) {
                if (sanitizeVendorExifFlagsInPlace(
                        buf = headerBytes,
                        tiffStart = payloadStart + EXIF_PREFIX.size,
                        tiffLimit = payloadEnd,
                        stripXiaomi0x8897 = stripXiaomi0x8897,
                        stripOplusUserComment = stripOplusUserComment,
                        stripAppleContentIdentifier = stripAppleContentIdentifier
                    )
                ) {
                    modified = true
                }
            }
            pos += segLen
        }
        return modified
    }

    /**
     * Strictly length-preserving, structurally valid in-place sanitization of vendor-private
     * Motion Photo / Live Photo EXIF flags inside a TIFF block `[tiffStart, tiffLimit)`:
     * - Xiaomi private tag `0x8897` (IFD0 & ExifIFD): zeroes the 4-byte value field for ANY
     *   TIFF type (`BYTE`/`SHORT`/`LONG`/`SLONG`), ANY non-zero value, and BOTH endiannesses.
     * - OPPO / OnePlus / Realme ColorOS `UserComment` (`0x9286`): blanks `oplus_<digits>`
     *   in-place (NULs when sole content after the 8-byte EXIF charset prefix, spaces otherwise).
     * - Optional Apple iOS MakerNote (`0x927C`) Tag 17 (`0x0011` ContentIdentifier UUID):
     *   zeroes the UUID value bytes in-place so extracted stills or Android-converted photos
     *   cannot re-pair with an accompanying `.mov` file.
     */
    internal fun sanitizeVendorExifFlagsInPlace(
        buf: ByteArray,
        tiffStart: Int = 0,
        tiffLimit: Int = buf.size,
        stripXiaomi0x8897: Boolean = true,
        stripOplusUserComment: Boolean = true,
        stripAppleContentIdentifier: Boolean = false
    ): Boolean {
        val end = minOf(tiffLimit, buf.size)
        if (tiffStart < 0 || tiffStart + 8 > end) return false
        val bigEndian = when {
            buf[tiffStart] == 'M'.code.toByte() && buf[tiffStart + 1] == 'M'.code.toByte() -> true
            buf[tiffStart] == 'I'.code.toByte() && buf[tiffStart + 1] == 'I'.code.toByte() -> false
            else -> return false
        }
        if (readU16(buf, tiffStart + 2, bigEndian) != 42) return false

        var modified = false

        fun sanitizeIfd(ifdRelOffset: Int): Int {
            if (ifdRelOffset < 8) return -1
            val ifdPos = tiffStart + ifdRelOffset
            if (ifdPos < tiffStart || ifdPos + 2 > end) return -1
            val count = readU16(buf, ifdPos, bigEndian)
            if (count <= 0 || count > 512) return -1
            var exifSubRel = -1
            for (i in 0 until count) {
                val eo = ifdPos + 2 + i * 12
                if (eo + 12 > end) break
                val tag = readU16(buf, eo, bigEndian)
                if (tag == 0x8769) {
                    exifSubRel = readU32(buf, eo + 8, bigEndian).toInt()
                    continue
                }
                if (stripXiaomi0x8897 && tag == 0x8897) {
                    if (readU32(buf, eo + 8, bigEndian) != 0L) {
                        buf[eo + 8] = 0
                        buf[eo + 9] = 0
                        buf[eo + 10] = 0
                        buf[eo + 11] = 0
                        modified = true
                    }
                    continue
                }
                if (stripOplusUserComment && tag == 0x9286) {
                    val cnt = readU32(buf, eo + 4, bigEndian)
                    if (cnt in 6L..65536L) {
                        val valStart = if (cnt <= 4L) eo + 8 else tiffStart + readU32(buf, eo + 8, bigEndian).toInt()
                        val valEnd = valStart + cnt.toInt()
                        if (valStart >= tiffStart && valEnd <= end) {
                            if (blankOplusFlagInUserCommentRange(buf, valStart, valEnd)) {
                                modified = true
                            }
                        }
                    }
                    continue
                }
                if (stripAppleContentIdentifier && tag == 0x927C) {
                    val cnt = readU32(buf, eo + 4, bigEndian)
                    if (cnt in 20L..512L * 1024L) {
                        val mnBufStart = tiffStart + readU32(buf, eo + 8, bigEndian).toInt()
                        val mnBufEnd = mnBufStart + cnt.toInt()
                        if (mnBufStart >= tiffStart && mnBufEnd <= end) {
                            if (clearAppleMakerNoteTag17InRange(buf, mnBufStart, mnBufEnd)) {
                                modified = true
                            }
                        }
                    }
                }
            }
            return exifSubRel
        }

        val ifd0Rel = readU32(buf, tiffStart + 4, bigEndian).toInt()
        val exifSubRel = sanitizeIfd(ifd0Rel)
        if (exifSubRel > 0) {
            sanitizeIfd(exifSubRel)
        }
        return modified
    }

    /**
     * Checks an EXIF `UserComment` (`0x9286`) raw value array for OPPO/ColorOS `oplus_<digits>`
     * flags. Returns `null` if the entire comment was solely an `oplus_<digits>` flag (so the
     * tag can be dropped during EXIF rebuild), or a sanitized byte array otherwise.
     */
    internal fun sanitizeOplusUserCommentForRebuild(rawValue: ByteArray): ByteArray? {
        if (rawValue.size < 6) return rawValue
        val textStart = userCommentTextOffset(rawValue, 0, rawValue.size)
        val text = String(rawValue, textStart, rawValue.size - textStart, StandardCharsets.ISO_8859_1)
        val matches = OPLUS_USER_COMMENT_REGEX.findAll(text).toList()
        if (matches.isEmpty()) return rawValue
        val remaining = OPLUS_USER_COMMENT_REGEX.replace(text, "").trim('\u0000', ' ', '\t', '\r', '\n')
        if (remaining.isEmpty()) return null
        val copy = rawValue.copyOf()
        for (m in matches) {
            for (k in m.range) {
                copy[textStart + k] = ' '.code.toByte()
            }
        }
        return copy
    }

    private fun blankOplusFlagInUserCommentRange(buf: ByteArray, start: Int, end: Int): Boolean {
        val textStart = userCommentTextOffset(buf, start, end)
        if (textStart >= end) return false
        val text = String(buf, textStart, end - textStart, StandardCharsets.ISO_8859_1)
        val matches = OPLUS_USER_COMMENT_REGEX.findAll(text).toList()
        if (matches.isEmpty()) return false
        val remaining = OPLUS_USER_COMMENT_REGEX.replace(text, "").trim('\u0000', ' ', '\t', '\r', '\n')
        val fillByte: Byte = if (remaining.isEmpty()) 0x00 else ' '.code.toByte()
        var changed = false
        for (m in matches) {
            for (k in m.range) {
                val idx = textStart + k
                if (buf[idx] != fillByte) {
                    buf[idx] = fillByte
                    changed = true
                }
            }
        }
        return changed
    }

    private fun userCommentTextOffset(buf: ByteArray, start: Int, end: Int): Int {
        if (end - start < 8) return start
        val p0 = buf[start]
        val p1 = buf[start + 1]
        val p2 = buf[start + 2]
        val isAsciiPrefix = p0 == 'A'.code.toByte() && p1 == 'S'.code.toByte() && p2 == 'C'.code.toByte()
        val isUnicodePrefix = p0 == 'U'.code.toByte() && p1 == 'N'.code.toByte() && p2 == 'I'.code.toByte()
        val isJisPrefix = p0 == 'J'.code.toByte() && p1 == 'I'.code.toByte() && p2 == 'S'.code.toByte()
        val isUndefinedPrefix = (0 until 8).all { buf[start + it] == 0.toByte() }
        return if (isAsciiPrefix || isUnicodePrefix || isJisPrefix || isUndefinedPrefix) start + 8 else start
    }

    private fun clearAppleMakerNoteTag17InRange(buf: ByteArray, start: Int, end: Int): Boolean {
        val mnStart = indexOfBytesInRange(buf, APPLE_MAKERNOTE_PREFIX, start, end)
        if (mnStart < 0 || mnStart + 18 > end) return false
        val endianPos = mnStart + 12
        val bigEndian = when {
            buf[endianPos] == 'M'.code.toByte() && buf[endianPos + 1] == 'M'.code.toByte() -> true
            buf[endianPos] == 'I'.code.toByte() && buf[endianPos + 1] == 'I'.code.toByte() -> false
            else -> return false
        }

        val countPos: Int
        val entriesPos: Int
        val maybeTiffMagic = readU16(buf, endianPos + 2, bigEndian)
        if (maybeTiffMagic == 42 && endianPos + 8 <= end) {
            val ifdRel = readU32(buf, endianPos + 4, bigEndian).toInt()
            countPos = endianPos + ifdRel
            entriesPos = countPos + 2
        } else {
            countPos = endianPos + 2
            entriesPos = endianPos + 4
        }
        if (countPos < mnStart || countPos + 2 > end) return false

        val count = readU16(buf, countPos, bigEndian)
        if (count <= 0 || count > 200) return false

        var modified = false
        for (i in 0 until count) {
            val eo = entriesPos + i * 12
            if (eo + 12 > end) break
            val tag = readU16(buf, eo, bigEndian)
            if (tag != 17) continue
            val type = readU16(buf, eo + 2, bigEndian)
            val cnt = readU32(buf, eo + 4, bigEndian).toInt()
            if (type != 2 || cnt <= 1 || cnt > 256) continue

            val valStart = if (cnt <= 4) {
                eo + 8
            } else {
                mnStart + readU32(buf, eo + 8, bigEndian).toInt()
            }
            val valEnd = valStart + cnt
            if (valStart >= mnStart && valEnd <= end) {
                for (k in valStart until valEnd) {
                    if (buf[k] != 0.toByte()) {
                        buf[k] = 0
                        modified = true
                    }
                }
            }
        }
        return modified
    }

    private fun indexOfBytesInRange(haystack: ByteArray, needle: ByteArray, start: Int, end: Int): Int {
        if (needle.isEmpty() || start < 0 || start + needle.size > end || end > haystack.size) return -1
        val limit = end - needle.size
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

    private fun startsWith(buf: ByteArray, prefix: ByteArray): Boolean = startsWithAt(buf, 0, prefix)

    private fun startsWithAt(buf: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset < 0 || offset + prefix.size > buf.size) return false
        for (i in prefix.indices) {
            if (buf[offset + i] != prefix[i]) return false
        }
        return true
    }

    private fun readU16(buf: ByteArray, off: Int, be: Boolean): Int =
        if (be) ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)
        else (buf[off].toInt() and 0xFF) or ((buf[off + 1].toInt() and 0xFF) shl 8)

    private fun readU32(buf: ByteArray, off: Int, be: Boolean): Long =
        if (be) {
            ((buf[off].toLong() and 0xFF) shl 24) or
                ((buf[off + 1].toLong() and 0xFF) shl 16) or
                ((buf[off + 2].toLong() and 0xFF) shl 8) or
                (buf[off + 3].toLong() and 0xFF)
        } else {
            (buf[off].toLong() and 0xFF) or
                ((buf[off + 1].toLong() and 0xFF) shl 8) or
                ((buf[off + 2].toLong() and 0xFF) shl 16) or
                ((buf[off + 3].toLong() and 0xFF) shl 24)
        }

    private fun writeU32(buf: ByteArray, off: Int, value: Long, be: Boolean) {
        if (be) {
            buf[off] = ((value ushr 24) and 0xFF).toByte()
            buf[off + 1] = ((value ushr 16) and 0xFF).toByte()
            buf[off + 2] = ((value ushr 8) and 0xFF).toByte()
            buf[off + 3] = (value and 0xFF).toByte()
        } else {
            buf[off] = (value and 0xFF).toByte()
            buf[off + 1] = ((value ushr 8) and 0xFF).toByte()
            buf[off + 2] = ((value ushr 16) and 0xFF).toByte()
            buf[off + 3] = ((value ushr 24) and 0xFF).toByte()
        }
    }
}
