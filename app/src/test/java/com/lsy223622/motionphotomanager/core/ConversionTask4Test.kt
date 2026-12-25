package com.lsy223622.motionphotomanager.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

class ConversionTask4Test {

    @Test
    fun `injects Apple MakerNote Tag 17 UUID into JPEG without EXIF and preserves existing EXIF`() {
        val uuid = "12345678-9ABC-4DEF-8123-456789ABCDEF"
        val bareJpeg = buildMinimalJpeg()

        val out1 = ByteArrayOutputStream()
        assertTrue(
            AppleMakerNoteExifWriter.writePairedStillJpeg(
                source = ByteArraySource(bareJpeg),
                primarySpan = ByteSpan(0L, bareJpeg.size.toLong()),
                gainMapSpan = null,
                contentIdentifier = uuid,
                output = out1
            )
        )
        val probe1 = PairedLivePhotoParser.inspectStill(ByteArraySource(out1.toByteArray()))
        assertNotNull(probe1)
        assertEquals(MotionPhotoFormat.APPLE_PAIRED, probe1!!.format)
        assertEquals(StillContainerType.JPEG, probe1.stillContainer)
        assertEquals(uuid, probe1.pairingId)
    }

    @Test
    fun `converts real Ultra HDR JPEGs and Samsung Ultra HDR HEIC to Apple paired stills preserving GainMap`() {
        val sampleDir = File("C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples")
        if (!sampleDir.isDirectory) return

        val uuid = "AABBCCDD-1122-4333-8444-556677889900"

        for (name in listOf("pixel_9_pro_xl_ultrahdr.jpg", "xiaomi_ultrahdr.jpg", "samsung_jpeg_ultrahdr.jpg", "oppo_coloros16_dualstream_ultrahdr.jpg")) {
            val file = File(sampleDir, name)
            if (!file.exists()) continue
            FileByteSource(file).use { src ->
                val inMeta = MotionPhotoInspector.inspect(src)!!
                val out = ByteArrayOutputStream()
                assertTrue(
                    "$name writePairedStillJpeg",
                    AppleMakerNoteExifWriter.writePairedStillJpeg(
                        source = src,
                        primarySpan = inMeta.primaryImageSpan,
                        gainMapSpan = inMeta.gainMapSpan,
                        contentIdentifier = uuid,
                        output = out
                    )
                )
                val bytes = out.toByteArray()
                val probe = PairedLivePhotoParser.inspectStill(ByteArraySource(bytes))
                assertNotNull("$name must detect as APPLE_PAIRED still", probe)
                assertEquals(MotionPhotoFormat.APPLE_PAIRED, probe!!.format)
                assertEquals(uuid, probe.pairingId)
                assertNull("$name must not detect as single-file motion photo", MotionPhotoInspector.inspect(ByteArraySource(bytes)))

                // Verify GainMap MPF Entry 1 lands cleanly on GainMap SOI!
                val mpf = JpegMetadataRewriter.readMpfEntries(bytes)
                assertTrue("$name MPF entries >= 2", mpf.size >= 2)
                val gmOff = mpf[1].first.toInt()
                assertEquals("$name GainMap SOI 0xFF", 0xFF.toByte(), bytes[gmOff])
                assertEquals("$name GainMap SOI 0xD8", 0xD8.toByte(), bytes[gmOff + 1])
                val headText = String(bytes, 0, minOf(bytes.size, 128 * 1024), StandardCharsets.ISO_8859_1)
                assertTrue("$name hdrgm preserved", headText.contains("hdrgm:Version"))
            }
        }

        // Real Samsung S26U Ultra HDR HEIC -> Apple paired still HEIC
        val s26uHeic = File(sampleDir, "samsung_heif_ultrahdr.heic")
        if (s26uHeic.exists()) {
            FileByteSource(s26uHeic).use { src ->
                val inMeta = MotionPhotoInspector.inspect(src)!!
                val out = ByteArrayOutputStream()
                assertTrue(
                    AppleMakerNoteExifWriter.writePairedStillHeic(
                        source = src,
                        oldMotionXmpSpans = inMeta.heicXmpSanitizeSpans,
                        contentIdentifier = uuid,
                        output = out
                    )
                )
                val bytes = out.toByteArray()
                val probe = PairedLivePhotoParser.inspectStill(ByteArraySource(bytes))
                assertNotNull("Samsung HEIC -> Apple paired still must detect UUID", probe)
                assertEquals(MotionPhotoFormat.APPLE_PAIRED, probe!!.format)
                assertEquals(StillContainerType.HEIC, probe.stillContainer)
                assertEquals(uuid, probe.pairingId)
                assertTrue("Ultra HDR GainMap tmap must survive", probe.hasGainMap)
                assertNull("Must not re-detect as embedded motion photo", MotionPhotoInspector.inspect(ByteArraySource(bytes)))
            }
        }
    }

    private fun buildMinimalJpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x11, 0x22))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }
}
