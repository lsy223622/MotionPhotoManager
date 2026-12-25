package com.lsy223622.motionphotomanager.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class MotionPhotoBatch3Test {

    @Test
    fun `detects and cleanly splits Google standard HEIC Motion Photo with mpvd box`() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                  xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
                  xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                  xmlns:Container="http://ns.google.com/photos/1.0/container/"
                  xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                  hdrgm:Version="1.0"
                  GCamera:MotionPhoto="1"
                  GCamera:MotionPhotoVersion="1"
                  GCamera:MotionPhotoPresentationTimestampUs="950000">
                  <Container:Directory><rdf:Seq>
                    <rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="Primary" Item:Mime="image/heic" Item:Padding="8"/></rdf:li>
                    <rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="GainMap" Item:Mime="image/heic" Item:Length="0"/></rdf:li>
                    <rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="300" Item:Padding="0"/></rdf:li>
                  </rdf:Seq></Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val ftyp = buildBox("ftyp", "heic".toByteArray() + ByteArray(4) + "mif1heic".toByteArray())
        val meta = buildBox("meta", ByteArray(4) + "tmap".toByteArray() + ByteArray(16))
        val mdat = buildBox("mdat", ByteArray(256) { 0x1A } + xmp.toByteArray(StandardCharsets.UTF_8))
        val mp4 = buildMinimalMp4("mp42", ByteArray(256) { 0x2B })
        val mpvd = buildBox("mpvd", mp4)
        val combined = ftyp + meta + mdat + mpvd

        val metaInfo = MotionPhotoInspector.inspect(ByteArraySource(combined))
        assertNotNull("Expected Google HEIC Motion Photo to be detected", metaInfo)
        metaInfo!!
        assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, metaInfo.format)
        assertEquals(StillContainerType.HEIC, metaInfo.stillContainer)
        assertEquals(VideoContainerType.MP4, metaInfo.videoContainer)
        assertEquals(950_000L, metaInfo.presentationTimestampUs)
        assertEquals(ByteSpan((ftyp.size + meta.size + mdat.size + 8).toLong(), mp4.size.toLong()), metaInfo.videoSpan)
        assertEquals((ftyp.size + meta.size + mdat.size).toLong(), metaInfo.stillOutputLength)

        // Extract static HEIC: must strip mpvd, keep ftyp+meta+mdat at exact same offsets, preserve hdrgm & GainMap, clear MotionPhoto XMP
        val stillOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractStaticImage(ByteArraySource(combined), metaInfo, stillOut))
        val stillBytes = stillOut.toByteArray()
        assertEquals(ftyp.size + meta.size + mdat.size, stillBytes.size)
        val stillBoxes = IsoBmffScanner.listTopLevelBoxes(ByteArraySource(stillBytes))
        assertEquals(listOf("ftyp", "meta", "mdat"), stillBoxes.map { it.type })
        val stillText = String(stillBytes, StandardCharsets.ISO_8859_1)
        assertFalse(stillText.contains("GCamera:MotionPhoto"))
        assertFalse(stillText.contains("Item:Semantic=\"MotionPhoto\""))
        assertTrue(stillText.contains("hdrgm:Version=\"1.0\""))
        assertTrue(stillText.contains("Item:Semantic=\"GainMap\""))
        assertTrue(stillText.contains("tmap"))
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(stillBytes)))

        // Extract video: exact clean MP4
        val videoOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractVideo(ByteArraySource(combined), metaInfo, videoOut))
        assertArrayEquals(mp4, videoOut.toByteArray())
    }

    @Test
    fun `ignores normal static HEIC without mpvd or sefd`() {
        val ftyp = buildBox("ftyp", "heic".toByteArray() + ByteArray(4) + "mif1heic".toByteArray())
        val meta = buildBox("meta", ByteArray(20))
        val mdat = buildBox("mdat", ByteArray(128))
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(ftyp + meta + mdat)))
    }

    @Test
    fun `verifies all downloaded real HEIC samples when sample directory is present`() {
        val sampleDir = File(
            System.getenv("MOTION_PHOTO_SAMPLES_DIR")
                ?: "C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples"
        )
        if (!sampleDir.isDirectory) return

        // Apple static HEIC (paired Live Photo still, NOT single-file embedded) must return null from single-file inspector!
        val appleHeic = File(sampleDir, "apple_iphone15_photo.heic")
        if (appleHeic.exists()) {
            FileByteSource(appleHeic).use { src ->
                assertNull("Apple paired HEIC has no embedded video", MotionPhotoInspector.inspect(src))
            }
        }

        data class ExpectedHeic(
            val filename: String,
            val expectedStillOutputLen: Long,
            val expectedVideoStart: Long,
            val expectedVideoLen: Long,
            val expectHdrGainMap: Boolean
        )

        val cases = listOf(
            // Galaxy S20: ftyp(24) + mdat(2746650) + meta(2728) = 2749402; sefd starts at 2749402 containing MotionPhoto_Data MP4
            ExpectedHeic("samsung_s20_versionless.heic", 2_749_402L, 2_749_488L, 3_005_799L, false),
            // Galaxy S23U: ftyp+mdat+meta+free = 1783471; mpvd @ 1783471 (hdr 8B -> video @ 1783479, len 3555843); sefd @ 5339322
            ExpectedHeic("samsung_s23u_mpv3.heic", 1_783_471L, 1_783_479L, 3_555_843L, false),
            // Galaxy S26U Ultra HDR: ftyp+mdat+meta+free = 1232154; mpvd @ 1232154 (hdr 8B -> video @ 1232162, len 3949505); sefd @ 5181667 (with AutoPlay 605KB)
            ExpectedHeic("samsung_heif_ultrahdr.heic", 1_232_154L, 1_232_162L, 3_949_505L, true)
        )

        for (c in cases) {
            val file = File(sampleDir, c.filename)
            if (!file.exists()) continue
            FileByteSource(file).use { src ->
                val meta = MotionPhotoInspector.inspect(src)
                assertNotNull("${c.filename}: should be detected", meta)
                meta!!
                assertEquals("${c.filename}: format", MotionPhotoFormat.SAMSUNG_HEIC, meta.format)
                assertEquals("${c.filename}: stillContainer", StillContainerType.HEIC, meta.stillContainer)
                assertEquals("${c.filename}: videoContainer", VideoContainerType.MP4, meta.videoContainer)
                assertEquals("${c.filename}: stillOutputLength", c.expectedStillOutputLen, meta.stillOutputLength)
                assertEquals("${c.filename}: videoSpan", ByteSpan(c.expectedVideoStart, c.expectedVideoLen), meta.videoSpan)

                // Extract static HEIC
                val stillOut = ByteArrayOutputStream(c.expectedStillOutputLen.toInt())
                assertTrue("${c.filename}: extractStaticImage", MotionPhotoProcessor.extractStaticImage(src, meta, stillOut))
                val stillBytes = stillOut.toByteArray()
                assertEquals("${c.filename}: extracted HEIC length", c.expectedStillOutputLen.toInt(), stillBytes.size)
                val boxes = IsoBmffScanner.listTopLevelBoxes(ByteArraySource(stillBytes))
                assertFalse("${c.filename}: mpvd must be removed", boxes.any { it.type == "mpvd" })
                assertFalse("${c.filename}: sefd must be removed", boxes.any { it.type == "sefd" })
                assertTrue("${c.filename}: ftyp+meta+mdat preserved", boxes.map { it.type }.containsAll(listOf("ftyp", "meta", "mdat")))
                if (c.expectHdrGainMap) {
                    val text = String(stillBytes, StandardCharsets.ISO_8859_1)
                    assertTrue("${c.filename}: hdrgm GainMap metadata preserved", text.contains("hdrgm:GainMapMax"))
                    assertTrue("${c.filename}: tmap preserved", text.contains("tmap"))
                    assertFalse("${c.filename}: GCamera:MotionPhoto cleared", text.contains("GCamera:MotionPhoto"))
                }
                assertNull("${c.filename}: extracted still HEIC must not re-detect", MotionPhotoInspector.inspect(ByteArraySource(stillBytes)))

                // Extract clean MP4 video
                val videoOut = ByteArrayOutputStream(c.expectedVideoLen.toInt())
                assertTrue("${c.filename}: extractVideo", MotionPhotoProcessor.extractVideo(src, meta, videoOut))
                val videoBytes = videoOut.toByteArray()
                assertEquals("${c.filename}: video size", c.expectedVideoLen.toInt(), videoBytes.size)
                assertEquals("${c.filename}: video starts with ftyp", "ftyp", String(videoBytes, 4, 4, StandardCharsets.US_ASCII))
            }
        }
    }

    private fun buildBox(type: String, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(8 + payload.size)
        buf.put(type.toByteArray(StandardCharsets.US_ASCII))
        buf.put(payload)
        return buf.array()
    }

    private fun buildMinimalMp4(majorBrand: String, mdatPayload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val ftyp = ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN)
        ftyp.putInt(24)
        ftyp.put("ftyp".toByteArray(StandardCharsets.US_ASCII))
        ftyp.put(majorBrand.padEnd(4, ' ').substring(0, 4).toByteArray(StandardCharsets.US_ASCII))
        ftyp.putInt(0)
        ftyp.put("isom".toByteArray(StandardCharsets.US_ASCII))
        ftyp.put("mp42".toByteArray(StandardCharsets.US_ASCII))
        out.write(ftyp.array())
        out.write(buildBox("mdat", mdatPayload))
        out.write(buildBox("moov", buildBox("mvhd", ByteArray(0))))
        return out.toByteArray()
    }
}
