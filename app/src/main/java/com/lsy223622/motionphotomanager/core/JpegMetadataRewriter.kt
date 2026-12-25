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
     * replacing/inserting XMP and/or EXIF, optionally stripping Xiaomi 0x8897, and updating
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
        stripXiaomi0x8897: Boolean = false,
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
        } else if (stripXiaomi0x8897) {
            val exifSeg = segments.firstOrNull { it.marker == 0xE1 && startsWith(it.payload, EXIF_PREFIX) }
            if (exifSeg != null) {
                zeroXiaomi0x8897InPlace(exifSeg.payload)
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

    private fun zeroXiaomi0x8897InPlace(buf: ByteArray) {
        val seqs = listOf(
            byteArrayOf(0x88.toByte(), 0x97.toByte(), 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00),
            byteArrayOf(0x88.toByte(), 0x97.toByte(), 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x01, 0x00, 0x00, 0x00),
            byteArrayOf(0x97.toByte(), 0x88.toByte(), 0x03, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00),
            byteArrayOf(0x97.toByte(), 0x88.toByte(), 0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00)
        )
        for (seq in seqs) {
            var i = 0
            while (i <= buf.size - seq.size) {
                var ok = true
                for (j in seq.indices) {
                    if (buf[i + j] != seq[j]) {
                        ok = false
                        break
                    }
                }
                if (ok) {
                    for (k in 0..11) buf[i + k] = 0
                }
                i++
            }
        }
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
