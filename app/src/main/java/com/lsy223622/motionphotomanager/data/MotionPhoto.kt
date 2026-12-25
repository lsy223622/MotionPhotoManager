package com.lsy223622.motionphotomanager.data

import android.net.Uri
import com.lsy223622.motionphotomanager.core.MotionPhotoFormat
import com.lsy223622.motionphotomanager.core.StillContainerType
import com.lsy223622.motionphotomanager.core.VideoContainerType

data class MotionPhoto(
    val id: Long,
    val uri: Uri,
    val name: String,
    val size: Long,
    val dateTaken: Long,
    val dateModified: Long,
    val videoOffset: Long = -1,
    val isSelected: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val relativePath: String = "",
    val mimeType: String = StillContainerType.JPEG.mimeType,
    val format: MotionPhotoFormat = MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1,
    val stillContainer: StillContainerType = StillContainerType.JPEG,
    val videoContainer: VideoContainerType = VideoContainerType.MP4,
    val stillSizeBytes: Long = -1L,
    val videoSizeBytes: Long = -1L,
    val videoStartOffset: Long = -1L,
    val hasGainMap: Boolean = false,
    val companionVideoUri: Uri? = null,
    val companionVideoSize: Long = 0L,
    val companionVideoName: String? = null
) {
    val isPaired: Boolean
        get() = companionVideoUri != null

    val totalAssetBytes: Long
        get() = size.coerceAtLeast(0L) + companionVideoSize.coerceAtLeast(0L)

    val effectivePhotoBytes: Long
        get() = when {
            stillSizeBytes > 0L -> stillSizeBytes
            videoOffset > 0L -> (size - videoOffset).coerceAtLeast(0L)
            else -> size.coerceAtLeast(0L)
        }

    val effectiveVideoBytes: Long
        get() = when {
            videoSizeBytes > 0L -> videoSizeBytes
            companionVideoSize > 0L -> companionVideoSize
            videoOffset > 0L -> videoOffset
            else -> 0L
        }
}
