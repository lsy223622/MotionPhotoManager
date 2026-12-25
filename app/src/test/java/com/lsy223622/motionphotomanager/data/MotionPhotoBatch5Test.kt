package com.lsy223622.motionphotomanager.data

import com.lsy223622.motionphotomanager.core.MotionPhotoFormat
import com.lsy223622.motionphotomanager.core.StillContainerType
import com.lsy223622.motionphotomanager.core.VideoContainerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MotionPhotoBatch5Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `persists and reloads positive and negative scan cache entries keyed by id, modified, and size`() {
        val cacheFile = File(tempFolder.root, "scan_cache.tsv")
        val cache = MotionPhotoScanCache(cacheFile)
        cache.putNegativeImage(id = 10L, dateModified = 1000L, size = 500_000L)
        cache.putPositiveImage(
            id = 20L,
            dateModified = 2000L,
            size = 6_842_570L,
            entry = CachedImageProbe(
                kind = CachedProbeKind.SINGLE_FILE,
                format = MotionPhotoFormat.SAMSUNG_SEF_JPEG,
                stillContainer = StillContainerType.JPEG,
                videoContainer = VideoContainerType.MP4,
                stillSizeBytes = 2_185_502L,
                videoStartOffset = 2_689_001L,
                videoSizeBytes = 4_153_453L,
                hasGainMap = true,
                pairingId = null
            )
        )
        cache.putPairedVideo(
            id = 30L,
            dateModified = 3000L,
            size = 3_922_900L,
            entry = CachedVideoProbe(
                kind = CachedProbeKind.PAIRED_VIDEO,
                format = MotionPhotoFormat.APPLE_PAIRED,
                videoContainer = VideoContainerType.QUICKTIME,
                cleanLength = 3_922_900L,
                pairingId = "7EF4936E-3840-45DC-BA67-70154919699F"
            )
        )
        cache.save()

        val reloaded = MotionPhotoScanCache(cacheFile).also { it.load() }
        // Exact match returns cached entries
        val neg = reloaded.getImage(10L, 1000L, 500_000L)
        assertNotNull(neg)
        assertEquals(CachedProbeKind.NONE, neg!!.kind)

        // Modified file invalidates cache entry
        assertNull(reloaded.getImage(10L, 1001L, 500_000L))
        assertNull(reloaded.getImage(10L, 1000L, 500_001L))

        val pos = reloaded.getImage(20L, 2000L, 6_842_570L)
        assertNotNull(pos)
        assertEquals(MotionPhotoFormat.SAMSUNG_SEF_JPEG, pos!!.format)
        assertEquals(2_185_502L, pos.stillSizeBytes)
        assertEquals(4_153_453L, pos.videoSizeBytes)
        assertTrue(pos.hasGainMap)

        val vid = reloaded.getVideo(30L, 3000L, 3_922_900L)
        assertNotNull(vid)
        assertEquals(VideoContainerType.QUICKTIME, vid!!.videoContainer)
        assertEquals("7EF4936E-3840-45DC-BA67-70154919699F", vid.pairingId)
    }

    @Test
    fun `builds proper output display names for JPEG, HEIC, MP4, MOV, and Pixel dot-MP files`() {
        assertEquals(
            "STILL_IMG_20260101_120000.jpg",
            MotionPhotoNaming.buildStillName("MVIMG_20260101_120000.jpg", StillContainerType.JPEG)
        )
        assertEquals(
            "STILL_PXL_20260101_120000123.jpg",
            MotionPhotoNaming.buildStillName("PXL_20260101_120000123.MP.jpg", StillContainerType.JPEG)
        )
        assertEquals(
            "STILL_20260101_120000.heic",
            MotionPhotoNaming.buildStillName("20260101_120000.heic", StillContainerType.HEIC)
        )
        assertEquals(
            "VIDEO_PXL_20260101_120000123.mp4",
            MotionPhotoNaming.buildVideoName("PXL_20260101_120000123.MP.jpg", VideoContainerType.MP4)
        )
        assertEquals(
            "VIDEO_IMG_1234.mov",
            MotionPhotoNaming.buildVideoName("IMG_1234.HEIC", VideoContainerType.QUICKTIME)
        )
    }
}
