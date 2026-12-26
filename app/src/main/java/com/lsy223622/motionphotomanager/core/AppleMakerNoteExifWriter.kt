package com.lsy223622.motionphotomanager.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

/**
 * Injects Apple Live Photo MakerNote Tag 17 (`0x0011` ContentIdentifier UUID) into JPEG or HEIC
 * EXIF while preserving all standard EXIF/GPS tags and Ultra HDR GainMaps.
 */
object AppleMakerNoteExifWriter {
    private const val TAG_EXIF_IFD = 0x8769
    private const val TAG_GPS_IFD = 0x8825
    private const val TAG_INTEROP_IFD = 0xA005
    private const val TAG_MAKER_NOTE = 0x927C
    private const val TAG_USER_COMMENT = 0x9286
    private const val TAG_XIAOMI_MOTION = 0x8897
    private const val STREAM_BUFFER_SIZE = 64 * 1024

    private data class TiffEntry(
        val tag: Int,
        val type: Int,
        val count: Int,
        val rawValueBytes: ByteArray
    )

    private val TYPE_SIZES = intArrayOf(0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8)

    /**
     * Builds a canonical Apple iOS MakerNote containing Tag 17 (`0x0011` ContentIdentifier)
     * stored out-of-line after the 1-entry IFD so Apple ImageIO never misreads inline values.
     */
    fun buildAppleMakerNote(contentIdentifier: String): ByteArray {
        val uuidBytes = (contentIdentifier + "\u0000").toByteArray(StandardCharsets.US_ASCII)
        val out = ByteArrayOutputStream(28 + uuidBytes.size)
        out.write("Apple iOS\u0000".toByteArray(StandardCharsets.US_ASCII)) // 0..9
        writeU16BE(out, 1)                                                 // 10..11 version
        out.write("MM".toByteArray(StandardCharsets.US_ASCII))             // 12..13 Big-Endian
        writeU16BE(out, 1)                                                 // 14..15 entry count = 1
        writeU16BE(out, 17)                                                // 16..17 Tag 17 (0x0011)
        writeU16BE(out, 2)                                                 // 18..19 ASCII
        writeU32BE(out, uuidBytes.size.toLong())                           // 20..23 count
        writeU32BE(out, 28L)                                               // 24..27 offset from "Apple iOS\0"
        out.write(uuidBytes)                                               // 28..
        return out.toByteArray()
    }

    /**
     * Rebuilds a TIFF EXIF block preserving all IFD0, ExifIFD, and GPSIFD entries (excluding
     * Xiaomi's private `0x8897` motion flag and replacing `MakerNote 0x927C` with Apple Tag 17).
     */
    fun injectMakerNoteIntoExifTiff(existingTiff: ByteArray?, contentIdentifier: String): ByteArray {
        val makerNote = buildAppleMakerNote(contentIdentifier)
        val ifd0 = mutableListOf<TiffEntry>()
        val exifIfd = mutableListOf<TiffEntry>()
        val gpsIfd = mutableListOf<TiffEntry>()

        if (existingTiff != null && existingTiff.size >= 8) {
            val be = when {
                existingTiff[0] == 'M'.code.toByte() && existingTiff[1] == 'M'.code.toByte() -> true
                existingTiff[0] == 'I'.code.toByte() && existingTiff[1] == 'I'.code.toByte() -> false
                else -> null
            }
            if (be != null && readU16(existingTiff, 2, be) == 42) {
                val ifd0Off = readU32(existingTiff, 4, be).toInt()
                val rawIfd0 = parseIfd(existingTiff, ifd0Off, be)
                var exifSubOff = -1
                var gpsSubOff = -1
                for (e in rawIfd0) {
                    when (e.tag) {
                        TAG_EXIF_IFD -> if (e.rawValueBytes.size >= 4) exifSubOff = readU32(e.rawValueBytes, 0, be).toInt()
                        TAG_GPS_IFD -> if (e.rawValueBytes.size >= 4) gpsSubOff = readU32(e.rawValueBytes, 0, be).toInt()
                        TAG_XIAOMI_MOTION -> Unit // strip Xiaomi motion flag
                        else -> ifd0.add(normalizeEntryToBigEndian(e, be))
                    }
                }
                if (exifSubOff > 0) {
                    for (e in parseIfd(existingTiff, exifSubOff, be)) {
                        if (e.tag == TAG_MAKER_NOTE || e.tag == TAG_XIAOMI_MOTION || e.tag == TAG_INTEROP_IFD) continue
                        if (e.tag == TAG_USER_COMMENT) {
                            val sanitized = JpegMetadataRewriter.sanitizeOplusUserCommentForRebuild(e.rawValueBytes)
                                ?: continue
                            exifIfd.add(
                                normalizeEntryToBigEndian(
                                    e.copy(count = sanitized.size, rawValueBytes = sanitized),
                                    be
                                )
                            )
                            continue
                        }
                        exifIfd.add(normalizeEntryToBigEndian(e, be))
                    }
                }
                if (gpsSubOff > 0) {
                    for (e in parseIfd(existingTiff, gpsSubOff, be)) {
                        gpsIfd.add(normalizeEntryToBigEndian(e, be))
                    }
                }
            }
        }

        // Insert Apple MakerNote into ExifIFD
        exifIfd.add(TiffEntry(TAG_MAKER_NOTE, 7, makerNote.size, makerNote))
        exifIfd.sortBy { it.tag }
        gpsIfd.sortBy { it.tag }

        return serializeTiffBigEndian(ifd0, exifIfd, gpsIfd)
    }

    /**
     * Writes an Apple-paired still JPEG with Apple MakerNote Tag 17 UUID injected into EXIF,
     * motion XMP stripped (preserving GainMap & `hdrgm`), and APP2 MPF offsets recomputed.
     */
    fun writePairedStillJpeg(
        source: ByteSource,
        primarySpan: ByteSpan,
        gainMapSpan: ByteSpan?,
        contentIdentifier: String,
        output: OutputStream
    ): Boolean {
        val existingExif = JpegMetadataRewriter.extractExifTiff(source, primarySpan.start)
        val updatedExif = injectMakerNoteIntoExifTiff(existingExif, contentIdentifier)

        // Clean existing XMP if present (removing MotionPhoto/MicroVideo while preserving hdrgm & GainMap)
        val header = JpegStructureScanner.scanHeaders(source, primarySpan.start) ?: return false
        val cleanedXmp = header.xmpBlocks.firstOrNull()?.let { rawXml ->
            val rawBytes = rawXml.toByteArray(StandardCharsets.ISO_8859_1)
            String(MotionPhotoProcessor.sanitizeXmpHeader(rawBytes), StandardCharsets.ISO_8859_1)
        }

        val writtenPrimary = JpegMetadataRewriter.rewritePrimaryJpeg(
            source = source,
            primarySpan = primarySpan,
            gainMapLength = gainMapSpan?.length,
            newXmpXml = cleanedXmp,
            newExifTiff = updatedExif,
            output = output
        )
        if (writtenPrimary <= 0L) return false

        if (gainMapSpan != null && gainMapSpan.length > 0L) {
            return copySpan(source, gainMapSpan, output)
        }
        return true
    }

    /**
     * Writes an Apple-paired still HEIC with `mpvd`/`sefd` removed, motion XMP sanitized,
     * Apple MakerNote Tag 17 UUID injected into the HEIC `Exif` item, and all GainMap/HEVC `iloc` offsets intact.
     */
    fun writePairedStillHeic(
        source: ByteSource,
        oldMotionXmpSpans: List<ByteSpan> = emptyList(),
        contentIdentifier: String,
        output: OutputStream
    ): Boolean {
        val existingItem = HeicMetadataRewriter.readPrimaryExifItem(source)
        val existingTiff = existingItem?.let {
            it.rawBlob.copyOfRange(it.tiffOffsetInBlob, it.rawBlob.size)
        }
        val updatedTiff = injectMakerNoteIntoExifTiff(existingTiff, contentIdentifier)

        return HeicMetadataRewriter.rewrite(
            source = source,
            removeTopLevelTypes = setOf("mpvd", "sefd"),
            upsertExifTiff = updatedTiff,
            sanitizeOldXmpSpans = oldMotionXmpSpans,
            output = output
        )
    }

    private fun parseIfd(tiff: ByteArray, offset: Int, be: Boolean): List<TiffEntry> {
        if (offset < 8 || offset + 2 > tiff.size) return emptyList()
        val count = readU16(tiff, offset, be)
        if (count <= 0 || count > 512) return emptyList()
        val entries = mutableListOf<TiffEntry>()
        for (i in 0 until count) {
            val eo = offset + 2 + i * 12
            if (eo + 12 > tiff.size) break
            val tag = readU16(tiff, eo, be)
            val type = readU16(tiff, eo + 2, be)
            val cnt = readU32(tiff, eo + 4, be).toInt()
            if (type <= 0 || type >= TYPE_SIZES.size || cnt < 0) continue
            val totalBytes = cnt.toLong() * TYPE_SIZES[type]
            if (totalBytes < 0L || totalBytes > 512L * 1024L) continue
            val raw: ByteArray = if (totalBytes <= 4L) {
                tiff.copyOfRange(eo + 8, eo + 8 + totalBytes.toInt())
            } else {
                val valOff = readU32(tiff, eo + 8, be).toInt()
                if (valOff < 0 || valOff + totalBytes.toInt() > tiff.size) continue
                tiff.copyOfRange(valOff, valOff + totalBytes.toInt())
            }
            entries.add(TiffEntry(tag, type, cnt, raw))
        }
        return entries
    }

    private fun normalizeEntryToBigEndian(entry: TiffEntry, srcBigEndian: Boolean): TiffEntry {
        if (srcBigEndian) return entry
        val raw = entry.rawValueBytes.copyOf()
        when (entry.type) {
            3, 8 -> { // SHORT / SSHORT (2 bytes each)
                var i = 0
                while (i + 1 < raw.size) {
                    val tmp = raw[i]; raw[i] = raw[i + 1]; raw[i + 1] = tmp
                    i += 2
                }
            }
            4, 9, 11 -> { // LONG / SLONG / FLOAT (4 bytes each)
                var i = 0
                while (i + 3 < raw.size) {
                    reverse4(raw, i)
                    i += 4
                }
            }
            5, 10 -> { // RATIONAL / SRATIONAL (2 x 4 bytes each)
                var i = 0
                while (i + 7 < raw.size) {
                    reverse4(raw, i)
                    reverse4(raw, i + 4)
                    i += 8
                }
            }
            12 -> { // DOUBLE (8 bytes each)
                var i = 0
                while (i + 7 < raw.size) {
                    for (k in 0 until 4) {
                        val tmp = raw[i + k]; raw[i + k] = raw[i + 7 - k]; raw[i + 7 - k] = tmp
                    }
                    i += 8
                }
            }
        }
        return entry.copy(rawValueBytes = raw)
    }

    private fun reverse4(a: ByteArray, i: Int) {
        val t0 = a[i]; a[i] = a[i + 3]; a[i + 3] = t0
        val t1 = a[i + 1]; a[i + 1] = a[i + 2]; a[i + 2] = t1
    }

    private fun serializeTiffBigEndian(
        baseIfd0: List<TiffEntry>,
        exifIfd: List<TiffEntry>,
        gpsIfd: List<TiffEntry>
    ): ByteArray {
        val ifd0 = baseIfd0.toMutableList()
        // Add placeholders for ExifIFD (and GPSIFD if non-empty)
        ifd0.add(TiffEntry(TAG_EXIF_IFD, 4, 1, ByteArray(4)))
        if (gpsIfd.isNotEmpty()) {
            ifd0.add(TiffEntry(TAG_GPS_IFD, 4, 1, ByteArray(4)))
        }
        ifd0.sortBy { it.tag }

        // Layout:
        // [0..8)                  TIFF header ("MM", 42, 8)
        // [8 .. ifd0End)          IFD0 table + IFD0 out-of-line data
        // [exifOff .. exifEnd)    ExifIFD table + ExifIFD out-of-line data
        // [gpsOff .. gpsEnd)      GPSIFD table + GPSIFD out-of-line data (if non-empty)
        val ifd0BlockSize = computeIfdBlockSize(ifd0)
        val exifOff = 8 + ifd0BlockSize
        val exifBlockSize = computeIfdBlockSize(exifIfd)
        val gpsOff = exifOff + exifBlockSize

        // Patch ExifIFD & GPSIFD pointer entries inside ifd0
        for (idx in ifd0.indices) {
            if (ifd0[idx].tag == TAG_EXIF_IFD) {
                ifd0[idx] = TiffEntry(TAG_EXIF_IFD, 4, 1, u32BytesBE(exifOff.toLong()))
            } else if (ifd0[idx].tag == TAG_GPS_IFD) {
                ifd0[idx] = TiffEntry(TAG_GPS_IFD, 4, 1, u32BytesBE(gpsOff.toLong()))
            }
        }

        val out = ByteArrayOutputStream(gpsOff + if (gpsIfd.isNotEmpty()) computeIfdBlockSize(gpsIfd) else 0)
        out.write("MM".toByteArray(StandardCharsets.US_ASCII))
        writeU16BE(out, 42)
        writeU32BE(out, 8L)

        writeIfdBlock(out, ifd0, blockStartOffset = 8)
        writeIfdBlock(out, exifIfd, blockStartOffset = exifOff)
        if (gpsIfd.isNotEmpty()) {
            writeIfdBlock(out, gpsIfd, blockStartOffset = gpsOff)
        }
        return out.toByteArray()
    }

    private fun computeIfdBlockSize(entries: List<TiffEntry>): Int {
        var size = 2 + entries.size * 12 + 4
        for (e in entries) {
            if (e.rawValueBytes.size > 4) {
                size += e.rawValueBytes.size + (e.rawValueBytes.size and 1) // word-aligned
            }
        }
        return size
    }

    private fun writeIfdBlock(out: OutputStream, entries: List<TiffEntry>, blockStartOffset: Int) {
        val dataAreaStart = blockStartOffset + 2 + entries.size * 12 + 4
        var nextDataOffset = dataAreaStart
        val dataBuf = ByteArrayOutputStream()

        writeU16BE(out, entries.size)
        for (e in entries) {
            writeU16BE(out, e.tag)
            writeU16BE(out, e.type)
            writeU32BE(out, e.count.toLong())
            if (e.rawValueBytes.size <= 4) {
                out.write(e.rawValueBytes)
                for (pad in e.rawValueBytes.size until 4) out.write(0)
            } else {
                writeU32BE(out, nextDataOffset.toLong())
                dataBuf.write(e.rawValueBytes)
                nextDataOffset += e.rawValueBytes.size
                if ((e.rawValueBytes.size and 1) != 0) {
                    dataBuf.write(0)
                    nextDataOffset++
                }
            }
        }
        writeU32BE(out, 0L) // next IFD offset = 0
        out.write(dataBuf.toByteArray())
    }

    private fun copySpan(source: ByteSource, span: ByteSpan, output: OutputStream): Boolean {
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        var pos = span.start
        var remaining = span.length
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = source.readAt(pos, buf, 0, toRead)
            if (read <= 0) return false
            output.write(buf, 0, read)
            pos += read.toLong()
            remaining -= read.toLong()
        }
        return true
    }

    private fun u32BytesBE(v: Long): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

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

    private fun writeU16BE(out: OutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeU32BE(out: OutputStream, value: Long) {
        out.write(((value ushr 24) and 0xFF).toInt())
        out.write(((value ushr 16) and 0xFF).toInt())
        out.write(((value ushr 8) and 0xFF).toInt())
        out.write((value and 0xFF).toInt())
    }
}
