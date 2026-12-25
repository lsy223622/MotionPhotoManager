package com.lsy223622.motionphotomanager.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class ConversionTask2Test {

    @Test
    fun `converts Huawei 40B LIVE_ JPEG with no XMP into standard Android Motion Photo 1_0`() {
        val primary = buildMinimalJpeg()
        val mp4 = buildMinimalMp4("mp42", ByteArray(256) { 0x3A })
        val trailer = "0:500".padEnd(20, ' ').toByteArray() + "LIVE_${mp4.size}".padEnd(20, ' ').toByteArray()
        val huaweiBytes = primary + mp4 + trailer

        val src = ByteArraySource(huaweiBytes)
        val inMeta = MotionPhotoInspector.inspect(src)!!
        assertEquals(MotionPhotoFormat.HUAWEI_LIVE_JPEG, inMeta.format)

        val out = ByteArrayOutputStream()
        assertTrue(
            AndroidJpegMotionPhotoWriter.write(
                stillSource = src,
                primarySpan = inMeta.primaryImageSpan,
                gainMapSpan = inMeta.gainMapSpan,
                videoSource = src,
                videoSpan = inMeta.videoSpan!!,
                videoContainer = inMeta.videoContainer,
                presentationTimestampUs = -1L, // must clamp to 0
                output = out
            )
        )
        val result = out.toByteArray()
        val outMeta = MotionPhotoInspector.inspect(ByteArraySource(result))
        assertNotNull(outMeta)
        outMeta!!
        assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, outMeta.format)
        assertEquals(0L, outMeta.presentationTimestampUs)
        assertEquals(mp4.size.toLong(), outMeta.videoSpan!!.length)

        val extractedVideo = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractVideo(ByteArraySource(result), outMeta, extractedVideo))
        assertArrayEquals(mp4, extractedVideo.toByteArray())
    }

    @Test
    fun `recomputes APP2 MPF Entry 0 size and Entry 1 GainMap offset when XMP length changes`() {
        val gainMap = buildMinimalJpeg(xmp = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><hdrgm:Version>1.0</hdrgm:Version></x:xmpmeta>""")
        val mp4 = buildMinimalMp4("mp42", ByteArray(200) { 0x55 })
        val primaryWithMpf = buildJpegWithMpf(gainMap.size)
        val srcCombined = primaryWithMpf + gainMap + mp4

        val out = ByteArrayOutputStream()
        val src = ByteArraySource(srcCombined)
        assertTrue(
            AndroidJpegMotionPhotoWriter.write(
                stillSource = src,
                primarySpan = ByteSpan(0L, primaryWithMpf.size.toLong()),
                gainMapSpan = ByteSpan(primaryWithMpf.size.toLong(), gainMap.size.toLong()),
                videoSource = src,
                videoSpan = ByteSpan((primaryWithMpf.size + gainMap.size).toLong(), mp4.size.toLong()),
                videoContainer = VideoContainerType.MP4,
                presentationTimestampUs = 123_456L,
                output = out
            )
        )
        val result = out.toByteArray()
        val outMeta = MotionPhotoInspector.inspect(ByteArraySource(result))
        assertNotNull(outMeta)
        outMeta!!
        assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, outMeta.format)
        assertNotNull("GainMap span must be detected", outMeta.gainMapSpan)
        assertEquals(123_456L, outMeta.presentationTimestampUs)

        // Verify MPF Entry 0 size & Entry 1 exact absolute offset -> GainMap SOI!
        val mpfEntries = JpegMetadataRewriter.readMpfEntries(result)
        assertEquals(2, mpfEntries.size)
        assertEquals(0L, mpfEntries[0].first)
        assertEquals(outMeta.primaryImageSpan.length, mpfEntries[0].second)
        assertEquals(outMeta.gainMapSpan!!.start, mpfEntries[1].first)
        assertEquals(gainMap.size.toLong(), mpfEntries[1].second)
        assertEquals(0xFF.toByte(), result[mpfEntries[1].first.toInt()])
        assertEquals(0xD8.toByte(), result[mpfEntries[1].first.toInt() + 1])
    }

    @Test
    fun `converts real multi-brand JPEG samples into clean Android Standard Motion Photo 1_0`() {
        val sampleDir = File("C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples")
        if (!sampleDir.isDirectory) return

        val singleFiles = listOf(
            "pixel_legacy_microvideo.jpg" to false,
            "samsung_jpeg_ultrahdr.jpg" to true,
            "oppo_coloros16_dualstream_ultrahdr.jpg" to true,
            "vivo_android_v1_sdr.jpg" to false,
            "xiaomi_real_sample.jpg" to false
        )

        for ((name, expectGainMap) in singleFiles) {
            val file = File(sampleDir, name)
            if (!file.exists()) continue
            FileByteSource(file).use { src ->
                val inMeta = MotionPhotoInspector.inspect(src)!!
                val out = ByteArrayOutputStream()
                assertTrue(
                    "$name write failed",
                    AndroidJpegMotionPhotoWriter.write(
                        stillSource = src,
                        primarySpan = inMeta.primaryImageSpan,
                        gainMapSpan = inMeta.gainMapSpan,
                        videoSource = src,
                        videoSpan = inMeta.videoSpan!!,
                        videoContainer = inMeta.videoContainer,
                        presentationTimestampUs = inMeta.presentationTimestampUs,
                        output = out
                    )
                )
                val converted = out.toByteArray()
                val outMeta = MotionPhotoInspector.inspect(ByteArraySource(converted))
                assertNotNull("$name converted must re-detect", outMeta)
                outMeta!!
                assertEquals("$name format", MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, outMeta.format)
                assertEquals("$name hasGainMap", expectGainMap, outMeta.hasGainMap)
                assertTrue("$name PTS >= 0", (outMeta.presentationTimestampUs ?: -1L) >= 0L)
                // Verify clean video goes all the way to EOF (zero SEF/jxrs/subVideo/uuid tail)
                assertEquals("$name video reaches EOF", converted.size.toLong(), outMeta.videoSpan!!.endExclusive)

                if (expectGainMap) {
                    val mpfEntries = JpegMetadataRewriter.readMpfEntries(converted)
                    assertTrue("$name MPF must have >= 2 entries", mpfEntries.size >= 2)
                    assertEquals("$name MPF Entry 0 size", outMeta.primaryImageSpan.length, mpfEntries[0].second)
                    assertEquals("$name MPF Entry 1 offset", outMeta.gainMapSpan!!.start, mpfEntries[1].first)
                    assertEquals("$name MPF Entry 1 size", outMeta.gainMapSpan!!.length, mpfEntries[1].second)
                }
            }
        }

        // Also test vivo dual-file pair -> single-file Android Standard JPEG
        val vivoJpg = File(sampleDir, "vivo_dualfile_IMG_SAMPLE.jpg")
        val vivoMp4 = File(sampleDir, "vivo_dualfile_IMG_SAMPLE.mp4")
        if (vivoJpg.exists() && vivoMp4.exists()) {
            FileByteSource(vivoJpg).use { jSrc ->
                FileByteSource(vivoMp4).use { vSrc ->
                    val sp = PairedLivePhotoParser.inspectStill(jSrc)!!
                    val vp = PairedLivePhotoParser.inspectVideo(vSrc)!!
                    val out = ByteArrayOutputStream()
                    assertTrue(
                        AndroidJpegMotionPhotoWriter.write(
                            stillSource = jSrc,
                            primarySpan = ByteSpan(0L, sp.cleanLength),
                            gainMapSpan = null,
                            videoSource = vSrc,
                            videoSpan = ByteSpan(0L, vp.cleanLength),
                            videoContainer = vp.videoContainer,
                            presentationTimestampUs = 0L,
                            output = out
                        )
                    )
                    val converted = out.toByteArray()
                    val outMeta = MotionPhotoInspector.inspect(ByteArraySource(converted))
                    assertNotNull(outMeta)
                    assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, outMeta!!.format)
                    assertEquals(vp.cleanLength, outMeta.videoSpan!!.length)
                }
            }
        }
    }

    private fun buildMinimalJpeg(xmp: String? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        if (xmp != null) {
            val payload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + xmp.toByteArray()
            val len = payload.size + 2
            out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte()))
            out.write(payload)
        }
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x11, 0x22))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    private fun buildJpegWithMpf(gainMapSize: Int): ByteArray {
        // Minimal Big-Endian MPF payload: "MPF\0" + TIFF header (8) + IFD (2+12+4=18) + 2 MP Entries (32) = 62 bytes
        val mpf = ByteBuffer.allocate(62).order(ByteOrder.BIG_ENDIAN).apply {
            put("MPF\u0000".toByteArray(StandardCharsets.US_ASCII))
            put("MM".toByteArray(StandardCharsets.US_ASCII))
            putShort(42)
            putInt(8) // IFD offset from TIFF base
            putShort(1) // 1 entry
            putShort(0xB002.toShort()) // MPEntry
            putShort(7) // UNDEFINED
            putInt(32) // 2 x 16 bytes
            putInt(26) // entry data offset from TIFF base (8 + 2 + 12 + 4 = 26)
            putInt(0)  // next IFD
            // Entry 0 (Primary)
            putInt(0x00030000)
            putInt(0) // placeholder
            putInt(0)
            putInt(0)
            // Entry 1 (GainMap)
            putInt(0)
            putInt(gainMapSize)
            putInt(0) // placeholder
            putInt(0)
        }.array()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        val len = mpf.size + 2
        out.write(byteArrayOf(0xFF.toByte(), 0xE2.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte()))
        out.write(mpf)
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x11, 0x22))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    private fun buildMinimalMp4(majorBrand: String, mdatPayload: ByteArray): ByteArray {
        val ftyp = IsoBmffVideoCleaner.buildBox("ftyp", (majorBrand + "\u0000\u0000\u0000\u0000isommp42").toByteArray(StandardCharsets.US_ASCII))
        val mdat = IsoBmffVideoCleaner.buildBox("mdat", mdatPayload)
        val moov = IsoBmffVideoCleaner.buildBox("moov", IsoBmffVideoCleaner.buildBox("mvhd", ByteArray(24)))
        return ftyp + mdat + moov
    }
}
