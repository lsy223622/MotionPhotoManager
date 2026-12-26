package com.lsy223622.motionphotomanager.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

/**
 * Pure-JVM HEIC/HEIF `meta` box (`pitm`, `iinf`, `iref`, `iloc`) parser & lossless rewriter.
 * Supports both `meta`-before-`mdat` (Apple iPhone HEIC) and `mdat`-before-`meta` (Samsung HEIC)
 * layouts, automatically shifting `construction_method == 0` `iloc` offsets whenever `meta` grows
 * or shrinks, while preserving all HEVC image tiles and Ultra HDR GainMap (`tmap`/`hdrgm`/`HDRGainMap`) items.
 */
object HeicMetadataRewriter {
    private const val STREAM_BUFFER_SIZE = 64 * 1024

    data class ExifItemReadResult(
        val itemId: Int,
        val rawBlob: ByteArray,
        val tiffOffsetInBlob: Int,
        val fileExtents: List<ByteSpan> = emptyList()
    )

    private data class InfeEntry(
        val itemId: Int,
        val itemType: String,
        val contentType: String?,
        val rawBox: ByteArray
    )

    private data class IlocExtent(
        val extentIndex: Long,
        var extentOffset: Long,
        var extentLength: Long
    )

    private data class IlocItem(
        val itemId: Int,
        val constructionMethod: Int,
        val dataRefIndex: Int,
        var baseOffset: Long,
        val extents: MutableList<IlocExtent>
    )

    private data class IlocBoxData(
        val version: Int,
        val flags: Int,
        val offsetSize: Int,
        val lengthSize: Int,
        val baseOffsetSize: Int,
        val indexSize: Int,
        val items: MutableList<IlocItem>
    )

    /**
     * Reads the primary `Exif` item payload from a HEIC file (if present).
     * HEIC `Exif` items begin with a 4-byte big-endian unsigned offset to `"MM"`/`"II"` TIFF header
     * (usually 6 bytes skipping `"Exif\0\0"`).
     */
    fun readPrimaryExifItem(source: ByteSource): ExifItemReadResult? {
        val topBoxes = IsoBmffScanner.listTopLevelBoxes(source)
        val metaBox = topBoxes.firstOrNull { it.type == "meta" } ?: return null
        if (metaBox.size > 4L * 1024L * 1024L) return null
        val metaBytes = source.readBytes(metaBox.offset, metaBox.size.toInt())
        val children = parseMetaChildren(metaBytes)

        val iinfChild = children.firstOrNull { it.type == "iinf" } ?: return null
        val ilocChild = children.firstOrNull { it.type == "iloc" } ?: return null
        val infeList = parseIinf(iinfChild.bytes)
        val iloc = parseIloc(ilocChild.bytes) ?: return null

        val exifInfe = infeList.firstOrNull { it.itemType == "Exif" } ?: return null
        val ilocItem = iloc.items.firstOrNull { it.itemId == exifInfe.itemId } ?: return null
        if (ilocItem.constructionMethod != 0 || ilocItem.extents.isEmpty()) return null

        val out = ByteArrayOutputStream()
        val fileExtents = mutableListOf<ByteSpan>()
        for (ext in ilocItem.extents) {
            val absOff = ilocItem.baseOffset + ext.extentOffset
            if (absOff < 0L || ext.extentLength <= 0L || absOff + ext.extentLength > source.length) return null
            fileExtents.add(ByteSpan(absOff, ext.extentLength))
            out.write(source.readBytes(absOff, ext.extentLength.toInt()))
        }
        val blob = out.toByteArray()
        if (blob.size < 12) return null
        val headerPrefixOff = readU32BE(blob, 0).toInt()
        val tiffStart = 4 + headerPrefixOff
        if (tiffStart < 4 || tiffStart + 8 > blob.size) return null
        return ExifItemReadResult(exifInfe.itemId, blob, tiffStart, fileExtents)
    }

    /**
     * Rewrites a HEIC file to [output], removing top-level boxes in [removeTopLevelTypes]
     * (e.g. `mpvd`, `sefd`), optionally upserting primary XMP (`application/rdf+xml`, placed first in `iinf`)
     * and/or primary `Exif` item (raw TIFF bytes — wrapped with HEIC's 4-byte offset + `"Exif\0\0"` prefix),
     * optionally sanitizing old MotionPhoto XMP spans in-place inside kept boxes, and optionally appending
     * a trailing box (such as `mpvd`).
     */
    fun rewrite(
        source: ByteSource,
        removeTopLevelTypes: Set<String> = emptySet(),
        upsertXmpXml: String? = null,
        upsertExifTiff: ByteArray? = null,
        sanitizeExifFlagsInPlace: Boolean = false,
        sanitizeOldXmpSpans: List<ByteSpan> = emptyList(),
        trailingBoxType: String? = null,
        trailingBoxSource: ByteSource? = null,
        trailingBoxSpan: ByteSpan? = null,
        output: OutputStream
    ): Boolean {
        val topBoxes = IsoBmffScanner.listTopLevelBoxes(source)
        val keptBoxes = topBoxes.filterNot { it.type in removeTopLevelTypes }
        val metaIndex = keptBoxes.indexOfFirst { it.type == "meta" }
        if (metaIndex < 0) return false
        val metaBox = keptBoxes[metaIndex]
        if (metaBox.size > 4L * 1024L * 1024L) return false

        val metaBytes = source.readBytes(metaBox.offset, metaBox.size.toInt())
        val metaChildren = parseMetaChildren(metaBytes).toMutableList()

        val pitmChild = metaChildren.firstOrNull { it.type == "pitm" }
        val primaryItemId = pitmChild?.let { parsePitm(it.bytes) } ?: 1

        val iinfIdx = metaChildren.indexOfFirst { it.type == "iinf" }
        val ilocIdx = metaChildren.indexOfFirst { it.type == "iloc" }
        if (iinfIdx < 0 || ilocIdx < 0) return false

        val iinfOrig = metaChildren[iinfIdx].bytes
        val iinfVersion = iinfOrig[8].toInt() and 0xFF
        val infeList = parseIinf(iinfOrig).toMutableList()
        val iloc = parseIloc(metaChildren[ilocIdx].bytes) ?: return false

        val irefIdx = metaChildren.indexOfFirst { it.type == "iref" }
        val irefOrig = if (irefIdx >= 0) metaChildren[irefIdx].bytes else null
        val irefVersion = irefOrig?.get(8)?.toInt()?.and(0xFF) ?: 0
        val cdscTargets = if (irefOrig != null) parseIrefCdsc(irefOrig) else emptyMap()
        val newCdscPairs = mutableListOf<Pair<Int, Int>>()

        // Prepare payload bytes to append inside a fresh trailing `mdat` box (right before trailingBox)
        val newMdatPayload = ByteArrayOutputStream()
        var xmpItemId: Int? = null
        var xmpLocalOff = 0L
        var xmpLen = 0L
        var exifItemId: Int? = null
        var exifLocalOff = 0L
        var exifLen = 0L

        var maxItemId = maxOf(
            primaryItemId,
            infeList.maxOfOrNull { it.itemId } ?: 0,
            iloc.items.maxOfOrNull { it.itemId } ?: 0
        )

        if (upsertXmpXml != null) {
            val xmpBytes = upsertXmpXml.toByteArray(StandardCharsets.UTF_8)
            xmpLocalOff = newMdatPayload.size().toLong()
            xmpLen = xmpBytes.size.toLong()
            newMdatPayload.write(xmpBytes)

            // Prefer existing XMP item linked via cdsc to primaryItemId, else first mime rdf+xml item
            val existingXmpIdx = infeList.indexOfFirst {
                it.itemType == "mime" && it.contentType == "application/rdf+xml" &&
                    cdscTargets[it.itemId]?.contains(primaryItemId) == true
            }.takeIf { it >= 0 } ?: infeList.indexOfFirst {
                it.itemType == "mime" && it.contentType == "application/rdf+xml"
            }

            if (existingXmpIdx >= 0) {
                val entry = infeList.removeAt(existingXmpIdx)
                xmpItemId = entry.itemId
                // Place primary XMP entry FIRST in iinf (Google Photos HEIC scanner requirement!)
                infeList.add(0, entry)
                if (cdscTargets[entry.itemId]?.contains(primaryItemId) != true) {
                    newCdscPairs.add(entry.itemId to primaryItemId)
                }
            } else {
                val newId = ++maxItemId
                xmpItemId = newId
                val infeRaw = buildMimeInfe(newId, "application/rdf+xml")
                infeList.add(0, InfeEntry(newId, "mime", "application/rdf+xml", infeRaw))
                newCdscPairs.add(newId to primaryItemId)
            }
        }

        // Optional strictly length-preserving in-place sanitization of vendor EXIF motion flags
        // (Apple MakerNote Tag 17, Xiaomi 0x8897, OPPO UserComment oplus_*) when not replacing EXIF
        var effectiveUpsertExifTiff = upsertExifTiff
        var inPlaceExifPatch: Pair<ByteSpan, ByteArray>? = null
        if (sanitizeExifFlagsInPlace && effectiveUpsertExifTiff == null) {
            val existingExif = readPrimaryExifItem(source)
            if (existingExif != null) {
                val copy = existingExif.rawBlob.copyOf()
                val modified = JpegMetadataRewriter.sanitizeVendorExifFlagsInPlace(
                    buf = copy,
                    tiffStart = existingExif.tiffOffsetInBlob,
                    stripXiaomi0x8897 = true,
                    stripOplusUserComment = true,
                    stripAppleContentIdentifier = true
                )
                if (modified) {
                    if (existingExif.fileExtents.size == 1) {
                        inPlaceExifPatch = existingExif.fileExtents[0] to copy
                    } else {
                        effectiveUpsertExifTiff = copy.copyOfRange(existingExif.tiffOffsetInBlob, copy.size)
                    }
                }
            }
        }

        if (effectiveUpsertExifTiff != null) {
            // HEIC Exif item format: 4B big-endian offset (6) + "Exif\0\0" + TIFF bytes
            val exifBlob = ByteArrayOutputStream(10 + effectiveUpsertExifTiff.size).apply {
                write(byteArrayOf(0x00, 0x00, 0x00, 0x06))
                write("Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII))
                write(effectiveUpsertExifTiff)
            }.toByteArray()
            exifLocalOff = newMdatPayload.size().toLong()
            exifLen = exifBlob.size.toLong()
            newMdatPayload.write(exifBlob)

            val existingExif = infeList.firstOrNull {
                it.itemType == "Exif" && cdscTargets[it.itemId]?.contains(primaryItemId) == true
            } ?: infeList.firstOrNull { it.itemType == "Exif" }

            if (existingExif != null) {
                exifItemId = existingExif.itemId
                if (cdscTargets[existingExif.itemId]?.contains(primaryItemId) != true) {
                    newCdscPairs.add(existingExif.itemId to primaryItemId)
                }
            } else {
                val newId = ++maxItemId
                exifItemId = newId
                val infeRaw = buildExifInfe(newId)
                infeList.add(InfeEntry(newId, "Exif", null, infeRaw))
                newCdscPairs.add(newId to primaryItemId)
            }
        }

        // Upsert placeholder iloc items so we know exact serialized iloc & meta size first!
        val effectiveIloc = ensureOffsetSize(iloc)
        if (xmpItemId != null) {
            upsertIlocItem(effectiveIloc, xmpItemId, 0L, xmpLen)
        }
        if (exifItemId != null) {
            upsertIlocItem(effectiveIloc, exifItemId, 0L, exifLen)
        }

        val updatedIinf = buildIinf(iinfVersion, infeList)
        metaChildren[iinfIdx] = MetaChild("iinf", updatedIinf)

        if (newCdscPairs.isNotEmpty()) {
            val updatedIref = appendCdscToIref(irefOrig, irefVersion, newCdscPairs)
            if (irefIdx >= 0) {
                metaChildren[irefIdx] = MetaChild("iref", updatedIref)
            } else {
                metaChildren.add(MetaChild("iref", updatedIref))
            }
        }

        // Pass 1: compute exact new meta size (fixed-width iloc fields mean Pass 2 has identical size!)
        val placeholderIlocBytes = serializeIloc(effectiveIloc)
        metaChildren[ilocIdx] = MetaChild("iloc", placeholderIlocBytes)
        val newMetaSize = 12L + metaChildren.sumOf { it.bytes.size.toLong() }
        val deltaMeta = newMetaSize - metaBox.size

        // Compute exact new file offset for every kept box (handles both meta-before-mdat and mdat-before-meta,
        // and any removed boxes if one ever preceded another kept box)
        val oldToNewStart = HashMap<Long, Long>()
        var cursor = 0L
        for (b in keptBoxes) {
            oldToNewStart[b.offset] = cursor
            cursor += if (b.offset == metaBox.offset) newMetaSize else b.size
        }
        val appendedMdatOffset = cursor
        val appendedMdatDataOffset = appendedMdatOffset + 8L

        // Shift every existing construction_method == 0 iloc item offset cleanly!
        for (item in effectiveIloc.items) {
            if (item.itemId == xmpItemId || item.itemId == exifItemId) continue
            if (item.constructionMethod != 0) continue

            if (effectiveIloc.baseOffsetSize > 0 && item.baseOffset > 0L) {
                val shift = computeShiftForOldOffset(item.baseOffset, keptBoxes, oldToNewStart)
                item.baseOffset += shift
            } else {
                for (ext in item.extents) {
                    val shift = computeShiftForOldOffset(ext.extentOffset, keptBoxes, oldToNewStart)
                    ext.extentOffset += shift
                }
            }
        }

        // Fill exact final offsets for newly appended XMP / EXIF payloads in trailing mdat!
        if (xmpItemId != null) {
            upsertIlocItem(effectiveIloc, xmpItemId, appendedMdatDataOffset + xmpLocalOff, xmpLen)
        }
        if (exifItemId != null) {
            upsertIlocItem(effectiveIloc, exifItemId, appendedMdatDataOffset + exifLocalOff, exifLen)
        }

        // Pass 2: serialize final iloc & meta
        val finalIlocBytes = serializeIloc(effectiveIloc)
        metaChildren[ilocIdx] = MetaChild("iloc", finalIlocBytes)
        val finalMetaBytes = buildMetaBox(metaChildren)
        if (finalMetaBytes.size.toLong() != newMetaSize) {
            // Safety check: fixed width iloc must match pass 1 size exactly
            return false
        }

        // Write kept boxes in order (streaming large mdat boxes, sanitizing any old XMP/EXIF spans in-place)
        val sanitizeSorted = sanitizeOldXmpSpans.sortedBy { it.start }
        for (b in keptBoxes) {
            if (b.offset == metaBox.offset) {
                output.write(finalMetaBytes)
            } else {
                if (!copyBoxWithOptionalPatches(source, b, sanitizeSorted, inPlaceExifPatch, output)) return false
            }
        }

        // Write new mdat box holding updated XMP / EXIF payload (if any)
        val newMdatBytes = newMdatPayload.toByteArray()
        if (newMdatBytes.isNotEmpty()) {
            output.write(IsoBmffVideoCleaner.buildBox("mdat", newMdatBytes))
        }

        // Write optional trailing box (e.g. `mpvd` wrapping video stream!)
        if (trailingBoxType != null && trailingBoxSource != null && trailingBoxSpan != null && trailingBoxSpan.length > 0L) {
            val totalBoxSize = 8L + trailingBoxSpan.length
            if (totalBoxSize <= 0xFFFF_FFFFL) {
                val hdr = ByteArray(8)
                writeU32BE(hdr, 0, totalBoxSize)
                System.arraycopy(trailingBoxType.toByteArray(StandardCharsets.US_ASCII), 0, hdr, 4, 4)
                output.write(hdr)
            } else {
                val hdr = ByteArray(16)
                writeU32BE(hdr, 0, 1L)
                System.arraycopy(trailingBoxType.toByteArray(StandardCharsets.US_ASCII), 0, hdr, 4, 4)
                writeU64BE(hdr, 8, 16L + trailingBoxSpan.length)
                output.write(hdr)
            }
            if (!copySpan(trailingBoxSource, trailingBoxSpan.start, trailingBoxSpan.length, output)) return false
        }

        // Unused deltaMeta kept for readability of invariant check
        @Suppress("UNUSED_EXPRESSION")
        deltaMeta
        return true
    }

    private fun computeShiftForOldOffset(
        oldAbsOffset: Long,
        keptBoxes: List<IsoBox>,
        oldToNewStart: Map<Long, Long>
    ): Long {
        for (b in keptBoxes) {
            if (oldAbsOffset >= b.offset && oldAbsOffset < b.endExclusive) {
                val newStart = oldToNewStart[b.offset] ?: b.offset
                return newStart - b.offset
            }
        }
        return 0L
    }

    private fun copyBoxWithOptionalPatches(
        source: ByteSource,
        box: IsoBox,
        sanitizeSorted: List<ByteSpan>,
        inPlaceExifPatch: Pair<ByteSpan, ByteArray>?,
        output: OutputStream
    ): Boolean {
        data class BoxPatch(val span: ByteSpan, val precomputedBytes: ByteArray?)
        val patches = buildList {
            for (san in sanitizeSorted) {
                if (san.start >= box.offset && san.endExclusive <= box.endExclusive) {
                    add(BoxPatch(san, null))
                }
            }
            if (inPlaceExifPatch != null &&
                inPlaceExifPatch.first.start >= box.offset &&
                inPlaceExifPatch.first.endExclusive <= box.endExclusive
            ) {
                add(BoxPatch(inPlaceExifPatch.first, inPlaceExifPatch.second))
            }
        }.sortedBy { it.span.start }

        if (patches.isEmpty()) {
            return copySpan(source, box.offset, box.size, output)
        }
        var pos = box.offset
        for (patch in patches) {
            if (patch.span.start < pos) continue
            if (patch.span.start > pos) {
                if (!copySpan(source, pos, patch.span.start - pos, output)) return false
            }
            val bytesToWrite = patch.precomputedBytes ?: run {
                val raw = source.readBytes(patch.span.start, patch.span.length.toInt())
                if (raw.size != patch.span.length.toInt()) return false
                MotionPhotoProcessor.sanitizeXmpHeader(raw)
            }
            output.write(bytesToWrite)
            pos = patch.span.endExclusive
        }
        if (pos < box.endExclusive) {
            if (!copySpan(source, pos, box.endExclusive - pos, output)) return false
        }
        return true
    }

    private fun copySpan(source: ByteSource, start: Long, length: Long, output: OutputStream): Boolean {
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        var pos = start
        var remaining = length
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

    private data class MetaChild(val type: String, val bytes: ByteArray)

    private fun parseMetaChildren(metaBytes: ByteArray): List<MetaChild> {
        val out = mutableListOf<MetaChild>()
        var pos = 12 // skip 8B box hdr + 4B FullBox version/flags
        while (pos + 8 <= metaBytes.size) {
            val sz = readU32BE(metaBytes, pos).toInt()
            if (sz < 8 || pos + sz > metaBytes.size) break
            val type = String(metaBytes, pos + 4, 4, StandardCharsets.US_ASCII)
            out.add(MetaChild(type, metaBytes.copyOfRange(pos, pos + sz)))
            pos += sz
        }
        return out
    }

    private fun buildMetaBox(children: List<MetaChild>): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(byteArrayOf(0, 0, 0, 0)) // version 0 + flags 0
        for (c in children) body.write(c.bytes)
        return IsoBmffVideoCleaner.buildBox("meta", body.toByteArray())
    }

    private fun parsePitm(pitmBytes: ByteArray): Int? {
        if (pitmBytes.size < 14) return null
        val version = pitmBytes[8].toInt() and 0xFF
        return if (version == 0) {
            readU16BE(pitmBytes, 12)
        } else if (pitmBytes.size >= 16) {
            readU32BE(pitmBytes, 12).toInt()
        } else {
            null
        }
    }

    private fun parseIinf(iinfBytes: ByteArray): List<InfeEntry> {
        if (iinfBytes.size < 14) return emptyList()
        val version = iinfBytes[8].toInt() and 0xFF
        var pos = if (version == 0) 14 else 16
        val count = if (version == 0) readU16BE(iinfBytes, 12) else readU32BE(iinfBytes, 12).toInt()
        val result = mutableListOf<InfeEntry>()
        for (i in 0 until count) {
            if (pos + 8 > iinfBytes.size) break
            val sz = readU32BE(iinfBytes, pos).toInt()
            if (sz < 12 || pos + sz > iinfBytes.size) break
            val raw = iinfBytes.copyOfRange(pos, pos + sz)
            val infeVer = raw[8].toInt() and 0xFF
            var itemId = 0
            var itemType = ""
            var contentType: String? = null
            if (infeVer == 2 && raw.size >= 20) {
                itemId = readU16BE(raw, 12)
                itemType = String(raw, 16, 4, StandardCharsets.US_ASCII)
                if (itemType == "mime") contentType = parseMimeContentType(raw, 20)
            } else if (infeVer == 3 && raw.size >= 22) {
                itemId = readU32BE(raw, 12).toInt()
                itemType = String(raw, 18, 4, StandardCharsets.US_ASCII)
                if (itemType == "mime") contentType = parseMimeContentType(raw, 22)
            }
            result.add(InfeEntry(itemId, itemType, contentType, raw))
            pos += sz
        }
        return result
    }

    private fun parseMimeContentType(raw: ByteArray, start: Int): String? {
        // item_name (null-terminated) then content_type (null-terminated)
        var p = start
        while (p < raw.size && raw[p] != 0.toByte()) p++
        p++ // skip NUL after item_name
        if (p >= raw.size) return null
        val ctStart = p
        while (p < raw.size && raw[p] != 0.toByte()) p++
        return String(raw, ctStart, p - ctStart, StandardCharsets.US_ASCII)
    }

    private fun buildMimeInfe(itemId: Int, contentType: String): ByteArray {
        val out = ByteArrayOutputStream()
        val useV3 = itemId > 0xFFFF
        out.write(if (useV3) 3 else 2) // version
        out.write(byteArrayOf(0, 0, 0)) // flags
        if (useV3) writeU32(out, itemId.toLong()) else writeU16(out, itemId)
        writeU16(out, 0) // item_protection_index
        out.write("mime".toByteArray(StandardCharsets.US_ASCII))
        out.write(0) // empty item_name
        out.write(contentType.toByteArray(StandardCharsets.US_ASCII))
        out.write(0) // NUL terminator
        return IsoBmffVideoCleaner.buildBox("infe", out.toByteArray())
    }

    private fun buildExifInfe(itemId: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val useV3 = itemId > 0xFFFF
        out.write(if (useV3) 3 else 2)
        out.write(byteArrayOf(0, 0, 0))
        if (useV3) writeU32(out, itemId.toLong()) else writeU16(out, itemId)
        writeU16(out, 0)
        out.write("Exif".toByteArray(StandardCharsets.US_ASCII))
        out.write(0) // empty item_name
        return IsoBmffVideoCleaner.buildBox("infe", out.toByteArray())
    }

    private fun buildIinf(origVersion: Int, entries: List<InfeEntry>): ByteArray {
        val useV1 = origVersion >= 1 || entries.size > 0xFFFF
        val out = ByteArrayOutputStream()
        out.write(if (useV1) 1 else 0)
        out.write(byteArrayOf(0, 0, 0))
        if (useV1) writeU32(out, entries.size.toLong()) else writeU16(out, entries.size)
        for (e in entries) out.write(e.rawBox)
        return IsoBmffVideoCleaner.buildBox("iinf", out.toByteArray())
    }

    private fun parseIrefCdsc(irefBytes: ByteArray): Map<Int, Set<Int>> {
        if (irefBytes.size < 12) return emptyMap()
        val version = irefBytes[8].toInt() and 0xFF
        val idLen = if (version == 0) 2 else 4
        val result = HashMap<Int, MutableSet<Int>>()
        var pos = 12
        while (pos + 8 <= irefBytes.size) {
            val sz = readU32BE(irefBytes, pos).toInt()
            if (sz < 8 || pos + sz > irefBytes.size) break
            val type = String(irefBytes, pos + 4, 4, StandardCharsets.US_ASCII)
            if (type == "cdsc" && pos + 8 + idLen + 2 <= pos + sz) {
                val fromId = if (idLen == 2) readU16BE(irefBytes, pos + 8) else readU32BE(irefBytes, pos + 8).toInt()
                val refCnt = readU16BE(irefBytes, pos + 8 + idLen)
                var rp = pos + 8 + idLen + 2
                val targets = result.getOrPut(fromId) { HashSet() }
                for (i in 0 until refCnt) {
                    if (rp + idLen > pos + sz) break
                    val toId = if (idLen == 2) readU16BE(irefBytes, rp) else readU32BE(irefBytes, rp).toInt()
                    targets.add(toId)
                    rp += idLen
                }
            }
            pos += sz
        }
        return result
    }

    private fun appendCdscToIref(
        origIref: ByteArray?,
        origVersion: Int,
        newPairs: List<Pair<Int, Int>>
    ): ByteArray {
        val useV1 = origVersion >= 1 || newPairs.any { it.first > 0xFFFF || it.second > 0xFFFF }
        val body = ByteArrayOutputStream()
        body.write(if (useV1) 1 else 0)
        body.write(byteArrayOf(0, 0, 0))
        if (origIref != null && origIref.size > 12) {
            if (!useV1 || origVersion >= 1) {
                body.write(origIref, 12, origIref.size - 12)
            } else {
                // Upgrade v0 reference boxes to v1 (16-bit -> 32-bit IDs)
                var pos = 12
                while (pos + 8 <= origIref.size) {
                    val sz = readU32BE(origIref, pos).toInt()
                    if (sz < 12 || pos + sz > origIref.size) break
                    val type = String(origIref, pos + 4, 4, StandardCharsets.US_ASCII)
                    val fromId = readU16BE(origIref, pos + 8)
                    val cnt = readU16BE(origIref, pos + 10)
                    val rb = ByteArrayOutputStream()
                    writeU32(rb, fromId.toLong())
                    writeU16(rb, cnt)
                    var rp = pos + 12
                    for (i in 0 until cnt) {
                        if (rp + 2 > pos + sz) break
                        writeU32(rb, readU16BE(origIref, rp).toLong())
                        rp += 2
                    }
                    body.write(IsoBmffVideoCleaner.buildBox(type, rb.toByteArray()))
                    pos += sz
                }
            }
        }
        for ((fromId, toId) in newPairs) {
            val cdsc = ByteArrayOutputStream()
            if (useV1) {
                writeU32(cdsc, fromId.toLong())
                writeU16(cdsc, 1)
                writeU32(cdsc, toId.toLong())
            } else {
                writeU16(cdsc, fromId)
                writeU16(cdsc, 1)
                writeU16(cdsc, toId)
            }
            body.write(IsoBmffVideoCleaner.buildBox("cdsc", cdsc.toByteArray()))
        }
        return IsoBmffVideoCleaner.buildBox("iref", body.toByteArray())
    }

    private fun parseIloc(bytes: ByteArray): IlocBoxData? {
        if (bytes.size < 16) return null
        val version = bytes[8].toInt() and 0xFF
        val flags = ((bytes[9].toInt() and 0xFF) shl 16) or
            ((bytes[10].toInt() and 0xFF) shl 8) or
            (bytes[11].toInt() and 0xFF)
        val offsetSize = (bytes[12].toInt() ushr 4) and 0x0F
        val lengthSize = bytes[12].toInt() and 0x0F
        val baseOffsetSize = (bytes[13].toInt() ushr 4) and 0x0F
        val indexSize = if (version == 1 || version == 2) (bytes[13].toInt() and 0x0F) else 0

        var pos = 14
        val itemCount = if (version < 2) {
            val c = readU16BE(bytes, pos); pos += 2; c
        } else {
            val c = readU32BE(bytes, pos).toInt(); pos += 4; c
        }
        val items = mutableListOf<IlocItem>()
        for (i in 0 until itemCount) {
            if (pos + 6 > bytes.size) return null
            val itemId = if (version < 2) {
                val id = readU16BE(bytes, pos); pos += 2; id
            } else {
                val id = readU32BE(bytes, pos).toInt(); pos += 4; id
            }
            val method = if (version == 1 || version == 2) {
                val m = readU16BE(bytes, pos) and 0x0F; pos += 2; m
            } else {
                0
            }
            val dataRefIdx = readU16BE(bytes, pos); pos += 2
            val baseOffset = readSizedUint(bytes, pos, baseOffsetSize); pos += baseOffsetSize
            val extentCount = readU16BE(bytes, pos); pos += 2
            val extents = mutableListOf<IlocExtent>()
            for (e in 0 until extentCount) {
                val extIdx = if ((version == 1 || version == 2) && indexSize > 0) {
                    val v = readSizedUint(bytes, pos, indexSize); pos += indexSize; v
                } else {
                    0L
                }
                val extOff = readSizedUint(bytes, pos, offsetSize); pos += offsetSize
                val extLen = readSizedUint(bytes, pos, lengthSize); pos += lengthSize
                extents.add(IlocExtent(extIdx, extOff, extLen))
            }
            items.add(IlocItem(itemId, method, dataRefIdx, baseOffset, extents))
        }
        return IlocBoxData(version, flags, offsetSize, lengthSize, baseOffsetSize, indexSize, items)
    }

    private fun ensureOffsetSize(iloc: IlocBoxData): IlocBoxData {
        // Ensure offsetSize and lengthSize are at least 4 bytes so appended mdat offsets always fit
        val newOffSize = if (iloc.offsetSize < 4) 4 else iloc.offsetSize
        val newLenSize = if (iloc.lengthSize < 4) 4 else iloc.lengthSize
        return iloc.copy(offsetSize = newOffSize, lengthSize = newLenSize)
    }

    private fun upsertIlocItem(iloc: IlocBoxData, itemId: Int, absOffset: Long, length: Long) {
        val existingIdx = iloc.items.indexOfFirst { it.itemId == itemId }
        val newItem = IlocItem(
            itemId = itemId,
            constructionMethod = 0,
            dataRefIndex = 0,
            baseOffset = 0L,
            extents = mutableListOf(IlocExtent(0L, absOffset, length))
        )
        if (existingIdx >= 0) {
            iloc.items[existingIdx] = newItem
        } else {
            iloc.items.add(newItem)
        }
    }

    private fun serializeIloc(iloc: IlocBoxData): ByteArray {
        val needV2 = iloc.version == 2 || iloc.items.any { it.itemId > 0xFFFF } || iloc.items.size > 0xFFFF
        val ver = if (needV2) 2 else iloc.version
        val out = ByteArrayOutputStream()
        out.write(ver)
        out.write((iloc.flags ushr 16) and 0xFF)
        out.write((iloc.flags ushr 8) and 0xFF)
        out.write(iloc.flags and 0xFF)
        out.write(((iloc.offsetSize and 0x0F) shl 4) or (iloc.lengthSize and 0x0F))
        val idxBits = if (ver == 1 || ver == 2) (iloc.indexSize and 0x0F) else 0
        out.write(((iloc.baseOffsetSize and 0x0F) shl 4) or idxBits)
        if (ver < 2) writeU16(out, iloc.items.size) else writeU32(out, iloc.items.size.toLong())

        for (item in iloc.items) {
            if (ver < 2) writeU16(out, item.itemId) else writeU32(out, item.itemId.toLong())
            if (ver == 1 || ver == 2) writeU16(out, item.constructionMethod and 0x0F)
            writeU16(out, item.dataRefIndex)
            writeSizedUint(out, item.baseOffset, iloc.baseOffsetSize)
            writeU16(out, item.extents.size)
            for (ext in item.extents) {
                if ((ver == 1 || ver == 2) && iloc.indexSize > 0) {
                    writeSizedUint(out, ext.extentIndex, iloc.indexSize)
                }
                writeSizedUint(out, ext.extentOffset, iloc.offsetSize)
                writeSizedUint(out, ext.extentLength, iloc.lengthSize)
            }
        }
        return IsoBmffVideoCleaner.buildBox("iloc", out.toByteArray())
    }

    private fun readU16BE(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)

    private fun readU32BE(buf: ByteArray, off: Int): Long =
        ((buf[off].toLong() and 0xFF) shl 24) or
            ((buf[off + 1].toLong() and 0xFF) shl 16) or
            ((buf[off + 2].toLong() and 0xFF) shl 8) or
            (buf[off + 3].toLong() and 0xFF)

    private fun readSizedUint(buf: ByteArray, off: Int, size: Int): Long = when (size) {
        0 -> 0L
        4 -> readU32BE(buf, off)
        8 -> IsoBmffScanner.readInt64BE(buf, off)
        else -> 0L
    }

    private fun writeU16(out: OutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeU32(out: OutputStream, value: Long) {
        out.write(((value ushr 24) and 0xFF).toInt())
        out.write(((value ushr 16) and 0xFF).toInt())
        out.write(((value ushr 8) and 0xFF).toInt())
        out.write((value and 0xFF).toInt())
    }

    private fun writeU32BE(buf: ByteArray, off: Int, value: Long) {
        buf[off] = ((value ushr 24) and 0xFF).toByte()
        buf[off + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[off + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 3] = (value and 0xFF).toByte()
    }

    private fun writeU64BE(buf: ByteArray, off: Int, value: Long) {
        for (i in 0 until 8) {
            buf[off + i] = ((value ushr ((7 - i) * 8)) and 0xFF).toByte()
        }
    }

    private fun writeSizedUint(out: OutputStream, value: Long, size: Int) {
        when (size) {
            0 -> Unit
            4 -> writeU32(out, value)
            8 -> {
                for (i in 7 downTo 0) out.write(((value ushr (i * 8)) and 0xFF).toInt())
            }
        }
    }
}
