package com.lsy223622.motionphotomanager

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lsy223622.motionphotomanager.core.FileByteSource
import com.lsy223622.motionphotomanager.core.FileChannelByteSource
import com.lsy223622.motionphotomanager.core.MotionPhotoFormat
import com.lsy223622.motionphotomanager.core.MotionPhotoInspector
import com.lsy223622.motionphotomanager.core.MotionPhotoProcessor
import com.lsy223622.motionphotomanager.core.PairedLivePhotoParser
import com.lsy223622.motionphotomanager.data.MotionPhotoRepository
import kotlinx.coroutines.runBlocking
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

                // Re-inspect extracted still: must NOT detect as single-file motion photo
                FileByteSource(stillFile).use { extractedSrc ->
                    assertNull("${photo.name}: extracted still must not re-detect", MotionPhotoInspector.inspect(extractedSrc))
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
}
