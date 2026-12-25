package com.lsy223622.motionphotomanager.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class ConversionTask1Test {

    @Test
    fun `strips trailing uuid boxes after moov and mdat while preserving pre-mdat uuid`() {
        val ftyp = box("ftyp", "mp42\u0000\u0000\u0000\u0000isommp42".toByteArray(StandardCharsets.US_ASCII))
        val preUuid = box("uuid", ByteArray(24) { 0x01 })
        val mdat = box("mdat", ByteArray(100) { 0x02 })
        val mvhd = buildMvhdV0(timescale = 1000, duration = 2500)
        val moov = box("moov", mvhd)
        val postUuid1 = box("uuid", ByteArray(64) { 0x03 })
        val postUuid2 = box("uuid", ByteArray(32) { 0x04 })

        val mp4 = ftyp + preUuid + mdat + moov + postUuid1 + postUuid2
        val src = ByteArraySource(mp4)
        val trimmed = IsoBmffVideoCleaner.trimTrailingVendorUuid(src, ByteSpan(0L, mp4.size.toLong()))

        val expectedLen = (ftyp.size + preUuid.size + mdat.size + moov.size).toLong()
        assertEquals(ByteSpan(0L, expectedLen), trimmed)

        val timing = IsoBmffVideoCleaner.readMovieTiming(src, trimmed)
        assertNotNull(timing)
        assertEquals(1000L, timing!!.timescale)
        assertEquals(2500L, timing.duration)
        assertEquals(2_500_000L, timing.durationUs)
    }

    @Test
    fun `reads mvhd v1 64-bit duration and strips real vivo trailing uuid boxes`() {
        val ftyp = box("ftyp", "mp42\u0000\u0000\u0000\u0000mp42".toByteArray(StandardCharsets.US_ASCII))
        val mvhdV1 = ByteBuffer.allocate(40).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(40)
            put("mvhd".toByteArray(StandardCharsets.US_ASCII))
            put(1) // version 1
            put(ByteArray(3)) // flags
            putLong(0L) // creation
            putLong(0L) // modification
            putInt(600) // timescale
            putLong(1800L) // duration (3.0s)
        }.array()
        val moov = box("moov", mvhdV1)
        val mdat = box("mdat", ByteArray(32))
        val combined = ftyp + moov + mdat
        val timing = IsoBmffVideoCleaner.readMovieTiming(ByteArraySource(combined), ByteSpan(0L, combined.size.toLong()))
        assertNotNull(timing)
        assertEquals(600L, timing!!.timescale)
        assertEquals(1800L, timing.duration)
        assertEquals(3_000_000L, timing.durationUs)

        // Real vivo S60 sample: 2,723,622 B video includes 517,002 B + 2,208 B trailing uuid boxes
        val sampleDir = File("C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples")
        val vivoFile = File(sampleDir, "vivo_android_v1_sdr.jpg")
        if (vivoFile.exists()) {
            FileByteSource(vivoFile).use { src ->
                val meta = MotionPhotoInspector.inspect(src)!!
                val trimmed = IsoBmffVideoCleaner.trimTrailingVendorUuid(src, meta.videoSpan!!)
                assertEquals(meta.videoSpan!!.start, trimmed.start)
                assertEquals(2_723_622L - 517_002L - 2_208L, trimmed.length)
                val vivoTiming = IsoBmffVideoCleaner.readMovieTiming(src, trimmed)
                assertNotNull(vivoTiming)
                assertEquals(true, vivoTiming!!.durationUs > 2_000_000L)
            }
        }
    }

    private fun box(type: String, payload: ByteArray): ByteArray = IsoBmffVideoCleaner.buildBox(type, payload)

    private fun buildMvhdV0(timescale: Int, duration: Int): ByteArray {
        val buf = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(32)
        buf.put("mvhd".toByteArray(StandardCharsets.US_ASCII))
        buf.putInt(0) // version 0 + flags
        buf.putInt(0) // creation
        buf.putInt(0) // modification
        buf.putInt(timescale)
        buf.putInt(duration)
        buf.putInt(0) // filler
        return buf.array()
    }
}
