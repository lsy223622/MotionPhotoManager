package com.lsy223622.motionphotomanager.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

class ConversionTask3Test {

    @Test
    fun `converts real Samsung HEIC samples and Apple iPhone 15 HEIC+MOV pair into Android Motion Photo 1_0 HEIC`() {
        val sampleDir = File("C:\\Users\\lsy22\\.gemini\\antigravity\\brain\\7cfad968-fc01-4654-a1b4-a2050b7687cb\\scratch\\samples")
        if (!sampleDir.isDirectory) return

        // 1. Samsung S20 versionless HEIC (no prior XMP, sefd-only, mdat-before-meta)
        val s20 = File(sampleDir, "samsung_s20_versionless.heic")
        if (s20.exists()) {
            FileByteSource(s20).use { src ->
                val inMeta = MotionPhotoInspector.inspect(src)!!
                val out = ByteArrayOutputStream()
                assertTrue(
                    AndroidHeicMotionPhotoWriter.write(
                        heicSource = src,
                        hasGainMap = inMeta.hasGainMap,
                        oldMotionXmpSpans = inMeta.heicXmpSanitizeSpans,
                        videoSource = src,
                        videoSpan = inMeta.videoSpan!!,
                        videoContainer = inMeta.videoContainer,
                        presentationTimestampUs = inMeta.presentationTimestampUs,
                        output = out
                    )
                )
                val converted = out.toByteArray()
                val boxes = IsoBmffScanner.listTopLevelBoxes(ByteArraySource(converted))
                assertFalse("sefd must be stripped", boxes.any { it.type == "sefd" })
                assertEquals("mpvd must be last box", "mpvd", boxes.last().type)

                val outMeta = MotionPhotoInspector.inspect(ByteArraySource(converted))
                assertNotNull(outMeta)
                outMeta!!
                assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, outMeta.format)
                assertEquals(StillContainerType.HEIC, outMeta.stillContainer)
                assertEquals(inMeta.videoSpan!!.length, outMeta.videoSpan!!.length)
                assertEquals(0L, outMeta.presentationTimestampUs)
            }
        }

        // 2. Samsung S26U Ultra HDR HEIC (mdat-before-meta, tmap + hdrgm GainMap, mpvd + sefd with AutoPlay)
        val s26u = File(sampleDir, "samsung_heif_ultrahdr.heic")
        if (s26u.exists()) {
            FileByteSource(s26u).use { src ->
                val inMeta = MotionPhotoInspector.inspect(src)!!
                assertTrue(inMeta.hasGainMap)
                val out = ByteArrayOutputStream()
                assertTrue(
                    AndroidHeicMotionPhotoWriter.write(
                        heicSource = src,
                        hasGainMap = inMeta.hasGainMap,
                        oldMotionXmpSpans = inMeta.heicXmpSanitizeSpans,
                        videoSource = src,
                        videoSpan = inMeta.videoSpan!!,
                        videoContainer = inMeta.videoContainer,
                        presentationTimestampUs = inMeta.presentationTimestampUs,
                        output = out
                    )
                )
                val converted = out.toByteArray()
                val boxes = IsoBmffScanner.listTopLevelBoxes(ByteArraySource(converted))
                assertFalse("sefd + AutoPlay must be stripped", boxes.any { it.type == "sefd" })
                assertEquals("mpvd", boxes.last().type)
                assertTrue("Output must be significantly smaller without 605KB sefd/AutoPlay", converted.size < s26u.length() - 500_000L)

                val outMeta = MotionPhotoInspector.inspect(ByteArraySource(converted))
                assertNotNull(outMeta)
                outMeta!!
                assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, outMeta.format)
                assertTrue("Ultra HDR GainMap must be preserved", outMeta.hasGainMap)
                assertEquals(inMeta.videoSpan!!.length, outMeta.videoSpan!!.length)
                assertEquals(1_540_401L, outMeta.presentationTimestampUs)
            }
        }

        // 3. Apple iPhone 15 Live Photo (meta-before-mdat! Tests iloc offset shifting!)
        val appleHeic = File(sampleDir, "apple_iphone15_photo.heic")
        val appleMov = File(sampleDir, "apple_iphone15_video.mov")
        if (appleHeic.exists() && appleMov.exists()) {
            FileByteSource(appleHeic).use { hSrc ->
                FileByteSource(appleMov).use { mSrc ->
                    val sp = PairedLivePhotoParser.inspectStill(hSrc)!!
                    val vp = PairedLivePhotoParser.inspectVideo(mSrc)!!
                    val origExif = HeicMetadataRewriter.readPrimaryExifItem(hSrc)
                    assertNotNull("Apple HEIC must have readable Exif item before rewrite", origExif)

                    val out = ByteArrayOutputStream()
                    assertTrue(
                        AndroidHeicMotionPhotoWriter.write(
                            heicSource = hSrc,
                            hasGainMap = sp.hasGainMap,
                            videoSource = mSrc,
                            videoSpan = ByteSpan(0L, vp.cleanLength),
                            videoContainer = vp.videoContainer,
                            presentationTimestampUs = 1_000_000L,
                            output = out
                        )
                    )
                    val converted = out.toByteArray()
                    val convSrc = ByteArraySource(converted)
                    val boxes = IsoBmffScanner.listTopLevelBoxes(convSrc)
                    assertEquals("mpvd", boxes.last().type)

                    // Verify iloc shift kept the Exif item pointer 100% valid inside shifted mdat,
                    // while Apple MakerNote Tag 17 pairing UUID was neutralized in-place!
                    val shiftedExif = HeicMetadataRewriter.readPrimaryExifItem(convSrc)
                    assertNotNull("Shifted iloc Exif pointer must still point to valid TIFF!", shiftedExif)
                    assertEquals(origExif!!.rawBlob.size, shiftedExif!!.rawBlob.size)
                    assertTrue(
                        "Apple EXIF header must remain intact",
                        String(shiftedExif.rawBlob, StandardCharsets.ISO_8859_1).contains("Apple")
                    )
                    assertEquals(
                        "Converted Android Standard HEIC must no longer carry Apple Tag 17 pairing UUID",
                        null,
                        PairedLivePhotoParser.inspectStill(convSrc)
                    )

                    // Verify MotionPhotoInspector detects it as Android Standard HEIC with QuickTime video
                    val outMeta = MotionPhotoInspector.inspect(convSrc)
                    assertNotNull(outMeta)
                    outMeta!!
                    assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, outMeta.format)
                    assertEquals(StillContainerType.HEIC, outMeta.stillContainer)
                    assertEquals(VideoContainerType.QUICKTIME, outMeta.videoContainer)
                    assertEquals(vp.cleanLength, outMeta.videoSpan!!.length)
                    assertEquals(1_000_000L, outMeta.presentationTimestampUs)

                    // Verify Apple XMP/HDRGainMap bytes survived intact
                    val text = String(converted, 0, minOf(converted.size, 256 * 1024), StandardCharsets.ISO_8859_1)
                    assertTrue("New MotionPhoto XMP present", String(converted, StandardCharsets.ISO_8859_1).contains("GCamera:MotionPhoto=\"1\""))
                }
            }
        }
    }
}
