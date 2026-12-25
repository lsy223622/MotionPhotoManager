package com.lsy223622.motionphotomanager.data

import com.lsy223622.motionphotomanager.core.StillContainerType
import com.lsy223622.motionphotomanager.core.VideoContainerType

object MotionPhotoNaming {

    fun buildStillName(originalName: String, container: StillContainerType): String {
        val base = extractBaseName(originalName)
        val normalized = if (base.startsWith("MVIMG_", ignoreCase = true)) {
            "IMG_" + base.substring(6)
        } else {
            base
        }
        return "STILL_$normalized.${container.extension}"
    }

    fun buildVideoName(originalName: String, container: VideoContainerType): String {
        val base = extractBaseName(originalName)
        return "VIDEO_$base.${container.extension}"
    }

    fun buildAndroidMotionPhotoName(originalName: String, container: StillContainerType): String {
        val base = extractBaseName(originalName)
        return "MP_$base.${container.extension}"
    }

    fun buildAppleLiveStillName(originalName: String, container: StillContainerType): String {
        val base = extractBaseName(originalName)
        return "LIVE_$base.${container.extension}"
    }

    fun buildAppleLiveVideoName(originalName: String): String {
        val base = extractBaseName(originalName)
        return "LIVE_$base.${VideoContainerType.QUICKTIME.extension}"
    }

    fun extractBaseName(originalName: String): String {
        val dotIndex = originalName.lastIndexOf('.')
        val withoutExt = if (dotIndex > 0) originalName.substring(0, dotIndex) else originalName
        return when {
            withoutExt.endsWith("_MP", ignoreCase = true) -> withoutExt.dropLast(3)
            withoutExt.endsWith(".MP", ignoreCase = true) -> withoutExt.dropLast(3)
            else -> withoutExt
        }
    }
}
