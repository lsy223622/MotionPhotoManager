package com.lsy223622.motionphotomanager

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lsy223622.motionphotomanager.core.ConversionStatus
import com.lsy223622.motionphotomanager.core.FileByteSource
import com.lsy223622.motionphotomanager.core.FileChannelByteSource
import com.lsy223622.motionphotomanager.core.MotionPhotoConverter
import com.lsy223622.motionphotomanager.core.MotionPhotoFormat
import com.lsy223622.motionphotomanager.core.MotionPhotoInspector
import com.lsy223622.motionphotomanager.core.MotionPhotoProcessor
import com.lsy223622.motionphotomanager.core.PairedLivePhotoParser
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.data.MotionPhotoRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * On-device verification test that validates multi-brand Motion Photos pushed to
 * `/sdcard/DCIM/MotionPhotoCompatTest/` using real Android MediaStore, native
 * BitmapFactory/Gainmap decoding (API 34+), and MediaMetadataRetriever playback checks.
 */
@RunWith(AndroidJUnit4::class)
class MotionPhotoDeviceVerificationTest {
    private val tag = "MotionPhotoDeviceTest"

    @Test
    fun verifiesMultiBrandMediaStoreDetectionGainmapPreservationAndVideoPlayback() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = MotionPhotoRepository(context)
        val testPhotos = runBlocking { repo.fetchMotionPhotos(relativePathFilter = "MotionPhotoCompatTest") }
        assumeTrue("No test fixtures found in MediaStore DCIM/MotionPhotoCompatTest", testPhotos.isNotEmpty())

        Log.i(tag, "Found ${testPhotos.size} motion photos in MotionPhotoCompatTest")
        testPhotos.forEach { p ->
            Log.i(
                tag,
                "Detected: ${p.name} | format=${p.format} | still=${p.effectivePhotoBytes}B | video=${p.effectiveVideoBytes}B | gainMap=${p.hasGainMap} | paired=${p.isPaired}"
            )
        }

        val expectedNames = listOf(
            "pixel_9_pro_xl_ultrahdr.jpg",
            "samsung_jpeg_ultrahdr.jpg",
            "samsung_heif_ultrahdr.heic",
            "samsung_s20_versionless.heic",
            "xiaomi_ultrahdr.jpg",
            "oppo_coloros16_dualstream_ultrahdr.jpg",
            "vivo_android_v1_sdr.jpg",
            "vivo_dualfile_IMG_SAMPLE.jpg",
            "apple_iphone15_photo.heic"
        )
        val detectedByName = testPhotos.associateBy { it.name }
        for (expected in expectedNames) {
            assertNotNull("Expected MediaStore to detect $expected", detectedByName[expected])
        }

        val expectNativeGainMapNames = setOf(
            "pixel_9_pro_xl_ultrahdr.jpg",
            "samsung_jpeg_ultrahdr.jpg",
            "samsung_heif_ultrahdr.heic",
            "xiaomi_ultrahdr.jpg",
            "oppo_coloros16_dualstream_ultrahdr.jpg"
        )

        val workDir = File(context.cacheDir, "device_verify_out").apply {
            deleteRecursively()
            mkdirs()
        }

        try {
            for (photo in testPhotos) {
                // 1. Verify preview video extraction & real Android MediaMetadataRetriever playback readiness
                val previewPath = runBlocking { repo.preparePreviewVideo(photo) }
                assertNotNull("${photo.name}: preview video path must not be null", previewPath)
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(previewPath)
                    val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val vWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val vHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    Log.i(tag, "Video OK: ${photo.name} -> ${durationMs}ms ${vWidth}x${vHeight}")
                    assertTrue("${photo.name}: video duration must be > 0", durationMs > 0L)
                    assertTrue("${photo.name}: video dimensions must be > 0", vWidth > 0 && vHeight > 0)
                } finally {
                    runCatching { retriever.release() }
                }

                // 2. Verify extracted static image decodes cleanly & preserves GainMap on Android 14+
                val stillFile = File(workDir, "still_${photo.name}")
                val afd = context.contentResolver.openAssetFileDescriptor(photo.uri, "r")!!
                afd.use { descriptor ->
                    descriptor.createInputStream().use { fis ->
                        val len = if (descriptor.length > 0L) descriptor.length else fis.channel.size()
                        FileChannelByteSource(fis.channel, len).use { src ->
                            stillFile.outputStream().use { out ->
                                if (photo.isPaired) {
                                    val probe = PairedLivePhotoParser.inspectStill(src)!!
                                    assertTrue(PairedLivePhotoParser.extractCleanStill(src, probe, out))
                                } else {
                                    val meta = MotionPhotoInspector.inspect(src)!!
                                    assertTrue(MotionPhotoProcessor.extractStaticImage(src, meta, out))
                                }
                            }
                        }
                    }
                }

                // Re-inspect extracted still: must NOT detect as single-file OR paired motion photo
                FileByteSource(stillFile).use { extractedSrc ->
                    assertNull("${photo.name}: extracted still must not re-detect as single-file", MotionPhotoInspector.inspect(extractedSrc))
                    assertNull("${photo.name}: extracted still must not re-detect as paired Live Photo", PairedLivePhotoParser.inspectStill(extractedSrc))
                    if (photo.stillContainer == com.lsy223622.motionphotomanager.core.StillContainerType.JPEG) {
                        assertTrue(
                            "${photo.name}: extracted JPEG must not retain Xiaomi 0x8897 flag",
                            !com.lsy223622.motionphotomanager.core.JpegStructureScanner.hasXiaomiMotionFlag0x8897(extractedSrc)
                        )
                    }
                }

                val bitmap = BitmapFactory.decodeFile(stillFile.absolutePath)
                assertNotNull("${photo.name}: extracted still must decode with Android BitmapFactory", bitmap)
                bitmap!!
                val hasNativeGainmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    bitmap.hasGainmap()
                } else {
                    false
                }
                Log.i(tag, "Still OK: ${photo.name} -> ${bitmap.width}x${bitmap.height} nativeGainmap=$hasNativeGainmap")
                assertTrue("${photo.name}: decoded bitmap dimensions > 0", bitmap.width > 0 && bitmap.height > 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && photo.name in expectNativeGainMapNames) {
                    assertTrue(
                        "${photo.name}: Android BitmapFactory must preserve native Ultra HDR GainMap after stripping video!",
                        hasNativeGainmap
                    )
                }
                if (photo.name == "apple_iphone15_photo.heic") {
                    assertTrue(
                        "Apple HEIC must be preserved byte-for-byte including Apple HDRGainMap",
                        stillFile.length() == photo.size
                    )
                }
                bitmap.recycle()
            }
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun verifiesOnDeviceLosslessConversionToAndroidStandardAndAppleLivePhoto() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = MotionPhotoRepository(context)
        val testPhotos = runBlocking { repo.fetchMotionPhotos(relativePathFilter = "MotionPhotoCompatTest") }
        assumeTrue("No test fixtures found in MediaStore DCIM/MotionPhotoCompatTest", testPhotos.isNotEmpty())

        val expectNativeGainMapNames = setOf(
            "pixel_9_pro_xl_ultrahdr.jpg",
            "samsung_jpeg_ultrahdr.jpg",
            "samsung_heif_ultrahdr.heic",
            "xiaomi_ultrahdr.jpg",
            "oppo_coloros16_dualstream_ultrahdr.jpg"
        )

        val workDir = File(context.cacheDir, "device_convert_verify_out").apply {
            deleteRecursively()
            mkdirs()
        }

        try {
            var androidConverted = 0
            var appleConverted = 0

            for (photo in testPhotos) {
                openPhotoSources(context, photo) { stillSrc, companionSrc ->
                    // 1. Convert to Android Standard (Google Motion Photo 1.0)
                    val androidOutFile = File(workDir, "android_${photo.name}")
                    val androidStatus = androidOutFile.outputStream().use { out ->
                        MotionPhotoConverter.convertToAndroidStandard(stillSrc, companionSrc, out)
                    }
                    if (photo.format == MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1 ||
                        photo.format == MotionPhotoFormat.XIAOMI_MOTION_PHOTO_JPEG
                    ) {
                        assertEquals("${photo.name}: already Android Standard must skip", ConversionStatus.SKIPPED_ALREADY_TARGET, androidStatus)
                    } else {
                        assertEquals("${photo.name}: convertToAndroidStandard must succeed", ConversionStatus.CONVERTED, androidStatus)
                        androidConverted++

                        val meta = FileByteSource(androidOutFile).use { MotionPhotoInspector.inspect(it) }
                        assertNotNull("${photo.name}: Android Standard output must re-detect", meta)
                        assertEquals(MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1, meta!!.format)
                        assertEquals(photo.stillContainer, meta.stillContainer)
                        assertNotNull(meta.videoSpan)

                        val bmp = BitmapFactory.decodeFile(androidOutFile.absolutePath)
                        assertNotNull("${photo.name}: Android Standard output must decode", bmp)
                        bmp!!
                        val nativeGm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) bmp.hasGainmap() else false
                        assertTrue(bmp.width > 0 && bmp.height > 0)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && photo.name in expectNativeGainMapNames) {
                            assertTrue("${photo.name}: Android Standard output must keep native Ultra HDR GainMap!", nativeGm)
                        }
                        bmp.recycle()

                        val extractedVid = File(workDir, "android_vid_${photo.name}.${meta.videoContainer.extension}")
                        FileByteSource(androidOutFile).use { outSrc ->
                            extractedVid.outputStream().use { vOut ->
                                assertTrue(MotionPhotoProcessor.extractVideo(outSrc, meta, vOut))
                            }
                        }
                        val (durMs, vw, vh) = probeVideoPlayback(extractedVid.absolutePath)
                        Log.i(tag, "Convert->Android OK: ${photo.name} | nativeGm=$nativeGm | video=${durMs}ms ${vw}x${vh}")
                        assertTrue("${photo.name}: Android Standard video must play", durMs > 0L && vw > 0 && vh > 0)
                    }

                    // 2. Convert to Apple Live Photo (paired still + QuickTime MOV)
                    val appleStillFile = File(workDir, "apple_${photo.name}")
                    val appleMovFile = File(workDir, "apple_${photo.name}.mov")
                    val appleStatus = appleStillFile.outputStream().use { stillOut ->
                        appleMovFile.outputStream().use { movOut ->
                            MotionPhotoConverter.convertToAppleLivePhoto(stillSrc, companionSrc, stillOut, movOut)
                        }
                    }
                    if (photo.format == MotionPhotoFormat.APPLE_PAIRED) {
                        assertEquals("${photo.name}: already Apple Live Photo must skip", ConversionStatus.SKIPPED_ALREADY_TARGET, appleStatus)
                    } else {
                        assertEquals("${photo.name}: convertToAppleLivePhoto must succeed", ConversionStatus.CONVERTED, appleStatus)
                        appleConverted++

                        val stillProbe = FileByteSource(appleStillFile).use { PairedLivePhotoParser.inspectStill(it) }
                        val videoProbe = FileByteSource(appleMovFile).use { PairedLivePhotoParser.inspectVideo(it) }
                        assertNotNull("${photo.name}: Apple still must inspect as APPLE_PAIRED", stillProbe)
                        assertNotNull("${photo.name}: Apple MOV must inspect as APPLE_PAIRED", videoProbe)
                        assertEquals(MotionPhotoFormat.APPLE_PAIRED, stillProbe!!.format)
                        assertEquals(MotionPhotoFormat.APPLE_PAIRED, videoProbe!!.format)
                        assertEquals("${photo.name}: Apple pairing UUID must match", stillProbe.pairingId, videoProbe.pairingId)

                        val bmp = BitmapFactory.decodeFile(appleStillFile.absolutePath)
                        assertNotNull("${photo.name}: Apple paired still must decode", bmp)
                        bmp!!
                        val nativeGm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) bmp.hasGainmap() else false
                        assertTrue(bmp.width > 0 && bmp.height > 0)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && photo.name in expectNativeGainMapNames) {
                            assertTrue("${photo.name}: Apple paired still must keep native Ultra HDR GainMap!", nativeGm)
                        }
                        bmp.recycle()

                        val (durMs, vw, vh) = probeVideoPlayback(appleMovFile.absolutePath)
                        Log.i(tag, "Convert->Apple OK: ${photo.name} | uuid=${stillProbe.pairingId} | nativeGm=$nativeGm | mov=${durMs}ms ${vw}x${vh}")
                        assertTrue("${photo.name}: Apple remuxed MOV must play", durMs > 0L && vw > 0 && vh > 0)
                    }
                }
            }

            Log.i(tag, "On-device conversion summary: androidConverted=$androidConverted, appleConverted=$appleConverted")
            assertTrue("Expected at least 5 Android conversions", androidConverted >= 5)
            assertTrue("Expected at least 8 Apple conversions", appleConverted >= 8)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun openPhotoSources(
        context: android.content.Context,
        photo: MotionPhoto,
        block: (stillSrc: FileChannelByteSource, companionSrc: FileChannelByteSource?) -> Unit
    ) {
        val stillAfd = context.contentResolver.openAssetFileDescriptor(photo.uri, "r")!!
        stillAfd.use { sAfd ->
            sAfd.createInputStream().use { sFis ->
                val sLen = if (sAfd.length > 0L) sAfd.length else sFis.channel.size()
                FileChannelByteSource(sFis.channel, sLen).use { stillSrc ->
                    val compUri = photo.companionVideoUri
                    if (compUri != null) {
                        val compAfd = context.contentResolver.openAssetFileDescriptor(compUri, "r")!!
                        compAfd.use { cAfd ->
                            cAfd.createInputStream().use { cFis ->
                                val cLen = if (cAfd.length > 0L) cAfd.length else cFis.channel.size()
                                FileChannelByteSource(cFis.channel, cLen).use { compSrc ->
                                    block(stillSrc, compSrc)
                                }
                            }
                        }
                    } else {
                        block(stillSrc, null)
                    }
                }
            }
        }
    }

    private fun probeVideoPlayback(path: String): Triple<Long, Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val vWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val vHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            Triple(durationMs, vWidth, vHeight)
        } finally {
            runCatching { retriever.release() }
        }
    }
}
