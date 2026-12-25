package com.lsy223622.motionphotomanager.core

import java.nio.charset.StandardCharsets

data class IsoBox(
    val type: String,
    val offset: Long,
    val size: Long,
    val headerSize: Int,
    val majorBrand: String? = null
) {
    val payloadOffset: Long
        get() = offset + headerSize

    val payloadSize: Long
        get() = size - headerSize

    val endExclusive: Long
        get() = offset + size
}

object IsoBmffScanner {
    private val KNOWN_TOP_LEVEL_VIDEO_BOXES = setOf(
        "ftyp", "free", "skip", "wide", "mdat", "moov", "moof", "mfra",
        "udta", "meta", "uuid", "pdin", "styp", "sidx", "emsg", "prft",
        "beam"
    )

    private val NON_VIDEO_IMAGE_BRANDS = setOf(
        "heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs",
        "mif1", "msf1", "avif", "avis", "jxl "
    )

    fun readBoxHeader(source: ByteSource, offset: Long, limit: Long = source.length): IsoBox? {
        if (offset < 0L || offset + 8L > limit) return null
        val hdr = source.readBytes(offset, 16)
        if (hdr.size < 8) return null

        val rawSize = readUInt32BE(hdr, 0)
        val typeBytes = hdr.copyOfRange(4, 8)
        if (!isPrintableAscii(typeBytes)) return null
        val type = String(typeBytes, StandardCharsets.US_ASCII)

        val size: Long
        val headerSize: Int
        when (rawSize) {
            1L -> {
                if (hdr.size < 16) return null
                size = readInt64BE(hdr, 8)
                headerSize = 16
            }
            0L -> {
                size = limit - offset
                headerSize = 8
            }
            else -> {
                size = rawSize
                headerSize = 8
            }
        }

        if (size < headerSize || offset + size > limit) return null

        var majorBrand: String? = null
        if (type == "ftyp" && size >= headerSize + 4) {
            val brandBytes = if (headerSize == 8 && hdr.size >= 12) {
                hdr.copyOfRange(8, 12)
            } else {
                source.readBytes(offset + headerSize, 4)
            }
            if (brandBytes.size == 4 && isPrintableAscii(brandBytes)) {
                majorBrand = String(brandBytes, StandardCharsets.US_ASCII)
            }
        }

        return IsoBox(
            type = type,
            offset = offset,
            size = size,
            headerSize = headerSize,
            majorBrand = majorBrand
        )
    }

    /**
     * Walks consecutive valid ISOBMFF top-level boxes starting from [startOffset].
     * Stops cleanly before any trailing non-MP4 data (Samsung SEFH, OPPO jxrs, Huawei/Honor LIVE_,
     * vivo footer) or a second `ftyp` box (OPPO ColorOS 16 dual-stream subVideo).
     */
    fun measureVideoSpan(
        source: ByteSource,
        startOffset: Long,
        maxEnd: Long = source.length
    ): Pair<ByteSpan, VideoContainerType>? {
        val first = readBoxHeader(source, startOffset, maxEnd) ?: return null
        if (first.type != "ftyp") return null
        val majorBrand = first.majorBrand ?: return null
        if (majorBrand in NON_VIDEO_IMAGE_BRANDS) return null
        if (first.size > 128L) return null

        var pos = first.endExclusive
        var hasMoovOrMdat = false
        var boxCount = 1

        while (pos + 8L <= maxEnd && boxCount < 128) {
            val box = readBoxHeader(source, pos, maxEnd) ?: break
            // Stop before a second independent MP4 stream (e.g. OPPO ColorOS 16 live.subVideo)
            if (box.type == "ftyp") break
            if (box.type !in KNOWN_TOP_LEVEL_VIDEO_BOXES) break
            if (box.type == "moov" || box.type == "mdat" || box.type == "moof") {
                hasMoovOrMdat = true
            }
            pos = box.endExclusive
            boxCount++
        }

        if (!hasMoovOrMdat) return null
        val videoLen = pos - startOffset
        if (videoLen <= first.size) return null

        val container = if (majorBrand == "qt  ") {
            VideoContainerType.QUICKTIME
        } else {
            VideoContainerType.MP4
        }
        return ByteSpan(startOffset, videoLen) to container
    }

    fun listTopLevelBoxes(source: ByteSource, startOffset: Long = 0L, maxEnd: Long = source.length): List<IsoBox> {
        val result = mutableListOf<IsoBox>()
        var pos = startOffset
        while (pos + 8L <= maxEnd && result.size < 256) {
            val box = readBoxHeader(source, pos, maxEnd) ?: break
            result.add(box)
            pos = box.endExclusive
        }
        return result
    }

    internal fun readUInt32BE(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFF) shl 24) or
            ((buf[offset + 1].toLong() and 0xFF) shl 16) or
            ((buf[offset + 2].toLong() and 0xFF) shl 8) or
            (buf[offset + 3].toLong() and 0xFF)
    }

    internal fun readInt64BE(buf: ByteArray, offset: Int): Long {
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (buf[offset + i].toLong() and 0xFF)
        }
        return v
    }

    internal fun isPrintableAscii(bytes: ByteArray): Boolean {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v < 0x20 || v > 0x7E) return false
        }
        return true
    }
}
