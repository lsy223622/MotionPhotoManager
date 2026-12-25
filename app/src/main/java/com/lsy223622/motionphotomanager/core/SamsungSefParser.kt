package com.lsy223622.motionphotomanager.core

import java.nio.charset.StandardCharsets

data class SefEntry(
    val dataType: Int,
    val name: String,
    val blockStart: Long,
    val blockLength: Long,
    val payloadStart: Long,
    val payloadLength: Long
)

data class SefInfo(
    val sefhOffset: Long,
    val seftOffset: Long,
    val version: Int,
    val entries: List<SefEntry>
) {
    val earliestBlockStart: Long?
        get() = entries.minOfOrNull { it.blockStart }

    fun findMotionPhotoData(): SefEntry? =
        entries.firstOrNull { it.dataType == TYPE_MOTION_PHOTO_DATA || it.name == "MotionPhoto_Data" }

    fun findAutoPlayData(): SefEntry? =
        entries.firstOrNull { it.dataType == TYPE_MOTION_PHOTO_AUTOPLAY || it.name == "MotionPhoto_AutoPlay" }

    companion object {
        const val TYPE_MOTION_PHOTO_DATA = 0x0A30
        const val TYPE_MOTION_PHOTO_VERSION = 0x0A31
        const val TYPE_MOTION_PHOTO_AUTOPLAY = 0x0A33
    }
}

object SamsungSefParser {
    private val SEFT_MAGIC = byteArrayOf('S'.code.toByte(), 'E'.code.toByte(), 'F'.code.toByte(), 'T'.code.toByte())
    private val SEFH_MAGIC = byteArrayOf('S'.code.toByte(), 'E'.code.toByte(), 'F'.code.toByte(), 'H'.code.toByte())

    /**
     * Parses Samsung Embedded File (SEF) directory ending at [endExclusive] (usually EOF or end of `sefd` box).
     */
    fun parse(source: ByteSource, endExclusive: Long = source.length): SefInfo? {
        if (endExclusive < 24L || endExclusive > source.length) return null
        val tail = source.readBytes(endExclusive - 8L, 8)
        if (tail.size < 8) return null
        if (!matchesAt(tail, 4, SEFT_MAGIC)) return null

        val sefhRelOffset = readUInt32LE(tail, 0)
        val seftOffset = endExclusive - 4L
        val sefhOffset = seftOffset - 4L - sefhRelOffset
        if (sefhOffset < 0L || sefhOffset + 12L > seftOffset - 4L) return null

        val dirLen = (seftOffset - 4L - sefhOffset).toInt()
        if (dirLen < 12 || dirLen > 64 * 1024) return null
        val dir = source.readBytes(sefhOffset, dirLen)
        if (dir.size < 12 || !matchesAt(dir, 0, SEFH_MAGIC)) return null

        val version = readUInt32LE(dir, 4).toInt()
        val count = readUInt32LE(dir, 8).toInt()
        if (count <= 0 || count > 256) return null

        val entries = mutableListOf<SefEntry>()
        var pos = 12
        for (i in 0 until count) {
            if (pos + 12 > dir.size) break
            val dataType = readUInt16LE(dir, pos + 2)
            val dataOffsetFromSefh = readUInt32LE(dir, pos + 4)
            val dataLength = readUInt32LE(dir, pos + 8)
            val blockStart = sefhOffset - dataOffsetFromSefh

            if (blockStart >= 0L && dataLength >= 8L && blockStart + dataLength <= sefhOffset) {
                val hdr = source.readBytes(blockStart, minOf(128L, dataLength).toInt())
                var name = ""
                var payloadStart = blockStart
                var payloadLen = dataLength
                if (hdr.size >= 8) {
                    val keyLen = readUInt32LE(hdr, 4).toInt()
                    if (keyLen in 1..120 && 8 + keyLen <= hdr.size && 8L + keyLen <= dataLength) {
                        name = String(hdr, 8, keyLen, StandardCharsets.UTF_8)
                        payloadStart = blockStart + 8L + keyLen
                        payloadLen = dataLength - 8L - keyLen
                    }
                }
                entries.add(
                    SefEntry(
                        dataType = dataType,
                        name = name,
                        blockStart = blockStart,
                        blockLength = dataLength,
                        payloadStart = payloadStart,
                        payloadLength = payloadLen
                    )
                )
            }
            pos += 12
        }

        return SefInfo(
            sefhOffset = sefhOffset,
            seftOffset = seftOffset,
            version = version,
            entries = entries
        )
    }

    private fun matchesAt(buf: ByteArray, offset: Int, pattern: ByteArray): Boolean {
        if (offset < 0 || offset + pattern.size > buf.size) return false
        for (i in pattern.indices) {
            if (buf[offset + i] != pattern[i]) return false
        }
        return true
    }

    private fun readUInt16LE(buf: ByteArray, offset: Int): Int {
        return (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readUInt32LE(buf: ByteArray, offset: Int): Long {
        return (buf[offset].toLong() and 0xFF) or
            ((buf[offset + 1].toLong() and 0xFF) shl 8) or
            ((buf[offset + 2].toLong() and 0xFF) shl 16) or
            ((buf[offset + 3].toLong() and 0xFF) shl 24)
    }
}
