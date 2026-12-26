package com.lsy223622.motionphotomanager.core

import com.lsy223622.motionphotomanager.data.MotionPhotoNaming
import com.lsy223622.motionphotomanager.data.MotionPhotoProcessingMode
import com.lsy223622.motionphotomanager.data.MotionPhotoWorkMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class ConversionTask6Test {

    private val samplesDir = File(
        "C:/Users/lsy22/.gemini/antigravity/brain/7cfad968-fc01-4654-a1b4-a2050b7687cb/scratch/samples"
    )

    @Test
    fun isAlreadyTargetMatchesSpecForEveryFormat() {
        for (format in MotionPhotoFormat.entries) {
            assertEquals(
                "ANDROID_STANDARD for $format",
                format == MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1 ||
                    format == MotionPhotoFormat.XIAOMI_MOTION_PHOTO_JPEG,
                MotionPhotoConverter.isAlreadyTarget(format, ConversionTarget.ANDROID_STANDARD)
            )
            assertEquals(
                "APPLE_LIVE_PHOTO for $format",
                format == MotionPhotoFormat.APPLE_PAIRED,
                MotionPhotoConverter.isAlreadyTarget(format, ConversionTarget.APPLE_LIVE_PHOTO)
            )
        }
    }

    @Test
    fun namingAndProcessingModeMetadataMatchSpec() {
        assertEquals("MP_IMG_20260101.jpg", MotionPhotoNaming.buildAndroidMotionPhotoName("IMG_20260101_MP.jpg", StillContainerType.JPEG))
        assertEquals("MP_IMG_20260101.heic", MotionPhotoNaming.buildAndroidMotionPhotoName("IMG_20260101.heic", StillContainerType.HEIC))
        assertEquals("LIVE_IMG_20260101.jpg", MotionPhotoNaming.buildAppleLiveStillName("IMG_20260101.MP.jpg", StillContainerType.JPEG))
        assertEquals("LIVE_IMG_20260101.heic", MotionPhotoNaming.buildAppleLiveStillName("IMG_20260101.heic", StillContainerType.HEIC))
        assertEquals("LIVE_IMG_20260101.mov", MotionPhotoNaming.buildAppleLiveVideoName("IMG_20260101_MP.jpg"))

        assertEquals(MotionPhotoWorkMode.EXTRACT, MotionPhotoProcessingMode.PHOTO_ONLY.workMode)
        assertEquals(MotionPhotoWorkMode.CONVERT, MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD.workMode)
        assertEquals(ConversionTarget.ANDROID_STANDARD, MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD.conversionTarget)
        assertEquals(ConversionTarget.APPLE_LIVE_PHOTO, MotionPhotoProcessingMode.CONVERT_APPLE_LIVE_PHOTO.conversionTarget)
        assertFalse(MotionPhotoProcessingMode.SPLIT_BOTH.isConvertMode)
        assertTrue(MotionPhotoProcessingMode.CONVERT_APPLE_LIVE_PHOTO.isConvertMode)
    }

    @Test
    fun skipsAlreadyTargetFormatsWithoutDuplication() {
        val pixel = File(samplesDir, "pixel_9_pro_xl_ultrahdr.jpg")
        assumeTrue(pixel.exists())
        FileByteSource(pixel).use { src ->
            val out = ByteArrayOutputStream()
            val status = MotionPhotoConverter.convertToAndroidStandard(src, null, out)
            assertEquals(ConversionStatus.SKIPPED_ALREADY_TARGET, status)
            assertEquals(0, out.size())
        }

        val appleHeic = File(samplesDir, "apple_iphone15_photo.heic")
        val appleMov = File(samplesDir, "apple_iphone15_video.mov")
        assumeTrue(appleHeic.exists() && appleMov.exists())
        FileByteSource(appleHeic).use { stillSrc ->
            FileByteSource(appleMov).use { vidSrc ->
                val stillOut = ByteArrayOutputStream()
                val movOut = ByteArrayOutputStream()
                val status = MotionPhotoConverter.convertToAppleLivePhoto(stillSrc, vidSrc, stillOut, movOut)
                assertEquals(ConversionStatus.SKIPPED_ALREADY_TARGET, status)
                assertEquals(0, stillOut.size())
                assertEquals(0, movOut.size())
            }
        }
    }

    @Test
    fun samsungS26uJpegRoundTripsThroughAndroidStandardAndAppleLivePhotoPreservingGainMap() {
        val samsungJpg = File(samplesDir, "samsung_jpeg_ultrahdr.jpg")
        assumeTrue(samsungJpg.exists())

        // 1. Samsung SEF Ultra HDR JPEG -> Android Standard
        val androidBytes = ByteArrayOutputStream().also { out ->
            FileByteSource(samsungJpg).use { src ->
                val status = MotionPhotoConverter.convertToAndroidStandard(src, null, out)
                assertEquals(ConversionStatus.CONVERTED, status)
            }
        }.toByteArray()

        val androidSrc = ByteArraySource(androidBytes)
        val androidMeta = MotionPhotoInspector.inspect(androidSrc)
        assertNotNull(androidMeta)
        assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, androidMeta!!.format)
        assertTrue("GainMap must survive Samsung -> Android Standard", androidMeta.hasGainMap)

        // Converting Android Standard -> Android Standard again must skip
        assertEquals(
            ConversionStatus.SKIPPED_ALREADY_TARGET,
            MotionPhotoConverter.convertToAndroidStandard(androidSrc, null, ByteArrayOutputStream())
        )

        // 2. Android Standard -> Apple Live Photo (JPEG + MOV)
        val appleStillOut = ByteArrayOutputStream()
        val appleMovOut = ByteArrayOutputStream()
        val appleStatus = MotionPhotoConverter.convertToAppleLivePhoto(
            stillSource = androidSrc,
            companionVideoSource = null,
            stillOutput = appleStillOut,
            movOutput = appleMovOut
        )
        assertEquals(ConversionStatus.CONVERTED, appleStatus)

        val appleStillSrc = ByteArraySource(appleStillOut.toByteArray())
        val appleMovSrc = ByteArraySource(appleMovOut.toByteArray())
        val stillProbe = PairedLivePhotoParser.inspectStill(appleStillSrc)
        val videoProbe = PairedLivePhotoParser.inspectVideo(appleMovSrc)
        assertNotNull(stillProbe)
        assertNotNull(videoProbe)
        assertEquals(MotionPhotoFormat.APPLE_PAIRED, stillProbe!!.format)
        assertEquals(MotionPhotoFormat.APPLE_PAIRED, videoProbe!!.format)
        assertEquals(stillProbe.pairingId, videoProbe.pairingId)
        assertTrue("GainMap must survive Android Standard -> Apple Live Photo JPEG", stillProbe.hasGainMap)
    }

    @Test
    fun appleIphone15HeicMovConvertsToAndroidStandardHeicAndBackToAppleLivePhoto() {
        val appleHeic = File(samplesDir, "apple_iphone15_photo.heic")
        val appleMov = File(samplesDir, "apple_iphone15_video.mov")
        assumeTrue(appleHeic.exists() && appleMov.exists())

        // 1. Apple Paired HEIC+MOV -> Android Standard HEIC
        val androidHeicBytes = ByteArrayOutputStream().also { out ->
            FileByteSource(appleHeic).use { stillSrc ->
                FileByteSource(appleMov).use { vidSrc ->
                    val status = MotionPhotoConverter.convertToAndroidStandard(stillSrc, vidSrc, out)
                    assertEquals(ConversionStatus.CONVERTED, status)
                }
            }
        }.toByteArray()

        val androidHeicSrc = ByteArraySource(androidHeicBytes)
        val androidMeta = MotionPhotoInspector.inspect(androidHeicSrc)
        assertNotNull("Apple HEIC+MOV -> Android Standard HEIC must re-detect", androidMeta)
        assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, androidMeta!!.format)
        assertEquals(StillContainerType.HEIC, androidMeta.stillContainer)
        assertTrue("Apple HEIC GainMap must survive conversion to Android Standard HEIC", androidMeta.hasGainMap)

        // 2. Android Standard HEIC -> Apple Live Photo HEIC+MOV
        val backStillOut = ByteArrayOutputStream()
        val backMovOut = ByteArrayOutputStream()
        val backStatus = MotionPhotoConverter.convertToAppleLivePhoto(
            stillSource = androidHeicSrc,
            companionVideoSource = null,
            stillOutput = backStillOut,
            movOutput = backMovOut
        )
        assertEquals(ConversionStatus.CONVERTED, backStatus)

        val backStillProbe = PairedLivePhotoParser.inspectStill(ByteArraySource(backStillOut.toByteArray()))
        val backVideoProbe = PairedLivePhotoParser.inspectVideo(ByteArraySource(backMovOut.toByteArray()))
        assertNotNull(backStillProbe)
        assertNotNull(backVideoProbe)
        assertEquals(MotionPhotoFormat.APPLE_PAIRED, backStillProbe!!.format)
        assertEquals(StillContainerType.HEIC, backStillProbe.stillContainer)
        assertEquals(backStillProbe.pairingId, backVideoProbe!!.pairingId)
        assertTrue(backStillProbe.hasGainMap)
    }

    @Test
    fun oppoColorOs16AndVivoDualFileConvertCleanly() {
        val oppo = File(samplesDir, "oppo_coloros16_dualstream_ultrahdr.jpg")
        assumeTrue(oppo.exists())
        FileByteSource(oppo).use { src ->
            val stillOut = ByteArrayOutputStream()
            val movOut = ByteArrayOutputStream()
            assertEquals(
                ConversionStatus.CONVERTED,
                MotionPhotoConverter.convertToAppleLivePhoto(src, null, stillOut, movOut)
            )
            val sp = PairedLivePhotoParser.inspectStill(ByteArraySource(stillOut.toByteArray()))
            val vp = PairedLivePhotoParser.inspectVideo(ByteArraySource(movOut.toByteArray()))
            assertNotNull(sp)
            assertNotNull(vp)
            assertEquals(sp!!.pairingId, vp!!.pairingId)
            assertTrue(sp.hasGainMap)
        }

        val vivoJpg = File(samplesDir, "vivo_dualfile_IMG_SAMPLE.jpg")
        val vivoMp4 = File(samplesDir, "vivo_dualfile_IMG_SAMPLE.mp4")
        assumeTrue(vivoJpg.exists() && vivoMp4.exists())
        FileByteSource(vivoJpg).use { stillSrc ->
            FileByteSource(vivoMp4).use { vidSrc ->
                val out = ByteArrayOutputStream()
                assertEquals(
                    ConversionStatus.CONVERTED,
                    MotionPhotoConverter.convertToAndroidStandard(stillSrc, vidSrc, out)
                )
                val meta = MotionPhotoInspector.inspect(ByteArraySource(out.toByteArray()))
                assertNotNull(meta)
                assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, meta!!.format)
            }
        }
    }
}
