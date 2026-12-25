package com.lsy223622.motionphotomanager.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class ConversionTask5Test {

    @Test
    fun `adapts hev1 video and ISO v0 mp4a audio into iOS-conformant QuickTime MOV with mebx track`() {
        val uuid = "F1E2D3C4-B5A6-4987-8123-AABBCCDDEEFF"
        val mp4 = buildSyntheticAndroidMp4(videoCodec = "hev1", audioCodec = "mp4a", includeMoof = false)

        val out = ByteArrayOutputStream()
        val result = QuickTimeLivePhotoMuxer.remuxToAppleLiveMov(
            source = ByteArraySource(mp4),
            videoSpan = ByteSpan(0L, mp4.size.toLong()),
            contentIdentifier = uuid,
            stillImageTimeUs = null, // defaults to duration/2
            output = out
        )
        assertEquals(MuxResult.OK, result)

        val mov = out.toByteArray()
        val movSrc = ByteArraySource(mov)
        val boxes = IsoBmffScanner.listTopLevelBoxes(movSrc)
        assertEquals(listOf("ftyp", "mdat", "moov"), boxes.map { it.type })
        assertEquals("qt  ", boxes[0].majorBrand)

        // PairedLivePhotoParser must detect exact ContentIdentifier UUID!
        val probe = PairedLivePhotoParser.inspectVideo(movSrc)
        assertNotNull(probe)
        assertEquals(MotionPhotoFormat.APPLE_PAIRED, probe!!.format)
        assertEquals(VideoContainerType.QUICKTIME, probe.videoContainer)
        assertEquals(uuid, probe.pairingId)

        // Verify iOS QuickTime adaptations inside moov:
        val moovAscii = String(mov, boxes[2].offset.toInt(), boxes[2].size.toInt(), StandardCharsets.ISO_8859_1)
        assertTrue("hev1 must be relabeled to hvc1", moovAscii.contains("hvc1"))
        assertFalse("hev1 should not remain", moovAscii.contains("hev1"))
        assertTrue("mp4a must be wrapped in QuickTime wave+frma", moovAscii.contains("wave") && moovAscii.contains("frma"))
        assertTrue("QuickTime mhlr/dhlr/alis must be present", moovAscii.contains("mhlr") && moovAscii.contains("dhlr") && moovAscii.contains("alis"))
        assertTrue("still-image-time mebx track must be present", moovAscii.contains("mebx") && moovAscii.contains("com.apple.quicktime.still-image-time"))
    }

    @Test
    fun `rejects fragmented moof MP4 and unsupported codecs with UNSUPPORTED_CODEC`() {
        val fragMp4 = buildSyntheticAndroidMp4(videoCodec = "avc1", audioCodec = null, includeMoof = true)
        assertEquals(
            MuxResult.UNSUPPORTED_CODEC,
            QuickTimeLivePhotoMuxer.remuxToAppleLiveMov(
                ByteArraySource(fragMp4),
                ByteSpan(0L, fragMp4.size.toLong()),
                "00000000-0000-4000-8000-000000000001",
                0L,
                ByteArrayOutputStream()
            )
        )

        val vp9Mp4 = buildSyntheticAndroidMp4(videoCodec = "vp09", audioCodec = null, includeMoof = false)
        assertEquals(
            MuxResult.UNSUPPORTED_CODEC,
            QuickTimeLivePhotoMuxer.remuxToAppleLiveMov(
                ByteArraySource(vp9Mp4),
                ByteSpan(0L, vp9Mp4.size.toLong()),
                "00000000-0000-4000-8000-000000000002",
                0L,
                ByteArrayOutputStream()
            )
        )
    }

    @Test
    fun `remuxes embedded MP4s from all real multi-brand camera samples into valid Apple Live MOVs`() {
        val sampleDir = File("C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples")
        if (!sampleDir.isDirectory) return

        val uuid = "99887766-5544-4321-8765-FEDCBA987654"
        val files = listOf(
            "pixel_9_pro_xl_ultrahdr.jpg",
            "samsung_jpeg_ultrahdr.jpg",
            "samsung_heif_ultrahdr.heic",
            "xiaomi_ultrahdr.jpg",
            "oppo_coloros16_dualstream_ultrahdr.jpg",
            "vivo_android_v1_sdr.jpg"
        )

        for (name in files) {
            val file = File(sampleDir, name)
            if (!file.exists()) continue
            FileByteSource(file).use { src ->
                val meta = MotionPhotoInspector.inspect(src)!!
                val out = ByteArrayOutputStream()
                val res = QuickTimeLivePhotoMuxer.remuxToAppleLiveMov(
                    source = src,
                    videoSpan = meta.videoSpan!!,
                    contentIdentifier = uuid,
                    stillImageTimeUs = meta.presentationTimestampUs,
                    output = out
                )
                assertEquals("$name remux must succeed", MuxResult.OK, res)
                val movBytes = out.toByteArray()
                val probe = PairedLivePhotoParser.inspectVideo(ByteArraySource(movBytes))
                assertNotNull("$name remuxed MOV must be detected by PairedLivePhotoParser", probe)
                assertEquals(MotionPhotoFormat.APPLE_PAIRED, probe!!.format)
                assertEquals(VideoContainerType.QUICKTIME, probe.videoContainer)
                assertEquals(uuid, probe.pairingId)

                val movBoxes = IsoBmffScanner.listTopLevelBoxes(ByteArraySource(movBytes))
                assertEquals("$name top boxes", listOf("ftyp", "mdat", "moov"), movBoxes.map { it.type })
                val moovText = String(movBytes, movBoxes[2].offset.toInt(), movBoxes[2].size.toInt(), StandardCharsets.ISO_8859_1)
                assertTrue("$name still-image-time present", moovText.contains("com.apple.quicktime.still-image-time"))
            }
        }
    }

    private fun buildSyntheticAndroidMp4(
        videoCodec: String,
        audioCodec: String?,
        includeMoof: Boolean
    ): ByteArray {
        val ftyp = IsoBmffVideoCleaner.buildBox("ftyp", "mp42\u0000\u0000\u0000\u0000isommp42".toByteArray(StandardCharsets.US_ASCII))
        val mdat = IsoBmffVideoCleaner.buildBox("mdat", ByteArray(128) { 0x42 })
        val mdatDataOffset = ftyp.size + 8

        val mvhd = ByteBuffer.allocate(108).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(108); put("mvhd".toByteArray())
            putInt(0); putInt(0); putInt(0)
            putInt(1000) // timescale
            putInt(2000) // duration (2.0s)
            putInt(0x00010000); putShort(0x0100); put(ByteArray(10))
            putInt(0x00010000); putInt(0); putInt(0)
            putInt(0); putInt(0x00010000); putInt(0)
            putInt(0); putInt(0); putInt(0x40000000)
            put(ByteArray(24))
            putInt(3) // next_track_id
        }.array()

        fun buildTrack(id: Int, handler: String, stsdEntry: ByteArray): ByteArray {
            val tkhd = ByteBuffer.allocate(92).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(92); put("tkhd".toByteArray())
                putInt(3); putInt(0); putInt(0); putInt(id); putInt(0); putInt(2000)
            }.array()
            val mdhd = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(32); put("mdhd".toByteArray()); putInt(0); putInt(0); putInt(0); putInt(1000); putInt(2000)
            }.array()
            val hdlr = IsoBmffVideoCleaner.buildBox(
                "hdlr",
                ByteArray(8) + handler.toByteArray() + ByteArray(13)
            )
            val stsd = IsoBmffVideoCleaner.buildBox("stsd", ByteArray(4) + byteArrayOf(0, 0, 0, 1) + stsdEntry)
            val stco = IsoBmffVideoCleaner.buildBox(
                "stco",
                ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(1).putInt(mdatDataOffset).array()
            )
            val dinf = IsoBmffVideoCleaner.buildBox("dinf", IsoBmffVideoCleaner.buildBox("dref", byteArrayOf(0, 0, 0, 0, 0, 0, 0, 1) + IsoBmffVideoCleaner.buildBox("url ", byteArrayOf(0, 0, 0, 1))))
            val stbl = IsoBmffVideoCleaner.buildBox("stbl", stsd + stco)
            val minf = IsoBmffVideoCleaner.buildBox("minf", dinf + stbl)
            val mdia = IsoBmffVideoCleaner.buildBox("mdia", mdhd + hdlr + minf)
            return IsoBmffVideoCleaner.buildBox("trak", tkhd + mdia)
        }

        val hvcC = IsoBmffVideoCleaner.buildBox("hvcC", ByteArray(12))
        val videEntry = IsoBmffVideoCleaner.buildBox(videoCodec, ByteArray(78) + hvcC)
        val videTrak = buildTrack(1, "vide", videEntry)

        val sounTrak = if (audioCodec != null) {
            val esds = IsoBmffVideoCleaner.buildBox("esds", ByteArray(20) { 0x05 })
            val audioHeader = ByteBuffer.allocate(28).order(ByteOrder.BIG_ENDIAN).apply {
                put(ByteArray(6))
                putShort(1) // dataRefIdx
                putShort(0) // ISO v0
                put(ByteArray(6))
                putShort(2) // stereo
                putShort(16)
                putInt(0)
                putInt(48000 shl 16)
            }.array()
            buildTrack(2, "soun", IsoBmffVideoCleaner.buildBox(audioCodec, audioHeader + esds))
        } else {
            ByteArray(0)
        }

        val moov = IsoBmffVideoCleaner.buildBox("moov", mvhd + videTrak + sounTrak)
        val moof = if (includeMoof) IsoBmffVideoCleaner.buildBox("moof", ByteArray(16)) else ByteArray(0)
        return ftyp + mdat + moov + moof
    }
}
