package com.lsy223622.motionphotomanager.core

import java.nio.charset.StandardCharsets

/**
 * Parses Google Motion Photo 1.0 HEIC (`mpvd` box) and Samsung Motion Photo HEIC
 * (`mpvd` + `sefd` or legacy S20 `sefd`-only without XMP), preserving Ultra HDR GainMaps (`tmap` / `hdrgm`).
 */
object HeicMotionPhotoParser {
    private val HEIC_BRANDS = setOf(
        "heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs", "mif1", "msf1"
    )
    private val XMP_START = "<x:xmpmeta".toByteArray(StandardCharsets.US_ASCII)
    private val XMP_END = "</x:xmpmeta>".toByteArray(StandardCharsets.US_ASCII)
    private val TMAP_BYTES = "tmap".toByteArray(StandardCharsets.US_ASCII)

    fun isHeicAt(source: ByteSource): Boolean {
        val ftyp = IsoBmffScanner.readBoxHeader(source, 0L) ?: return false
        return ftyp.type == "ftyp" && ftyp.majorBrand in HEIC_BRANDS
    }

    fun inspect(source: ByteSource): MotionPhotoMetadata? {
        if (!isHeicAt(source)) return null
        val boxes = IsoBmffScanner.listTopLevelBoxes(source)
        if (boxes.isEmpty()) return null

        val mpvdBox = boxes.firstOrNull { it.type == "mpvd" }
        val sefdBox = boxes.firstOrNull { it.type == "sefd" }
        // Fast reject for ordinary static HEIC images (including Apple paired Live Photo stills)
        if (mpvdBox == null && sefdBox == null) return null

        // Locate primary embedded video span
        var measuredVideo: Pair<ByteSpan, VideoContainerType>? = null
        if (mpvdBox != null) {
            measuredVideo = IsoBmffScanner.measureVideoSpan(source, mpvdBox.payloadOffset, mpvdBox.endExclusive)
        }
        if (measuredVideo == null && sefdBox != null) {
            val sef = SamsungSefParser.parse(source, sefdBox.endExclusive)
            val mpData = sef?.findMotionPhotoData()
            if (mpData != null && mpData.payloadLength > 16L) {
                measuredVideo = IsoBmffScanner.measureVideoSpan(source, mpData.payloadStart, sef.sefhOffset)
            }
        }
        if (measuredVideo == null) return null

        // Collect all removable motion boxes (mpvd / sefd)
        val removeBoxes = boxes.filter { it.type == "mpvd" || it.type == "sefd" }
        val removeSpans = removeBoxes.map { ByteSpan(it.offset, it.size) }

        // Find XMP spans inside kept boxes (meta & mdat) so we can read PTS/GainMap and sanitize in-place
        val keptBoxes = boxes.filterNot { it.type == "mpvd" || it.type == "sefd" }
        val xmpSpans = mutableListOf<ByteSpan>()
        val xmpBlocks = mutableListOf<String>()
        var hasTmap = false

        for (box in keptBoxes) {
            if (box.type == "meta") {
                val metaLen = minOf(box.size, 256L * 1024L).toInt()
                val metaBytes = source.readBytes(box.offset, metaLen)
                if (indexOfBytes(metaBytes, TMAP_BYTES, 0) >= 0 ||
                    String(metaBytes, StandardCharsets.ISO_8859_1).contains("hdrgainmap", ignoreCase = true)
                ) {
                    hasTmap = true
                }
                findXmpSpansInBuffer(metaBytes, box.offset, xmpSpans, xmpBlocks)
            } else if (box.type == "mdat") {
                // Samsung/Google HEIC stores XMP items near the tail (or occasionally head) of mdat
                val windowSize = minOf(box.size, 128L * 1024L).toInt()
                val tailStart = box.endExclusive - windowSize
                val tailBytes = source.readBytes(tailStart, windowSize)
                findXmpSpansInBuffer(tailBytes, tailStart, xmpSpans, xmpBlocks)
                if (xmpSpans.isEmpty() && tailStart > box.offset) {
                    val headSize = minOf(tailStart - box.offset, 64L * 1024L).toInt()
                    val headBytes = source.readBytes(box.offset, headSize)
                    findXmpSpansInBuffer(headBytes, box.offset, xmpSpans, xmpBlocks)
                }
            }
        }

        val xmpMeta = JpegStructureScanner.parseXmp(xmpBlocks)
        val hasHdrGainMap = hasTmap || xmpBlocks.any {
            it.contains("hdrgm:") || it.contains("hdrgainmap", ignoreCase = true)
        }
        val format = if (sefdBox != null) MotionPhotoFormat.SAMSUNG_HEIC else MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1

        // Only sanitize XMP spans that actually contain MotionPhoto/MicroVideo declarations (never touch pure hdrgm XMP!)
        val motionXmpSpans = xmpSpans.zip(xmpBlocks)
            .filter { (_, xml) ->
                xml.contains("MotionPhoto") || xml.contains("MicroVideo")
            }
            .map { it.first }

        val keptLength = (source.length - removeSpans.sumOf { it.length }).coerceAtLeast(0L)
        return MotionPhotoMetadata(
            format = format,
            stillContainer = StillContainerType.HEIC,
            videoContainer = measuredVideo.second,
            totalLength = source.length,
            primaryImageSpan = ByteSpan(0L, keptLength),
            stillSpan = ByteSpan(0L, keptLength),
            gainMapSpan = null,
            videoSpan = measuredVideo.first,
            primaryHeaderEnd = 0L,
            presentationTimestampUs = xmpMeta?.presentationTimestampUs,
            heicRemoveBoxSpans = removeSpans,
            heicXmpSanitizeSpans = motionXmpSpans,
            heicHasGainMap = hasHdrGainMap
        )
    }

    private fun findXmpSpansInBuffer(
        buf: ByteArray,
        baseOffset: Long,
        outSpans: MutableList<ByteSpan>,
        outBlocks: MutableList<String>
    ) {
        var pos = 0
        while (pos < buf.size) {
            val s = indexOfBytes(buf, XMP_START, pos)
            if (s < 0) break
            val e = indexOfBytes(buf, XMP_END, s + XMP_START.size)
            if (e < 0) break
            val endPos = e + XMP_END.size
            val span = ByteSpan(baseOffset + s, (endPos - s).toLong())
            if (outSpans.none { it.start == span.start }) {
                outSpans.add(span)
                outBlocks.add(String(buf, s, endPos - s, StandardCharsets.UTF_8))
            }
            pos = endPos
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
}
