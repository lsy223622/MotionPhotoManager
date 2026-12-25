package com.lsy223622.motionphotomanager.data

import com.lsy223622.motionphotomanager.core.ConversionTarget

enum class MotionPhotoWorkMode {
    EXTRACT,
    CONVERT
}

enum class MotionPhotoProcessingMode {
    PHOTO_ONLY,
    VIDEO_ONLY,
    SPLIT_BOTH,
    CONVERT_ANDROID_STANDARD,
    CONVERT_APPLE_LIVE_PHOTO;

    val workMode: MotionPhotoWorkMode
        get() = when (this) {
            PHOTO_ONLY, VIDEO_ONLY, SPLIT_BOTH -> MotionPhotoWorkMode.EXTRACT
            CONVERT_ANDROID_STANDARD, CONVERT_APPLE_LIVE_PHOTO -> MotionPhotoWorkMode.CONVERT
        }

    val isConvertMode: Boolean
        get() = workMode == MotionPhotoWorkMode.CONVERT

    val conversionTarget: ConversionTarget?
        get() = when (this) {
            CONVERT_ANDROID_STANDARD -> ConversionTarget.ANDROID_STANDARD
            CONVERT_APPLE_LIVE_PHOTO -> ConversionTarget.APPLE_LIVE_PHOTO
            else -> null
        }
}
