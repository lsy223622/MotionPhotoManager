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

class MotionPhotoBatch1Test {

    @Test
    fun `detects and cleanly splits Google Ultra HDR Motion Photo preserving GainMap`() {
        val gainMapJpeg = buildMinimalJpeg(
            xmp = """
                <x:xmpmeta xmlns:x="adobe:ns:meta/">
                  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                    <rdf:Description xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
                      hdrgm:Version="1.0" hdrgm:GainMapMax="2.3"/>
                  </rdf:RDF>
                </x:xmpmeta>
            """.trimIndent()
        )
        val mp4 = buildMinimalMp4(majorBrand = "isom", mdatPayload = ByteArray(128) { 0x42 })
        val primaryXmp = """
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
                  GCamera:MotionPhotoPresentationTimestampUs="1166704">
                  <Container:Directory>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item Item:Length="${gainMapJpeg.size}" Item:Mime="image/jpeg" Item:Semantic="GainMap"/>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item Item:Length="${mp4.size}" Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Padding="0"/>
                      </rdf:li>
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val primaryJpeg = buildMinimalJpeg(xmp = primaryXmp)
        val combined = primaryJpeg + gainMapJpeg + mp4

        val meta = MotionPhotoInspector.inspect(ByteArraySource(combined))
        assertNotNull("Expected Google Ultra HDR Motion Photo to be detected", meta)
        meta!!
        assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, meta.format)
        assertEquals(StillContainerType.JPEG, meta.stillContainer)
        assertEquals(VideoContainerType.MP4, meta.videoContainer)
        assertEquals(ByteSpan(0L, primaryJpeg.size.toLong()), meta.primaryImageSpan)
        assertEquals(
            ByteSpan(primaryJpeg.size.toLong(), gainMapJpeg.size.toLong()),
            meta.gainMapSpan
        )
        assertEquals(
            ByteSpan(0L, (primaryJpeg.size + gainMapJpeg.size).toLong()),
            meta.stillSpan
        )
        assertEquals(
            ByteSpan((primaryJpeg.size + gainMapJpeg.size).toLong(), mp4.size.toLong()),
            meta.videoSpan
        )
        assertEquals(1166704L, meta.presentationTimestampUs)

        // Extract static image: must keep Primary + GainMap, strip MP4, strip MotionPhoto XMP, preserve hdrgm & GainMap item
        val stillOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractStaticImage(ByteArraySource(combined), meta, stillOut))
        val stillBytes = stillOut.toByteArray()
        assertEquals(primaryJpeg.size + gainMapJpeg.size, stillBytes.size)
        // GainMap bytes at exact same offset must be untouched!
        assertArrayEquals(
            gainMapJpeg,
            stillBytes.copyOfRange(primaryJpeg.size, primaryJpeg.size + gainMapJpeg.size)
        )
        val primaryHeaderText = String(stillBytes, 0, primaryJpeg.size, StandardCharsets.ISO_8859_1)
        assertFalse(primaryHeaderText.contains("GCamera:MotionPhoto"))
        assertFalse(primaryHeaderText.contains("Item:Semantic=\"MotionPhoto\""))
        assertTrue("hdrgm:Version must stay intact", primaryHeaderText.contains("hdrgm:Version=\"1.0\""))
        assertTrue("GainMap item must stay intact", primaryHeaderText.contains("Item:Semantic=\"GainMap\""))
        // Re-inspecting extracted static image must NOT detect it as a Motion Photo!
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(stillBytes)))

        // Extract video: must be exact MP4 bytes
        val videoOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractVideo(ByteArraySource(combined), meta, videoOut))
        assertArrayEquals(mp4, videoOut.toByteArray())
    }

    @Test
    fun `detects Samsung Ultra HDR dual-stream SEF JPEG with XMP beyond 64KB and strips AutoPlay and SEF`() {
        val gainMapJpeg = buildMinimalJpeg(xmp = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><hdrgm:Version>1.0</hdrgm:Version></x:xmpmeta>")
        val autoPlayMp4 = buildMinimalMp4(majorBrand = "mp42", mdatPayload = ByteArray(200) { 0x11 })
        val mainMp4 = buildMinimalMp4(majorBrand = "mp42", mdatPayload = ByteArray(600) { 0x22 })
        val sefPrefix = buildSefBlock(0x0A33, "MotionPhoto_AutoPlay", autoPlayMp4) +
            buildSefHeaderOnly(0x0A30, "MotionPhoto_Data")
        val sefSuffix = buildSefTail(
            listOf(
                SefEntrySpec(0x0A33, "MotionPhoto_AutoPlay", 0, buildSefBlock(0x0A33, "MotionPhoto_AutoPlay", autoPlayMp4).size),
                SefEntrySpec(0x0A30, "MotionPhoto_Data", buildSefBlock(0x0A33, "MotionPhoto_AutoPlay", autoPlayMp4).size, buildSefHeaderOnly(0x0A30, "MotionPhoto_Data").size + mainMp4.size)
            ),
            totalPreTailLen = sefPrefix.size + mainMp4.size
        )

        val motionPhotoItemLen = mainMp4.size + sefSuffix.size
        val primaryXmp = """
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
                  GCamera:MotionPhotoPresentationTimestampUs="1573888">
                  <Container:Directory>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg" Item:Padding="${sefPrefix.size}"/>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="${gainMapJpeg.size}"/>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="$motionPhotoItemLen" Item:Padding="0"/>
                      </rdf:li>
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        // Push XMP past 66 KB using a large APP2 ICC/padding segment before XMP!
        val primaryJpeg = buildMinimalJpeg(xmp = primaryXmp, preXmpPaddingBytes = 68_000)
        val combined = primaryJpeg + gainMapJpeg + sefPrefix + mainMp4 + sefSuffix

        val meta = MotionPhotoInspector.inspect(ByteArraySource(combined))
        assertNotNull("Must detect Samsung JPEG even when XMP starts > 64KB", meta)
        meta!!
        assertEquals(MotionPhotoFormat.SAMSUNG_SEF_JPEG, meta.format)
        assertEquals(ByteSpan(0L, (primaryJpeg.size + gainMapJpeg.size).toLong()), meta.stillSpan)
        assertEquals(ByteSpan(primaryJpeg.size.toLong(), gainMapJpeg.size.toLong()), meta.gainMapSpan)
        // Video span must point to MAIN mp4 (not AutoPlay!), and exclude SEFT tail!
        val expectedVideoStart = (primaryJpeg.size + gainMapJpeg.size + sefPrefix.size).toLong()
        assertEquals(ByteSpan(expectedVideoStart, mainMp4.size.toLong()), meta.videoSpan)

        // Extracted still MUST exclude AutoPlay MP4 and SEF blocks, while keeping GainMap intact!
        val stillOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractStaticImage(ByteArraySource(combined), meta, stillOut))
        val stillBytes = stillOut.toByteArray()
        assertEquals(primaryJpeg.size + gainMapJpeg.size, stillBytes.size)
        assertArrayEquals(gainMapJpeg, stillBytes.copyOfRange(primaryJpeg.size, stillBytes.size))
        val stillText = String(stillBytes, 0, primaryJpeg.size, StandardCharsets.ISO_8859_1)
        assertFalse(stillText.contains("Item:Padding=\"${sefPrefix.size}\""))
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(stillBytes)))

        // Extracted video MUST be clean mainMp4 without SEFT tail!
        val videoOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractVideo(ByteArraySource(combined), meta, videoOut))
        assertArrayEquals(mainMp4, videoOut.toByteArray())
    }

    @Test
    fun `detects OPPO ColorOS 16 dual-stream Ultra HDR JPEG and extracts clean primary MP4 without subVideo or jxrs`() {
        val gainMapJpeg = buildMinimalJpeg(xmp = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>")
        val mainMp4 = buildMinimalMp4(majorBrand = "mp42", mdatPayload = ByteArray(500) { 0x33 })
        val gap = ByteArray(64) { 0x55 }
        val subMp4 = buildMinimalMp4(majorBrand = "mp42", mdatPayload = ByteArray(200) { 0x66 })
        val jxrsFooter = """[{"length":200,"name":"live.subVideo","offset":200,"version":1}]""".toByteArray() +
            byteArrayOf(0x00, 'j'.code.toByte(), 'x'.code.toByte(), 'r'.code.toByte(), 's'.code.toByte(), 0x40, 0x00, 0x00, 0x00)
        val combinedTailLen = mainMp4.size + gap.size + subMp4.size + jxrsFooter.size

        val primaryXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                  xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
                  xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                  xmlns:OpCamera="http://ns.oplus.com/photos/1.0/camera/"
                  xmlns:Container="http://ns.google.com/photos/1.0/container/"
                  xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                  hdrgm:Version="1.0"
                  GCamera:MotionPhoto="1"
                  GCamera:MotionPhotoVersion="1"
                  GCamera:MotionPhotoPresentationTimestampUs="1298732"
                  OpCamera:MotionPhotoOwner="oplus"
                  OpCamera:OLivePhotoVersion="2"
                  OpCamera:VideoLength="${mainMp4.size}">
                  <Container:Directory>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/></rdf:li>
                      <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="GainMap" Item:Length="${gainMapJpeg.size}" Item:Padding="0"/></rdf:li>
                      <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="$combinedTailLen"/></rdf:li>
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val primaryJpeg = buildMinimalJpeg(xmp = primaryXmp)
        val combined = primaryJpeg + gainMapJpeg + mainMp4 + gap + subMp4 + jxrsFooter

        val meta = MotionPhotoInspector.inspect(ByteArraySource(combined))
        assertNotNull(meta)
        meta!!
        assertEquals(MotionPhotoFormat.OPPO_OLIVE_JPEG, meta.format)
        assertEquals(ByteSpan(0L, (primaryJpeg.size + gainMapJpeg.size).toLong()), meta.stillSpan)
        assertEquals(
            ByteSpan((primaryJpeg.size + gainMapJpeg.size).toLong(), mainMp4.size.toLong()),
            meta.videoSpan
        )

        val videoOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractVideo(ByteArraySource(combined), meta, videoOut))
        assertArrayEquals(mainMp4, videoOut.toByteArray())

        val stillOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractStaticImage(ByteArraySource(combined), meta, stillOut))
        val stillText = String(stillOut.toByteArray(), 0, primaryJpeg.size, StandardCharsets.ISO_8859_1)
        assertFalse(stillText.contains("OpCamera:MotionPhotoOwner"))
        assertFalse(stillText.contains("OpCamera:VideoLength"))
        assertTrue(stillText.contains("Item:Semantic=\"GainMap\""))
    }

    @Test
    fun `ignores static Ultra HDR JPEG without embedded video`() {
        val gainMapJpeg = buildMinimalJpeg(xmp = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>")
        val primaryXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                  xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
                  xmlns:Container="http://ns.google.com/photos/1.0/container/"
                  xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                  hdrgm:Version="1.0">
                  <Container:Directory>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary"/></rdf:li>
                      <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="GainMap" Item:Length="${gainMapJpeg.size}"/></rdf:li>
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val combined = buildMinimalJpeg(xmp = primaryXmp) + gainMapJpeg
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(combined)))
    }

    @Test
    fun `verifies all downloaded real JPEG samples when sample directory is present`() {
        val sampleDir = File(
            System.getenv("MOTION_PHOTO_SAMPLES_DIR")
                ?: "C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples"
        )
        if (!sampleDir.isDirectory) return

        data class ExpectedSample(
            val filename: String,
            val format: MotionPhotoFormat,
            val videoContainer: VideoContainerType,
            val hasGainMap: Boolean,
            val expectedStillLen: Long,
            val expectedVideoStart: Long,
            val expectedVideoLen: Long
        )

        val cases = listOf(
            ExpectedSample("pixel_6_pro.jpg", MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, VideoContainerType.MP4, true, 5_316_157L, 5_316_157L, 2_535_338L),
            ExpectedSample("pixel_8a.jpg", MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, VideoContainerType.MP4, true, 3_082_135L, 3_082_135L, 2_979_340L),
            ExpectedSample("pixel_9_pro_xl_ultrahdr.jpg", MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, VideoContainerType.MP4, true, 1_754_545L, 1_754_545L, 3_022_367L),
            ExpectedSample("pixel_legacy_microvideo.jpg", MotionPhotoFormat.SAMSUNG_SEF_JPEG, VideoContainerType.MP4, false, 3_686_225L, 3_686_303L, 4_182_262L),
            ExpectedSample("samsung_oneui5.jpg", MotionPhotoFormat.SAMSUNG_SEF_JPEG, VideoContainerType.MP4, false, 2_832_779L, 2_832_871L, 4_383_963L),
            ExpectedSample("samsung_a34_mpv2.jpg", MotionPhotoFormat.SAMSUNG_SEF_JPEG, VideoContainerType.MP4, false, 3_331_250L, 3_331_388L, 4_299_219L),
            ExpectedSample("samsung_tabs9_mpv3.jpg", MotionPhotoFormat.SAMSUNG_SEF_JPEG, VideoContainerType.MP4, false, 6_270_495L, 6_270_614L, 1_386_527L),
            ExpectedSample("samsung_jpeg_ultrahdr.jpg", MotionPhotoFormat.SAMSUNG_SEF_JPEG, VideoContainerType.MP4, true, 2_185_502L, 2_689_001L, 4_153_453L),
            ExpectedSample("xiaomi_real_sample.jpg", MotionPhotoFormat.XIAOMI_MICRO_VIDEO_JPEG, VideoContainerType.QUICKTIME, false, 4_550_195L, 4_550_195L, 3_890_349L),
            ExpectedSample("xiaomi_ultrahdr.jpg", MotionPhotoFormat.XIAOMI_MOTION_PHOTO_JPEG, VideoContainerType.MP4, true, 9_541_876L, 9_541_876L, 1_008_272L),
            ExpectedSample("oppo_coloros15_ultrahdr.jpg", MotionPhotoFormat.OPPO_OLIVE_JPEG, VideoContainerType.MP4, true, 5_212_915L, 5_212_915L, 9_950_197L),
            ExpectedSample("oppo_coloros16_dualstream_ultrahdr.jpg", MotionPhotoFormat.OPPO_OLIVE_JPEG, VideoContainerType.MP4, true, 13_591_436L, 13_591_436L, 13_638_978L),
            ExpectedSample("vivo_android_v1_sdr.jpg", MotionPhotoFormat.VIVO_SINGLE_JPEG, VideoContainerType.MP4, false, 3_307_961L, 3_307_962L, 2_723_622L),
        )

        for (c in cases) {
            val file = File(sampleDir, c.filename)
            if (!file.exists()) continue
            FileByteSource(file).use { src ->
                val meta = MotionPhotoInspector.inspect(src)
                assertNotNull("${c.filename}: should be detected", meta)
                meta!!
                assertEquals("${c.filename}: format", c.format, meta.format)
                assertEquals("${c.filename}: videoContainer", c.videoContainer, meta.videoContainer)
                assertEquals("${c.filename}: hasGainMap", c.hasGainMap, meta.gainMapSpan != null)
                assertEquals("${c.filename}: stillSpan.length", c.expectedStillLen, meta.stillSpan.length)
                assertEquals("${c.filename}: videoSpan", ByteSpan(c.expectedVideoStart, c.expectedVideoLen), meta.videoSpan)

                // Verify still extraction preserves GainMap and re-inspects as null
                val stillOut = ByteArrayOutputStream(c.expectedStillLen.toInt())
                assertTrue("${c.filename}: extractStaticImage", MotionPhotoProcessor.extractStaticImage(src, meta, stillOut))
                val stillBytes = stillOut.toByteArray()
                assertEquals("${c.filename}: extracted still size", c.expectedStillLen.toInt(), stillBytes.size)
                assertEquals("${c.filename}: still ends with JPEG EOI", 0xFF.toByte(), stillBytes[stillBytes.size - 2])
                assertEquals("${c.filename}: still ends with JPEG EOI", 0xD9.toByte(), stillBytes[stillBytes.size - 1])
                if (c.hasGainMap) {
                    val gm = meta.gainMapSpan!!
                    assertEquals("${c.filename}: GainMap starts with SOI", 0xFF.toByte(), stillBytes[gm.start.toInt()])
                    assertEquals("${c.filename}: GainMap starts with SOI", 0xD8.toByte(), stillBytes[gm.start.toInt() + 1])
                    val headerText = String(stillBytes, 0, minOf(128 * 1024, meta.primaryImageSpan.length.toInt()), StandardCharsets.ISO_8859_1)
                    assertTrue("${c.filename}: GainMap XMP item preserved", headerText.contains("GainMap"))
                    assertTrue("${c.filename}: hdrgm preserved", headerText.contains("hdrgm:Version"))
                }
                assertNull("${c.filename}: extracted still must not re-detect as motion photo", MotionPhotoInspector.inspect(ByteArraySource(stillBytes)))

                // Verify video extraction starts with ftyp and matches exact length
                val videoOut = ByteArrayOutputStream(c.expectedVideoLen.toInt())
                assertTrue("${c.filename}: extractVideo", MotionPhotoProcessor.extractVideo(src, meta, videoOut))
                val videoBytes = videoOut.toByteArray()
                assertEquals("${c.filename}: extracted video size", c.expectedVideoLen.toInt(), videoBytes.size)
                assertEquals("${c.filename}: video starts with ftyp", "ftyp", String(videoBytes, 4, 4, StandardCharsets.US_ASCII))
            }
        }
    }

    // ---- Test Fixture Builders ----

    private fun buildMinimalJpeg(xmp: String? = null, preXmpPaddingBytes: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte())) // SOI
        if (preXmpPaddingBytes > 0) {
            // Split into <= 60KB APP2 segments
            var remaining = preXmpPaddingBytes
            while (remaining > 0) {
                val chunk = minOf(remaining, 60_000)
                val segLen = chunk + 2
                out.write(byteArrayOf(0xFF.toByte(), 0xE2.toByte(), (segLen shr 8).toByte(), (segLen and 0xFF).toByte()))
                out.write(ByteArray(chunk))
                remaining -= chunk
            }
        }
        if (xmp != null) {
            val payload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII) +
                xmp.toByteArray(StandardCharsets.UTF_8)
            val segLen = payload.size + 2
            out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (segLen shr 8).toByte(), (segLen and 0xFF).toByte()))
            out.write(payload)
        }
        // Minimal SOS + dummy entropy data + EOI
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x11, 0x22, 0x33))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    private fun buildMinimalMp4(majorBrand: String, mdatPayload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        // ftyp (24 bytes)
        val ftyp = ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN)
        ftyp.putInt(24)
        ftyp.put("ftyp".toByteArray(StandardCharsets.US_ASCII))
        ftyp.put(majorBrand.padEnd(4, ' ').substring(0, 4).toByteArray(StandardCharsets.US_ASCII))
        ftyp.putInt(0)
        ftyp.put("isom".toByteArray(StandardCharsets.US_ASCII))
        ftyp.put("mp42".toByteArray(StandardCharsets.US_ASCII))
        out.write(ftyp.array())
        // mdat
        val mdatHdr = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        mdatHdr.putInt(8 + mdatPayload.size)
        mdatHdr.put("mdat".toByteArray(StandardCharsets.US_ASCII))
        out.write(mdatHdr.array())
        out.write(mdatPayload)
        // minimal moov (16 bytes)
        val moov = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        moov.putInt(16)
        moov.put("moov".toByteArray(StandardCharsets.US_ASCII))
        moov.putInt(8)
        moov.put("mvhd".toByteArray(StandardCharsets.US_ASCII))
        out.write(moov.array())
        return out.toByteArray()
    }

    private fun buildSefHeaderOnly(dataType: Int, key: String): ByteArray {
        val keyBytes = key.toByteArray(StandardCharsets.UTF_8)
        return ByteBuffer.allocate(8 + keyBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0)
            .putShort(dataType.toShort())
            .putInt(keyBytes.size)
            .put(keyBytes)
            .array()
    }

    private fun buildSefBlock(dataType: Int, key: String, payload: ByteArray): ByteArray {
        return buildSefHeaderOnly(dataType, key) + payload
    }

    private data class SefEntrySpec(val dataType: Int, val key: String, val startFromBlock0: Int, val length: Int)

    private fun buildSefTail(entries: List<SefEntrySpec>, totalPreTailLen: Int): ByteArray {
        val buf = ByteBuffer.allocate(12 + entries.size * 12 + 8).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("SEFH".toByteArray(StandardCharsets.US_ASCII))
        buf.putInt(107)
        buf.putInt(entries.size)
        for (e in entries) {
            buf.putShort(0)
            buf.putShort(e.dataType.toShort())
            buf.putInt(totalPreTailLen - e.startFromBlock0)
            buf.putInt(e.length)
        }
        buf.putInt(12 + entries.size * 12)
        buf.put("SEFT".toByteArray(StandardCharsets.US_ASCII))
        return buf.array()
    }
}
