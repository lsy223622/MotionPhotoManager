package com.lsy223622.motionphotomanager.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class MotionPhotoBatch2Test {

    @Test
    fun `detects and cleanly splits Huawei 40-byte LIVE_ trailer JPEG`() {
        val jpeg = buildMinimalJpeg()
        val mp4 = buildMinimalMp4(majorBrand = "mp42", mdatPayload = ByteArray(256) { 0x2A })
        val trailer = "0:500".padEnd(20, ' ').toByteArray(StandardCharsets.US_ASCII) +
            "LIVE_${mp4.size}".padEnd(20, ' ').toByteArray(StandardCharsets.US_ASCII)
        val combined = jpeg + mp4 + trailer

        val meta = MotionPhotoInspector.inspect(ByteArraySource(combined))
        assertNotNull("Expected Huawei 40B LIVE_ photo to be detected", meta)
        meta!!
        assertEquals(MotionPhotoFormat.HUAWEI_LIVE_JPEG, meta.format)
        assertEquals(StillContainerType.JPEG, meta.stillContainer)
        assertEquals(VideoContainerType.MP4, meta.videoContainer)
        assertEquals(ByteSpan(0L, jpeg.size.toLong()), meta.stillSpan)
        assertEquals(ByteSpan(jpeg.size.toLong(), mp4.size.toLong()), meta.videoSpan)

        val stillOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractStaticImage(ByteArraySource(combined), meta, stillOut))
        assertArrayEquals(jpeg, stillOut.toByteArray())
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(stillOut.toByteArray())))

        val videoOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractVideo(ByteArraySource(combined), meta, videoOut))
        assertArrayEquals(mp4, videoOut.toByteArray())
    }

    @Test
    fun `detects and cleanly splits Honor 60-byte versioned LIVE_ trailer with GainMap`() {
        val gainMap = buildMinimalJpeg(xmp = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><hdrgm:Version>1.0</hdrgm:Version></x:xmpmeta>""")
        val primary = buildMinimalJpeg(
            xmp = """
                <x:xmpmeta xmlns:x="adobe:ns:meta/">
                  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                    <rdf:Description xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
                      xmlns:Container="http://ns.google.com/photos/1.0/container/"
                      xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                      hdrgm:Version="1.0">
                      <Container:Directory><rdf:Seq>
                        <rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/></rdf:li>
                        <rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="${gainMap.size}"/></rdf:li>
                      </rdf:Seq></Container:Directory>
                    </rdf:Description>
                  </rdf:RDF>
                </x:xmpmeta>
            """.trimIndent()
        )
        val mp4 = buildMinimalMp4(majorBrand = "mp42", mdatPayload = ByteArray(400) { 0x3C })
        // Honor 60-byte trailer: 3 x 20B fields, LIVE_ value = mp4.size + 20 (0x14)
        val trailer = "v2_f15".padEnd(20, ' ').toByteArray(StandardCharsets.US_ASCII) +
            "0:2800".padEnd(20, ' ').toByteArray(StandardCharsets.US_ASCII) +
            "LIVE_${mp4.size + 20}".padEnd(20, ' ').toByteArray(StandardCharsets.US_ASCII)
        val combined = primary + gainMap + mp4 + trailer

        val meta = MotionPhotoInspector.inspect(ByteArraySource(combined))
        assertNotNull("Expected Honor 60B LIVE_ photo to be detected", meta)
        meta!!
        assertEquals(MotionPhotoFormat.HONOR_LIVE_JPEG, meta.format)
        assertEquals(ByteSpan(0L, (primary.size + gainMap.size).toLong()), meta.stillSpan)
        assertEquals(ByteSpan(primary.size.toLong(), gainMap.size.toLong()), meta.gainMapSpan)
        assertEquals(ByteSpan((primary.size + gainMap.size).toLong(), mp4.size.toLong()), meta.videoSpan)

        val stillOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractStaticImage(ByteArraySource(combined), meta, stillOut))
        assertEquals(primary.size + gainMap.size, stillOut.size())
        assertArrayEquals(gainMap, stillOut.toByteArray().copyOfRange(primary.size, stillOut.size()))
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(stillOut.toByteArray())))

        val videoOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractVideo(ByteArraySource(combined), meta, videoOut))
        assertArrayEquals(mp4, videoOut.toByteArray())
    }

    @Test
    fun `detects and cleanly splits Meizu legacy LivePhoto XMP JPEG`() {
        val mp4 = buildMinimalMp4(majorBrand = "mp42", mdatPayload = ByteArray(300) { 0x51 })
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description xmlns:Meizu="http://ns.meizu.com/photos/1.0/camera/"
                  Meizu:LivePhoto="1500_${mp4.size}"
                  Meizu:LiveCover="1200"
                  Meizu:LiveMute="0"/>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val jpeg = buildMinimalJpeg(xmp = xmp)
        val combined = jpeg + mp4

        val meta = MotionPhotoInspector.inspect(ByteArraySource(combined))
        assertNotNull("Expected Meizu legacy LivePhoto to be detected", meta)
        meta!!
        assertEquals(MotionPhotoFormat.MEIZU_LEGACY_JPEG, meta.format)
        assertEquals(1_200_000L, meta.presentationTimestampUs)
        assertEquals(ByteSpan(0L, jpeg.size.toLong()), meta.stillSpan)
        assertEquals(ByteSpan(jpeg.size.toLong(), mp4.size.toLong()), meta.videoSpan)

        val stillOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractStaticImage(ByteArraySource(combined), meta, stillOut))
        val stillText = String(stillOut.toByteArray(), StandardCharsets.ISO_8859_1)
        assertFalse(stillText.contains("LivePhoto"))
        assertFalse(stillText.contains("LiveCover"))
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(stillOut.toByteArray())))

        val videoOut = ByteArrayOutputStream()
        assertTrue(MotionPhotoProcessor.extractVideo(ByteArraySource(combined), meta, videoOut))
        assertArrayEquals(mp4, videoOut.toByteArray())
    }

    @Test
    fun `rejects static JPEG with bogus LIVE_ trailing text and no valid MP4`() {
        val jpeg = buildMinimalJpeg()
        val bogusTrailer = "0:500".padEnd(20, ' ').toByteArray(StandardCharsets.US_ASCII) +
            "LIVE_120".padEnd(20, ' ').toByteArray(StandardCharsets.US_ASCII)
        val combined = jpeg + ByteArray(120) { 0x77 } + bogusTrailer
        assertNull(MotionPhotoInspector.inspect(ByteArraySource(combined)))
    }

    private fun buildMinimalJpeg(xmp: String? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        if (xmp != null) {
            val payload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII) +
                xmp.toByteArray(StandardCharsets.UTF_8)
            val segLen = payload.size + 2
            out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (segLen shr 8).toByte(), (segLen and 0xFF).toByte()))
            out.write(payload)
        }
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x11, 0x22, 0x33))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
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
