package com.lsy223622.motionphotomanager.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class MotionPhotoBatch4Test {

    @Test
    fun `detects and cleanly strips vivo dual-file JPEG and MP4 pairing trailer`() {
        val jpeg = buildMinimalJpeg()
        val mp4 = buildMinimalMp4("isom", ByteArray(256) { 0x33 })
        val liveId = "17913510182383438e8b00000000"
        val vivoMagic = byteArrayOf(
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0x1B, 0x2A, 0x39, 0x48, 0x57, 0x66, 0x75,
            0x84.toByte(), 0x93.toByte(), 0xA2.toByte(), 0xB3.toByte()
        )
        val trailer = """vivo{"com.android.camera.takenmodel":"vivo X100 Ultra","com.android.camera.livephoto":"$liveId","version":2104}"""
            .toByteArray(StandardCharsets.UTF_8) + vivoMagic

        val pairedJpg = jpeg + trailer
        val pairedMp4 = mp4 + trailer

        val stillProbe = PairedLivePhotoParser.inspectStill(ByteArraySource(pairedJpg))
        assertNotNull(stillProbe)
        stillProbe!!
        assertEquals(MotionPhotoFormat.VIVO_PAIRED, stillProbe.format)
        assertEquals(StillContainerType.JPEG, stillProbe.stillContainer)
        assertEquals(liveId, stillProbe.pairingId)
        assertEquals(jpeg.size.toLong(), stillProbe.cleanLength)

        val videoProbe = PairedLivePhotoParser.inspectVideo(ByteArraySource(pairedMp4))
        assertNotNull(videoProbe)
        videoProbe!!
        assertEquals(MotionPhotoFormat.VIVO_PAIRED, videoProbe.format)
        assertEquals(VideoContainerType.MP4, videoProbe.videoContainer)
        assertEquals(liveId, videoProbe.pairingId)
        assertEquals(mp4.size.toLong(), videoProbe.cleanLength)

        // Extracting clean static JPEG & clean MP4 must strip the vivo footer cleanly
        val cleanStill = ByteArrayOutputStream()
        assertTrue(PairedLivePhotoParser.extractCleanStill(ByteArraySource(pairedJpg), stillProbe, cleanStill))
        assertArrayEquals(jpeg, cleanStill.toByteArray())
        assertNull(PairedLivePhotoParser.inspectStill(ByteArraySource(cleanStill.toByteArray())))

        val cleanVideo = ByteArrayOutputStream()
        assertTrue(PairedLivePhotoParser.extractCleanVideo(ByteArraySource(pairedMp4), videoProbe, cleanVideo))
        assertArrayEquals(mp4, cleanVideo.toByteArray())
        assertNull(PairedLivePhotoParser.inspectVideo(ByteArraySource(cleanVideo.toByteArray())))
    }

    @Test
    fun `detects Apple Live Photo pairing UUID from synthetic JPEG MakerNote and MOV keys ilst`() {
        val uuid = "A1B2C3D4-E5F6-4789-ABCD-0123456789EF"
        val appleMakerNote = buildAppleMakerNoteWithContentId(uuid)
        val jpeg = buildMinimalJpeg(rawApp1ExifPayload = buildExifWithMakerNote(appleMakerNote))
        val mov = buildMinimalAppleLiveMov(uuid)

        val stillProbe = PairedLivePhotoParser.inspectStill(ByteArraySource(jpeg))
        assertNotNull("Expected Apple JPEG ContentIdentifier to be detected", stillProbe)
        stillProbe!!
        assertEquals(MotionPhotoFormat.APPLE_PAIRED, stillProbe.format)
        assertEquals(StillContainerType.JPEG, stillProbe.stillContainer)
        assertEquals(uuid, stillProbe.pairingId)

        val videoProbe = PairedLivePhotoParser.inspectVideo(ByteArraySource(mov))
        assertNotNull("Expected Apple MOV ContentIdentifier to be detected", videoProbe)
        videoProbe!!
        assertEquals(MotionPhotoFormat.APPLE_PAIRED, videoProbe.format)
        assertEquals(VideoContainerType.QUICKTIME, videoProbe.videoContainer)
        assertEquals(uuid, videoProbe.pairingId)
    }

    @Test
    fun `verifies real downloaded vivo dual-file and Apple iPhone 15 Live Photo pairs when present`() {
        val sampleDir = File(
            System.getenv("MOTION_PHOTO_SAMPLES_DIR")
                ?: "C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples"
        )
        if (!sampleDir.isDirectory) return

        // 1. vivo X100 Ultra dual-file pair
        val vivoJpg = File(sampleDir, "vivo_dualfile_IMG_SAMPLE.jpg")
        val vivoMp4 = File(sampleDir, "vivo_dualfile_IMG_SAMPLE.mp4")
        if (vivoJpg.exists() && vivoMp4.exists()) {
            val sp = FileByteSource(vivoJpg).use { PairedLivePhotoParser.inspectStill(it) }
            val vp = FileByteSource(vivoMp4).use { PairedLivePhotoParser.inspectVideo(it) }
            assertNotNull("vivo dual-file JPG must be detected", sp)
            assertNotNull("vivo dual-file MP4 must be detected", vp)
            assertEquals(MotionPhotoFormat.VIVO_PAIRED, sp!!.format)
            assertEquals(MotionPhotoFormat.VIVO_PAIRED, vp!!.format)
            assertEquals("17913510182383438e8b00000000", sp.pairingId)
            assertEquals(sp.pairingId, vp.pairingId)
            assertEquals(109_888L, sp.cleanLength)
            assertEquals(947_200L, vp.cleanLength)
        }

        // 2. Apple iPhone 15 Live Photo HEIC + MOV pair
        val appleHeic = File(sampleDir, "apple_iphone15_photo.heic")
        val appleMov = File(sampleDir, "apple_iphone15_video.mov")
        if (appleHeic.exists() && appleMov.exists()) {
            val sp = FileByteSource(appleHeic).use { PairedLivePhotoParser.inspectStill(it) }
            val vp = FileByteSource(appleMov).use { PairedLivePhotoParser.inspectVideo(it) }
            assertNotNull("Apple iPhone 15 HEIC must be detected", sp)
            assertNotNull("Apple iPhone 15 MOV must be detected", vp)
            assertEquals(MotionPhotoFormat.APPLE_PAIRED, sp!!.format)
            assertEquals(StillContainerType.HEIC, sp.stillContainer)
            assertTrue("Apple iPhone 15 HEIC has HDRGainMap", sp.hasGainMap)
            assertEquals(MotionPhotoFormat.APPLE_PAIRED, vp!!.format)
            assertEquals(VideoContainerType.QUICKTIME, vp.videoContainer)
            assertEquals("7EF4936E-3840-45DC-BA67-70154919699F", sp.pairingId)
            assertEquals(sp.pairingId, vp.pairingId)
        }
    }

    private fun buildMinimalJpeg(rawApp1ExifPayload: ByteArray? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        if (rawApp1ExifPayload != null) {
            val payload = "Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII) + rawApp1ExifPayload
            val segLen = payload.size + 2
            out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (segLen shr 8).toByte(), (segLen and 0xFF).toByte()))
            out.write(payload)
        }
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x11, 0x22, 0x33))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    private fun buildAppleMakerNoteWithContentId(uuid: String): ByteArray {
        // Apple iOS\0 (10) + 0x0001 (2) + MM (2) + count=1 (2) + 1 entry (12) = 28 bytes header, then uuid\0
        val uuidBytes = (uuid + "\u0000").toByteArray(StandardCharsets.US_ASCII)
        val buf = ByteBuffer.allocate(28 + uuidBytes.size).order(ByteOrder.BIG_ENDIAN)
        buf.put("Apple iOS\u0000".toByteArray(StandardCharsets.US_ASCII))
        buf.putShort(1)
        buf.put("MM".toByteArray(StandardCharsets.US_ASCII))
        buf.putShort(1) // 1 entry
        buf.putShort(17) // Tag 17 = ContentIdentifier
        buf.putShort(2)  // ASCII
        buf.putInt(uuidBytes.size)
        buf.putInt(28)   // offset from "Apple iOS\0"
        buf.put(uuidBytes)
        return buf.array()
    }

    private fun buildExifWithMakerNote(makerNote: ByteArray): ByteArray {
        // Minimal Big-Endian TIFF with IFD0 -> ExifIFD -> MakerNote(0x927C)
        // Header (8) + IFD0 (2 + 12 + 4 = 18) + ExifIFD (2 + 12 + 4 = 18) = 44 bytes, then makerNote
        val buf = ByteBuffer.allocate(44 + makerNote.size).order(ByteOrder.BIG_ENDIAN)
        buf.put("MM".toByteArray(StandardCharsets.US_ASCII))
        buf.putShort(42)
        buf.putInt(8)
        // IFD0 at 8
        buf.putShort(1)
        buf.putShort(0x8769.toShort())
        buf.putShort(4)
        buf.putInt(1)
        buf.putInt(26) // ExifIFD offset
        buf.putInt(0)
        // ExifIFD at 26
        buf.putShort(1)
        buf.putShort(0x927C.toShort())
        buf.putShort(7)
        buf.putInt(makerNote.size)
        buf.putInt(44)
        buf.putInt(0)
        buf.put(makerNote)
        return buf.array()
    }

    private fun buildMinimalAppleLiveMov(uuid: String): ByteArray {
        fun box(type: String, payload: ByteArray): ByteArray {
            val b = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
            b.putInt(8 + payload.size)
            b.put(type.toByteArray(StandardCharsets.US_ASCII))
            b.put(payload)
            return b.array()
        }
        val keyName = "com.apple.quicktime.content.identifier".toByteArray(StandardCharsets.US_ASCII)
        val keyEntry = ByteBuffer.allocate(8 + keyName.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(8 + keyName.size)
            .put("mdta".toByteArray(StandardCharsets.US_ASCII))
            .put(keyName)
            .array()
        val keysPayload = ByteBuffer.allocate(8 + keyEntry.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(0) // version/flags
            .putInt(1) // entry count
            .put(keyEntry)
            .array()
        val keysBox = box("keys", keysPayload)

        val uuidBytes = uuid.toByteArray(StandardCharsets.UTF_8)
        val dataPayload = ByteBuffer.allocate(8 + uuidBytes.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(1) // UTF-8
            .putInt(0)
            .put(uuidBytes)
            .array()
        val dataBox = box("data", dataPayload)
        val ilstEntry = ByteBuffer.allocate(8 + dataBox.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(8 + dataBox.size)
            .putInt(1) // 1-based key index
            .put(dataBox)
            .array()
        val ilstBox = box("ilst", ilstEntry)
        val metaBox = box("meta", box("hdlr", ByteArray(24)) + keysBox + ilstBox)
        val moovBox = box("moov", metaBox)

        val ftyp = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
            .putInt(20)
            .put("ftyp".toByteArray(StandardCharsets.US_ASCII))
            .put("qt  ".toByteArray(StandardCharsets.US_ASCII))
            .putInt(0)
            .put("qt  ".toByteArray(StandardCharsets.US_ASCII))
            .array()
        val mdat = box("mdat", ByteArray(64) { 0x11 })
        return ftyp + mdat + moovBox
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
        val mdatHdr = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        mdatHdr.putInt(8 + mdatPayload.size)
        mdatHdr.put("mdat".toByteArray(StandardCharsets.US_ASCII))
        out.write(mdatHdr.array())
        out.write(mdatPayload)
        val moov = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        moov.putInt(16)
        moov.put("moov".toByteArray(StandardCharsets.US_ASCII))
        moov.putInt(8)
        moov.put("mvhd".toByteArray(StandardCharsets.US_ASCII))
        out.write(moov.array())
        return out.toByteArray()
    }
}
