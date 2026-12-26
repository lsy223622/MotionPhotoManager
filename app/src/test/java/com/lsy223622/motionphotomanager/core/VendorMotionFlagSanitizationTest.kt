package com.lsy223622.motionphotomanager.core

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

class VendorMotionFlagSanitizationTest {

    @Test
    fun `structurally clears Xiaomi 0x8897 across BYTE SHORT LONG types both endiannesses and non-1 values`() {
        val cases = listOf(
            Triple(true, 1, 1),   // BE BYTE = 1
            Triple(true, 3, 2),   // BE SHORT = 2
            Triple(true, 4, 3),   // BE LONG = 3
            Triple(false, 1, 1),  // LE BYTE = 1
            Triple(false, 3, 2),  // LE SHORT = 2
            Triple(false, 4, 7)   // LE LONG = 7
        )

        for ((be, tiffType, value) in cases) {
            for (inExifIfd in listOf(false, true)) {
                val mp4 = buildMinimalMp4()
                val jpeg = buildJpegWithXiaomi0x8897(
                    bigEndian = be,
                    tiffType = tiffType,
                    value = value,
                    inExifSubIfd = inExifIfd,
                    mp4Length = mp4.size
                )
                val full = jpeg + mp4
                val src = ByteArraySource(full)
                val meta = MotionPhotoInspector.inspect(src)
                assertNotNull("Case be=$be type=$tiffType val=$value sub=$inExifIfd must inspect", meta)
                assertEquals(MotionPhotoFormat.XIAOMI_MOTION_PHOTO_JPEG, meta!!.format)
                assertTrue(JpegStructureScanner.hasXiaomiMotionFlag0x8897(src))

                // 1. Static still extraction must clear 0x8897 while keeping length exact & TIFF valid
                val stillOut = ByteArrayOutputStream()
                assertTrue(MotionPhotoProcessor.extractStaticImage(src, meta, stillOut))
                val stillBytes = stillOut.toByteArray()
                assertEquals("In-place sanitization must preserve exact JPEG length", jpeg.size, stillBytes.size)
                assertFalse(
                    "Extracted still must have 0x8897 zeroed (be=$be type=$tiffType val=$value sub=$inExifIfd)",
                    JpegStructureScanner.hasXiaomiMotionFlag0x8897(ByteArraySource(stillBytes))
                )
                assertNull(MotionPhotoInspector.inspect(ByteArraySource(stillBytes)))
                assertNotNull("EXIF TIFF must remain structurally readable", JpegMetadataRewriter.extractExifTiff(ByteArraySource(stillBytes)))

                // 2. Android Standard writer must also clear 0x8897
                val androidOut = ByteArrayOutputStream()
                assertTrue(
                    AndroidJpegMotionPhotoWriter.write(
                        stillSource = src,
                        primarySpan = meta.primaryImageSpan,
                        gainMapSpan = null,
                        videoSource = src,
                        videoSpan = meta.videoSpan!!,
                        videoContainer = VideoContainerType.MP4,
                        presentationTimestampUs = 0L,
                        output = androidOut
                    )
                )
                val androidBytes = androidOut.toByteArray()
                assertFalse(JpegStructureScanner.hasXiaomiMotionFlag0x8897(ByteArraySource(androidBytes)))
                assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, MotionPhotoInspector.inspect(ByteArraySource(androidBytes))!!.format)

                // 3. Apple Live Photo writer must also drop 0x8897
                val appleOut = ByteArrayOutputStream()
                assertTrue(
                    AppleMakerNoteExifWriter.writePairedStillJpeg(
                        source = src,
                        primarySpan = meta.primaryImageSpan,
                        gainMapSpan = null,
                        contentIdentifier = "11111111-2222-3333-4444-555555555555",
                        output = appleOut
                    )
                )
                assertFalse(JpegStructureScanner.hasXiaomiMotionFlag0x8897(ByteArraySource(appleOut.toByteArray())))
            }
        }
    }

    @Test
    fun `sanitizes OPPO ColorOS UserComment oplus flag while preserving surrounding user comments`() {
        val soleComment = "ASCII\u0000\u0000\u0000oplus_8601477120".toByteArray(StandardCharsets.ISO_8859_1)
        assertNull(
            "Sole oplus flag UserComment should be dropped on EXIF rebuild",
            JpegMetadataRewriter.sanitizeOplusUserCommentForRebuild(soleComment)
        )

        val mixedComment = "ASCII\u0000\u0000\u0000vacation oplus_11534368 photo".toByteArray(StandardCharsets.ISO_8859_1)
        val rebuiltMixed = JpegMetadataRewriter.sanitizeOplusUserCommentForRebuild(mixedComment)
        assertNotNull(rebuiltMixed)
        val mixedText = String(rebuiltMixed!!, 8, rebuiltMixed.size - 8, StandardCharsets.ISO_8859_1)
        assertFalse(mixedText.contains("oplus_"))
        assertTrue(mixedText.contains("vacation") && mixedText.contains("photo"))
    }

    @Test
    fun `sanitizes real OPPO ColorOS 15 and 16 samples across static extraction and conversions`() {
        val sampleDir = File("C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples")
        if (!sampleDir.isDirectory) return

        val oplusRegex = Regex("""(?i)oplus_\d+""")
        for (name in listOf("oppo_coloros15_ultrahdr.jpg", "oppo_coloros16_dualstream_ultrahdr.jpg")) {
            val file = File(sampleDir, name)
            if (!file.exists()) continue

            FileByteSource(file).use { src ->
                // Confirm source actually contains oplus_<digits> before sanitization
                val origExif = JpegMetadataRewriter.extractExifTiff(src)!!
                assertTrue("$name source must contain oplus_<digits>", oplusRegex.containsMatchIn(String(origExif, StandardCharsets.ISO_8859_1)))

                val meta = MotionPhotoInspector.inspect(src)!!
                assertEquals(MotionPhotoFormat.OPPO_OLIVE_JPEG, meta.format)
                assertTrue(meta.hasGainMap)

                // 1. Static still extraction
                val stillOut = ByteArrayOutputStream()
                assertTrue(MotionPhotoProcessor.extractStaticImage(src, meta, stillOut))
                val stillBytes = stillOut.toByteArray()
                val stillSrc = ByteArraySource(stillBytes)
                assertNull("$name extracted still must not re-detect", MotionPhotoInspector.inspect(stillSrc))
                val stillExif = JpegMetadataRewriter.extractExifTiff(stillSrc)!!
                assertFalse(
                    "$name extracted still EXIF must NOT retain oplus_<digits>",
                    oplusRegex.containsMatchIn(String(stillExif, StandardCharsets.ISO_8859_1))
                )
                val stillHeadAscii = String(stillBytes, 0, minOf(stillBytes.size, 64 * 1024), StandardCharsets.ISO_8859_1)
                assertFalse("$name extracted still must not contain OpCamera:VideoLength", stillHeadAscii.contains("OpCamera:VideoLength"))
                assertFalse("$name extracted still must not contain OLivePhotoVersion", stillHeadAscii.contains("OLivePhotoVersion"))
                assertTrue("$name extracted still must preserve hdrgm GainMap metadata", stillHeadAscii.contains("hdrgm:Version"))

                // 2. Android Standard conversion
                val androidOut = ByteArrayOutputStream()
                assertTrue(
                    AndroidJpegMotionPhotoWriter.write(
                        stillSource = src,
                        primarySpan = meta.primaryImageSpan,
                        gainMapSpan = meta.gainMapSpan,
                        videoSource = src,
                        videoSpan = meta.videoSpan!!,
                        videoContainer = meta.videoContainer,
                        presentationTimestampUs = meta.presentationTimestampUs,
                        output = androidOut
                    )
                )
                val androidExif = JpegMetadataRewriter.extractExifTiff(ByteArraySource(androidOut.toByteArray()))!!
                assertFalse(
                    "$name Android Standard EXIF must NOT retain oplus_<digits>",
                    oplusRegex.containsMatchIn(String(androidExif, StandardCharsets.ISO_8859_1))
                )

                // 3. Apple Live Photo conversion
                val appleOut = ByteArrayOutputStream()
                assertTrue(
                    AppleMakerNoteExifWriter.writePairedStillJpeg(
                        source = src,
                        primarySpan = meta.primaryImageSpan,
                        gainMapSpan = meta.gainMapSpan,
                        contentIdentifier = "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE",
                        output = appleOut
                    )
                )
                val appleExif = JpegMetadataRewriter.extractExifTiff(ByteArraySource(appleOut.toByteArray()))!!
                assertFalse(
                    "$name Apple Live Photo EXIF must NOT retain oplus_<digits>",
                    oplusRegex.containsMatchIn(String(appleExif, StandardCharsets.ISO_8859_1))
                )
            }
        }
    }

    @Test
    fun `neutralizes Apple MakerNote Tag 17 on static extraction for both synthetic JPEG and real iPhone 15 HEIC`() {
        // 1. Synthetic Apple Live Photo JPEG
        val uuid = "A1B2C3D4-E5F6-4789-ABCD-0123456789EF"
        val appleJpg = buildApplePairedJpeg(uuid)
        val jpgSrc = ByteArraySource(appleJpg)
        val jpgProbe = PairedLivePhotoParser.inspectStill(jpgSrc)!!
        assertEquals(uuid, jpgProbe.pairingId)

        val jpgStillOut = ByteArrayOutputStream()
        assertTrue(PairedLivePhotoParser.extractCleanStill(jpgSrc, jpgProbe, jpgStillOut))
        val cleanJpg = jpgStillOut.toByteArray()
        assertEquals("Apple JPEG static extract must keep exact length", appleJpg.size, cleanJpg.size)
        assertNull(
            "Apple JPEG static extract must NOT re-pair as APPLE_PAIRED",
            PairedLivePhotoParser.inspectStill(ByteArraySource(cleanJpg))
        )

        // 2. Real Apple iPhone 15 Live Photo HEIC
        val sampleFile = File("C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples\\apple_iphone15_photo.heic")
        if (!sampleFile.exists()) return
        FileByteSource(sampleFile).use { heicSrc ->
            val heicProbe = PairedLivePhotoParser.inspectStill(heicSrc)!!
            assertEquals(MotionPhotoFormat.APPLE_PAIRED, heicProbe.format)
            assertTrue(heicProbe.hasGainMap)

            val heicStillOut = ByteArrayOutputStream()
            assertTrue(PairedLivePhotoParser.extractCleanStill(heicSrc, heicProbe, heicStillOut))
            val cleanHeic = heicStillOut.toByteArray()
            assertEquals("Apple HEIC static extract must keep exact file length", sampleFile.length(), cleanHeic.size.toLong())
            assertNull(
                "Apple HEIC static extract must NOT re-pair with .mov as APPLE_PAIRED",
                PairedLivePhotoParser.inspectStill(ByteArraySource(cleanHeic))
            )
            // Verify EXIF & HDRGainMap remain intact
            val exifAfter = HeicMetadataRewriter.readPrimaryExifItem(ByteArraySource(cleanHeic))
            assertNotNull("EXIF must remain readable", exifAfter)
            assertTrue(String(cleanHeic, 0, minOf(cleanHeic.size, 128 * 1024), StandardCharsets.ISO_8859_1).contains("HDRGainMap"))
        }
    }

    private fun buildJpegWithXiaomi0x8897(
        bigEndian: Boolean,
        tiffType: Int,
        value: Int,
        inExifSubIfd: Boolean,
        mp4Length: Int
    ): ByteArray {
        val order = if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        val tiffSize = if (inExifSubIfd) 8 + 18 + 18 else 8 + 18
        val tiff = ByteBuffer.allocate(tiffSize).order(order).apply {
            put(if (bigEndian) "MM".toByteArray() else "II".toByteArray())
            putShort(42)
            putInt(8)
            if (inExifSubIfd) {
                putShort(1)
                putShort(0x8769.toShort())
                putShort(4)
                putInt(1)
                putInt(26)
                putInt(0)
                putShort(1)
                putShort(0x8897.toShort())
                putShort(tiffType.toShort())
                putInt(1)
                putScalarValue(this, tiffType, value, bigEndian)
                putInt(0)
            } else {
                putShort(1)
                putShort(0x8897.toShort())
                putShort(tiffType.toShort())
                putInt(1)
                putScalarValue(this, tiffType, value, bigEndian)
                putInt(0)
            }
        }.array()

        val xmp = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:Item="http://ns.google.com/photos/1.0/container/item/" GCamera:MotionPhoto="1" GCamera:MotionPhotoVersion="1"><Container:Directory><rdf:Seq><rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/></rdf:li><rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="$mp4Length"/></rdf:li></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"""

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        val exifPayload = "Exif\u0000\u0000".toByteArray() + tiff
        val exifLen = exifPayload.size + 2
        out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (exifLen shr 8).toByte(), (exifLen and 0xFF).toByte()))
        out.write(exifPayload)
        val xmpPayload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + xmp.toByteArray()
        val xmpLen = xmpPayload.size + 2
        out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (xmpLen shr 8).toByte(), (xmpLen and 0xFF).toByte()))
        out.write(xmpPayload)
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x11, 0x22))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    private fun putScalarValue(buf: ByteBuffer, tiffType: Int, value: Int, bigEndian: Boolean) {
        when (tiffType) {
            1 -> { // BYTE (left-aligned in 4B value field)
                buf.put(value.toByte())
                buf.put(0)
                buf.put(0)
                buf.put(0)
            }
            3 -> { // SHORT (left-aligned in 4B value field)
                buf.putShort(value.toShort())
                buf.putShort(0)
            }
            else -> { // LONG / SLONG
                buf.putInt(value)
            }
        }
    }

    private fun buildMinimalMp4(): ByteArray {
        val ftyp = IsoBmffVideoCleaner.buildBox("ftyp", "mp42\u0000\u0000\u0000\u0000isommp42".toByteArray(StandardCharsets.US_ASCII))
        val mdat = IsoBmffVideoCleaner.buildBox("mdat", ByteArray(16) { 0x22 })
        val moov = IsoBmffVideoCleaner.buildBox("moov", IsoBmffVideoCleaner.buildBox("mvhd", ByteArray(8)))
        return ftyp + mdat + moov // 24 + 24 + 16 = 64 bytes
    }

    private fun buildApplePairedJpeg(uuid: String): ByteArray {
        val mn = AppleMakerNoteExifWriter.buildAppleMakerNote(uuid)
        val tiff = AppleMakerNoteExifWriter.injectMakerNoteIntoExifTiff(null, uuid)
        assertTrue(mn.isNotEmpty())
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        val exifPayload = "Exif\u0000\u0000".toByteArray() + tiff
        val exifLen = exifPayload.size + 2
        out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (exifLen shr 8).toByte(), (exifLen and 0xFF).toByte()))
        out.write(exifPayload)
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x11, 0x22))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }
}
