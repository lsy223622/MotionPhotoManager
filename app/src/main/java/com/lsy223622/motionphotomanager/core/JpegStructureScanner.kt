package com.lsy223622.motionphotomanager.core

import java.nio.charset.StandardCharsets

data class JpegHeaderScan(
    val startOffset: Long,
    val sosOffset: Long,
    val xmpBlocks: List<String>,
    val hasMpf: Boolean,
    val hasIsoGainMap: Boolean
)

data class XmpContainerItem(
    val semantic: String?,
    val mime: String?,
    val length: Long?,
    val padding: Long?
)

data class XmpMotionMetadata(
    val isMotionPhoto: Boolean,
    val isMicroVideo: Boolean,
    val microVideoOffset: Long?,
    val presentationTimestampUs: Long?,
    val items: List<XmpContainerItem>,
    val isOplus: Boolean,
    val oplusVideoLength: Long?,
    val isVivo: Boolean,
    val isXiaomi: Boolean,
    val meizuLivePhotoLength: Long? = null,
    val meizuCoverTimeUs: Long? = null
) {
    val motionPhotoItem: XmpContainerItem?
        get() = items.firstOrNull {
            it.semantic.equals("MotionPhoto", ignoreCase = true) ||
                (it.mime != null && it.mime.startsWith("video/", ignoreCase = true) && (it.length ?: 0L) > 0L)
        }

    val gainMapItem: XmpContainerItem?
        get() = items.firstOrNull { it.semantic.equals("GainMap", ignoreCase = true) }

    val primaryItem: XmpContainerItem?
        get() = items.firstOrNull { it.semantic.equals("Primary", ignoreCase = true) }

    val hasAnyMotionSignal: Boolean
        get() = isMotionPhoto || isMicroVideo || (motionPhotoItem?.length ?: 0L) > 0L || (microVideoOffset ?: 0L) > 0L || (meizuLivePhotoLength ?: 0L) > 0L
}

object JpegStructureScanner {
    private val XMP_PREFIX = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val EXIF_PREFIX = "Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val MPF_PREFIX = byteArrayOf('M'.code.toByte(), 'P'.code.toByte(), 'F'.code.toByte(), 0x00)
    private val ISO_GM_PREFIX = "urn:iso:std:iso:ts:21496:-1\u0000".toByteArray(StandardCharsets.US_ASCII)

    private val CONTAINER_ITEM_REGEX = Regex("(?s)<(?:[A-Za-z0-9_]+:)?Item\\b([^>]*?)(?:/>|>(.*?)</(?:[A-Za-z0-9_]+:)?Item>)")
    private val RDF_LI_REGEX = Regex("(?s)<rdf:li\\b[^>]*>(.*?)</rdf:li>")

    fun isJpegAt(source: ByteSource, offset: Long = 0L): Boolean {
        if (offset < 0L || offset + 3L > source.length) return false
        val magic = source.readBytes(offset, 3)
        return magic.size == 3 &&
            magic[0] == 0xFF.toByte() &&
            magic[1] == 0xD8.toByte() &&
            magic[2] == 0xFF.toByte()
    }

    /**
     * Fast header-only scan of a JPEG frame starting at [startOffset].
     * Stops at SOS (0xFFDA) or EOI (0xFFD9) without touching entropy-coded image data.
     */
    fun scanHeaders(source: ByteSource, startOffset: Long = 0L): JpegHeaderScan? {
        if (!isJpegAt(source, startOffset)) return null
        var pos = startOffset + 2L
        val limit = source.length
        val xmpBlocks = mutableListOf<String>()
        var hasMpf = false
        var hasIsoGainMap = false
        var segmentCount = 0

        while (pos + 2L <= limit && segmentCount < 512) {
            val pair = source.readBytes(pos, 2)
            if (pair.size < 2 || pair[0] != 0xFF.toByte()) break
            // Skip fill 0xFF bytes
            var marker = pair[1].toInt() and 0xFF
            pos += 2L
            while (marker == 0xFF && pos < limit) {
                val next = source.readBytes(pos, 1)
                if (next.isEmpty()) break
                marker = next[0].toInt() and 0xFF
                pos++
            }
            if (marker == 0xDA || marker == 0xD9) {
                // Reached SOS or EOI
                return JpegHeaderScan(
                    startOffset = startOffset,
                    sosOffset = pos - 2L,
                    xmpBlocks = xmpBlocks,
                    hasMpf = hasMpf,
                    hasIsoGainMap = hasIsoGainMap
                )
            }
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                segmentCount++
                continue
            }
            if (pos + 2L > limit) break
            val lenBytes = source.readBytes(pos, 2)
            if (lenBytes.size < 2) break
            val segLen = ((lenBytes[0].toInt() and 0xFF) shl 8) or (lenBytes[1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > limit) break

            val payloadLen = segLen - 2
            val payloadOffset = pos + 2L
            if (marker == 0xE1 && payloadLen > XMP_PREFIX.size) {
                val probe = source.readBytes(payloadOffset, XMP_PREFIX.size)
                if (probe.contentEquals(XMP_PREFIX)) {
                    val xmlBytes = source.readBytes(payloadOffset + XMP_PREFIX.size, payloadLen - XMP_PREFIX.size)
                    xmpBlocks.add(String(xmlBytes, StandardCharsets.UTF_8).trim('\u0000', ' '))
                }
            } else if (marker == 0xE2 && payloadLen >= 4) {
                val probe = source.readBytes(payloadOffset, minOf(payloadLen, ISO_GM_PREFIX.size))
                if (probe.size >= MPF_PREFIX.size && probe.copyOfRange(0, MPF_PREFIX.size).contentEquals(MPF_PREFIX)) {
                    hasMpf = true
                } else if (probe.size >= ISO_GM_PREFIX.size && probe.contentEquals(ISO_GM_PREFIX)) {
                    hasIsoGainMap = true
                }
            }

            pos += segLen.toLong()
            segmentCount++
        }

        return JpegHeaderScan(
            startOffset = startOffset,
            sosOffset = pos,
            xmpBlocks = xmpBlocks,
            hasMpf = hasMpf,
            hasIsoGainMap = hasIsoGainMap
        )
    }

    /**
     * Checks APP1 EXIF IFD0 / ExifIFD for Xiaomi's private Motion Photo flag (tag `0x8897` != 0).
     * Intended to be called only on confirmed motion photo JPEGs so static-photo scans stay fast.
     */
    fun hasXiaomiMotionFlag0x8897(source: ByteSource, startOffset: Long = 0L): Boolean {
        val tiff = JpegMetadataRewriter.extractExifTiff(source, startOffset) ?: return false
        if (tiff.size < 8) return false
        val bigEndian = when {
            tiff[0] == 'M'.code.toByte() && tiff[1] == 'M'.code.toByte() -> true
            tiff[0] == 'I'.code.toByte() && tiff[1] == 'I'.code.toByte() -> false
            else -> return false
        }
        fun u16(off: Int): Int = if (bigEndian) {
            ((tiff[off].toInt() and 0xFF) shl 8) or (tiff[off + 1].toInt() and 0xFF)
        } else {
            (tiff[off].toInt() and 0xFF) or ((tiff[off + 1].toInt() and 0xFF) shl 8)
        }
        fun u32(off: Int): Long = if (bigEndian) {
            ((tiff[off].toLong() and 0xFF) shl 24) or
                ((tiff[off + 1].toLong() and 0xFF) shl 16) or
                ((tiff[off + 2].toLong() and 0xFF) shl 8) or
                (tiff[off + 3].toLong() and 0xFF)
        } else {
            (tiff[off].toLong() and 0xFF) or
                ((tiff[off + 1].toLong() and 0xFF) shl 8) or
                ((tiff[off + 2].toLong() and 0xFF) shl 16) or
                ((tiff[off + 3].toLong() and 0xFF) shl 24)
        }
        if (u16(2) != 42) return false

        fun scanIfd(ifdOffset: Int): Pair<Boolean, Int> {
            if (ifdOffset < 8 || ifdOffset + 2 > tiff.size) return false to -1
            val count = u16(ifdOffset)
            if (count <= 0 || count > 512) return false to -1
            var exifSubIfd = -1
            for (i in 0 until count) {
                val eo = ifdOffset + 2 + i * 12
                if (eo + 12 > tiff.size) break
                val tag = u16(eo)
                if (tag == 0x8897) {
                    val rawVal = u32(eo + 8)
                    if (rawVal != 0L) return true to exifSubIfd
                } else if (tag == 0x8769) {
                    exifSubIfd = u32(eo + 8).toInt()
                }
            }
            return false to exifSubIfd
        }

        val ifd0Off = u32(4).toInt()
        val (foundInIfd0, exifSubOff) = scanIfd(ifd0Off)
        if (foundInIfd0) return true
        if (exifSubOff > 0) {
            val (foundInExif, _) = scanIfd(exifSubOff)
            if (foundInExif) return true
        }
        return false
    }

    /**
     * Finds the exact end offset (exclusive, right after 0xFF 0xD9 EOI) of a single JPEG frame
     * starting at [startOffset]. Uses chunked buffered scanning over entropy-coded data so it
     * handles multi-megabyte frames without loading them into RAM.
     */
    fun findJpegFrameEnd(source: ByteSource, startOffset: Long = 0L, maxEnd: Long = source.length): Long {
        if (!isJpegAt(source, startOffset)) return -1L
        var pos = startOffset + 2L
        val limit = minOf(maxEnd, source.length)
        val chunk = ByteArray(64 * 1024)

        while (pos + 2L <= limit) {
            val pair = source.readBytes(pos, 2)
            if (pair.size < 2 || pair[0] != 0xFF.toByte()) return -1L
            var marker = pair[1].toInt() and 0xFF
            pos += 2L
            while (marker == 0xFF && pos < limit) {
                val next = source.readBytes(pos, 1)
                if (next.isEmpty()) return -1L
                marker = next[0].toInt() and 0xFF
                pos++
            }
            if (marker == 0xD9) {
                return pos
            }
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                continue
            }
            if (pos + 2L > limit) return -1L
            val lenBytes = source.readBytes(pos, 2)
            if (lenBytes.size < 2) return -1L
            val segLen = ((lenBytes[0].toInt() and 0xFF) shl 8) or (lenBytes[1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > limit) return -1L
            pos += segLen.toLong()

            if (marker == 0xDA) {
                // Scan entropy-coded data until next unescaped non-RST marker
                pos = scanEntropyCodedData(source, pos, limit, chunk)
                if (pos < 0L) return -1L
            }
        }
        return -1L
    }

    private fun scanEntropyCodedData(
        source: ByteSource,
        startOffset: Long,
        limit: Long,
        chunk: ByteArray
    ): Long {
        var pos = startOffset
        var prevWasFF = false
        while (pos < limit) {
            val toRead = minOf(chunk.size.toLong(), limit - pos).toInt()
            val read = source.readAt(pos, chunk, 0, toRead)
            if (read <= 0) return -1L
            var i = 0
            while (i < read) {
                val b = chunk[i].toInt() and 0xFF
                if (prevWasFF) {
                    if (b == 0x00 || b in 0xD0..0xD7) {
                        prevWasFF = false
                    } else if (b == 0xFF) {
                        prevWasFF = true
                    } else {
                        // Found a real marker at pos + i - 1
                        return pos + i - 1L
                    }
                } else if (b == 0xFF) {
                    prevWasFF = true
                }
                i++
            }
            pos += read.toLong()
        }
        return -1L
    }

    fun parseXmp(xmpBlocks: List<String>): XmpMotionMetadata? {
        if (xmpBlocks.isEmpty()) return null
        val combined = xmpBlocks.joinToString("\n")
        val motionPhotoFlag = extractTagValue(combined, "MotionPhoto")?.toIntOrNull()
        val microVideoFlag = extractTagValue(combined, "MicroVideo")?.toIntOrNull()
        val microVideoOffset = extractTagValue(combined, "MicroVideoOffset")?.toLongOrNull()?.takeIf { it > 0L }
        val pts = extractTagValue(combined, "MotionPhotoPresentationTimestampUs")?.toLongOrNull()
            ?: extractTagValue(combined, "MicroVideoPresentationTimestampUs")?.toLongOrNull()
            ?: extractTagValue(combined, "MotionPhotoPrimaryPresentationTimestampUs")?.toLongOrNull()

        val items = parseContainerItems(combined)
        val isOplus = combined.contains("OpCamera:") || combined.contains("ns.oplus.com")
        val oplusVideoLen = extractTagValue(combined, "VideoLength", prefix = "OpCamera")?.toLongOrNull()?.takeIf { it > 0L }
        val isVivo = combined.contains("VMotionPhotoVersion") || combined.contains("VMotionPhotoSource")
        val isXiaomi = combined.contains("MiCamera:") || combined.contains("ns.xiaomi.com")

        // Meizu legacy: LivePhoto="<originMs>_<movieLen>", optional LiveCover="<coverMs>"
        var meizuLen: Long? = null
        var meizuCoverUs: Long? = null
        val meizuRaw = extractTagValue(combined, "LivePhoto")
        if (meizuRaw != null) {
            val parts = meizuRaw.split('_')
            if (parts.size == 2) {
                val originMs = parts[0].toLongOrNull()
                val movieLen = parts[1].toLongOrNull()?.takeIf { it > 0L }
                if (movieLen != null) {
                    meizuLen = movieLen
                    val liveCoverMs = extractTagValue(combined, "LiveCover")?.toLongOrNull()
                    val chosenMs = liveCoverMs ?: originMs
                    if (chosenMs != null && chosenMs >= 0L) {
                        meizuCoverUs = chosenMs * 1000L
                    }
                }
            }
        }

        val meta = XmpMotionMetadata(
            isMotionPhoto = motionPhotoFlag == 1,
            isMicroVideo = microVideoFlag == 1,
            microVideoOffset = microVideoOffset,
            presentationTimestampUs = pts ?: meizuCoverUs,
            items = items,
            isOplus = isOplus,
            oplusVideoLength = oplusVideoLen,
            isVivo = isVivo,
            isXiaomi = isXiaomi,
            meizuLivePhotoLength = meizuLen,
            meizuCoverTimeUs = meizuCoverUs
        )
        return if (meta.hasAnyMotionSignal || items.isNotEmpty()) meta else null
    }

    private fun parseContainerItems(xml: String): List<XmpContainerItem> {
        val result = mutableListOf<XmpContainerItem>()
        for (match in CONTAINER_ITEM_REGEX.findAll(xml)) {
            val attrsAndBody = match.groupValues[1] + "\n" + match.groupValues[2]
            result.add(parseSingleItem(attrsAndBody))
        }
        if (result.isEmpty()) {
            // Fallback for rdf:li directly carrying Item:* attributes/elements
            for (match in RDF_LI_REGEX.findAll(xml)) {
                val body = match.groupValues[1]
                if (body.contains("Item:Semantic") || body.contains("Item:Mime")) {
                    result.add(parseSingleItem(body))
                }
            }
        }
        return result
    }

    private fun parseSingleItem(text: String): XmpContainerItem {
        return XmpContainerItem(
            semantic = extractTagValue(text, "Semantic", prefix = "Item"),
            mime = extractTagValue(text, "Mime", prefix = "Item"),
            length = extractTagValue(text, "Length", prefix = "Item")?.toLongOrNull(),
            padding = extractTagValue(text, "Padding", prefix = "Item")?.toLongOrNull()
        )
    }

    private fun extractTagValue(xml: String, localName: String, prefix: String? = null): String? {
        val prefixPattern = if (prefix != null) Regex.escape(prefix) else "[A-Za-z0-9_]+"
        val attrRegex = Regex("""(?:^|[\s<])$prefixPattern:$localName\s*=\s*["']([^"']*)["']""")
        attrRegex.find(xml)?.let { return it.groupValues[1].trim() }
        val elemRegex = Regex("""<$prefixPattern:$localName\b[^>]*>([^<]*)</$prefixPattern:$localName>""")
        elemRegex.find(xml)?.let { return it.groupValues[1].trim() }
        return null
    }
}
