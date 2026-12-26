package com.lsy223622.motionphotomanager.core

/**
 * Unified single-file Motion Photo inspector.
 * Fast-rejects ordinary static images by inspecting only JPEG/ISOBMFF headers and short trailers
 * without scanning image pixel data unless a motion photo signal is detected.
 */
object MotionPhotoInspector {

    fun inspect(source: ByteSource): MotionPhotoMetadata? {
        if (source.length < 32L) return null
        if (JpegStructureScanner.isJpegAt(source, 0L)) {
            return inspectJpeg(source)
        }
        if (HeicMotionPhotoParser.isHeicAt(source)) {
            return HeicMotionPhotoParser.inspect(source)
        }
        return null
    }

    private fun inspectJpeg(source: ByteSource): MotionPhotoMetadata? {
        val header = JpegStructureScanner.scanHeaders(source, 0L) ?: return null
        val xmp = JpegStructureScanner.parseXmp(header.xmpBlocks)
        val sef = SamsungSefParser.parse(source, source.length)
        val huaweiHonor = HuaweiHonorTrailerParser.parse(source)

        val hasXmpMotion = xmp?.hasAnyMotionSignal == true
        val hasSefMotion = sef?.findMotionPhotoData() != null
        val hasLiveTrailer = huaweiHonor != null
        if (!hasXmpMotion && !hasSefMotion && !hasLiveTrailer) {
            return null
        }

        // 1. Find exact Primary JPEG end (EOI)
        val primaryEnd = JpegStructureScanner.findJpegFrameEnd(source, 0L)
        if (primaryEnd <= 0L || primaryEnd >= source.length) return null

        // 2. Detect Ultra HDR GainMap Secondary JPEG right after Primary JPEG (if present)
        val gainMapSpan = detectGainMapSpan(source, primaryEnd, xmp)
        val stillEnd = gainMapSpan?.endExclusive ?: primaryEnd
        val stillSpan = ByteSpan(0L, stillEnd)
        val primarySpan = ByteSpan(0L, primaryEnd)

        // 3. Resolve exact clean primary video span & vendor format
        // 3a. Samsung SEF path (handles One UI 5/6/7, mpv2, mpv3, and S26U AutoPlay dual-stream)
        if (sef != null) {
            val mpData = sef.findMotionPhotoData()
            if (mpData != null && mpData.payloadStart >= stillEnd && mpData.payloadLength > 16L) {
                val measured = IsoBmffScanner.measureVideoSpan(source, mpData.payloadStart, sef.sefhOffset)
                if (measured != null) {
                    return MotionPhotoMetadata(
                        format = MotionPhotoFormat.SAMSUNG_SEF_JPEG,
                        stillContainer = StillContainerType.JPEG,
                        videoContainer = measured.second,
                        totalLength = source.length,
                        primaryImageSpan = primarySpan,
                        stillSpan = stillSpan,
                        gainMapSpan = gainMapSpan,
                        videoSpan = measured.first,
                        primaryHeaderEnd = header.sosOffset,
                        presentationTimestampUs = xmp?.presentationTimestampUs
                    )
                }
            }
        }

        // 3b. XMP Container:Directory MotionPhoto path (Google Pixel, Xiaomi new, OPPO ColorOS 15/16, vivo single-file)
        val mpItemLen = xmp?.motionPhotoItem?.length
        if (mpItemLen != null && mpItemLen > 16L && mpItemLen < source.length) {
            val videoStart = source.length - mpItemLen
            if (videoStart >= stillEnd) {
                val maxVideoEnd = if (xmp.isOplus && xmp.oplusVideoLength != null) {
                    minOf(source.length, videoStart + xmp.oplusVideoLength)
                } else {
                    source.length
                }
                val measured = IsoBmffScanner.measureVideoSpan(source, videoStart, maxVideoEnd)
                    ?: IsoBmffScanner.measureVideoSpan(source, videoStart, source.length)
                if (measured != null) {
                    val format = when {
                        xmp.isOplus -> MotionPhotoFormat.OPPO_OLIVE_JPEG
                        xmp.isVivo -> MotionPhotoFormat.VIVO_SINGLE_JPEG
                        xmp.isXiaomi || JpegStructureScanner.hasXiaomiMotionFlag0x8897(source, 0L) ->
                            MotionPhotoFormat.XIAOMI_MOTION_PHOTO_JPEG
                        else -> MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1
                    }
                    return MotionPhotoMetadata(
                        format = format,
                        stillContainer = StillContainerType.JPEG,
                        videoContainer = measured.second,
                        totalLength = source.length,
                        primaryImageSpan = primarySpan,
                        stillSpan = stillSpan,
                        gainMapSpan = gainMapSpan,
                        videoSpan = measured.first,
                        primaryHeaderEnd = header.sosOffset,
                        presentationTimestampUs = xmp.presentationTimestampUs
                    )
                }
            }
        }

        // 3c. Legacy GCamera:MicroVideoOffset path (Pixel legacy, Xiaomi legacy)
        val mvOffset = xmp?.microVideoOffset
        if (mvOffset != null && mvOffset > 16L && mvOffset < source.length) {
            val videoStart = source.length - mvOffset
            if (videoStart >= stillEnd) {
                val measured = IsoBmffScanner.measureVideoSpan(source, videoStart, source.length)
                if (measured != null) {
                    val format = when {
                        sef != null -> MotionPhotoFormat.SAMSUNG_SEF_JPEG
                        xmp.isXiaomi || JpegStructureScanner.hasXiaomiMotionFlag0x8897(source, 0L) ->
                            MotionPhotoFormat.XIAOMI_MICRO_VIDEO_JPEG
                        else -> MotionPhotoFormat.GOOGLE_MICRO_VIDEO_V1
                    }
                    return MotionPhotoMetadata(
                        format = format,
                        stillContainer = StillContainerType.JPEG,
                        videoContainer = measured.second,
                        totalLength = source.length,
                        primaryImageSpan = primarySpan,
                        stillSpan = stillSpan,
                        gainMapSpan = gainMapSpan,
                        videoSpan = measured.first,
                        primaryHeaderEnd = header.sosOffset,
                        presentationTimestampUs = xmp.presentationTimestampUs
                    )
                }
            }
        }

        // 3d. Huawei (40B) / Honor (60B) LIVE_ trailer path
        if (huaweiHonor != null && huaweiHonor.videoStartOffset >= stillEnd) {
            val maxVideoEnd = source.length - huaweiHonor.trailerLength
            val measured = IsoBmffScanner.measureVideoSpan(source, huaweiHonor.videoStartOffset, maxVideoEnd)
            if (measured != null) {
                return MotionPhotoMetadata(
                    format = huaweiHonor.format,
                    stillContainer = StillContainerType.JPEG,
                    videoContainer = measured.second,
                    totalLength = source.length,
                    primaryImageSpan = primarySpan,
                    stillSpan = stillSpan,
                    gainMapSpan = gainMapSpan,
                    videoSpan = measured.first,
                    primaryHeaderEnd = header.sosOffset,
                    presentationTimestampUs = xmp?.presentationTimestampUs
                )
            }
        }

        // 3e. Meizu legacy LivePhoto="<originMs>_<movieLen>" XMP path
        val meizuLen = xmp?.meizuLivePhotoLength
        if (meizuLen != null && meizuLen > 16L && meizuLen < source.length) {
            val videoStart = source.length - meizuLen
            if (videoStart >= stillEnd) {
                val measured = IsoBmffScanner.measureVideoSpan(source, videoStart, source.length)
                if (measured != null) {
                    return MotionPhotoMetadata(
                        format = MotionPhotoFormat.MEIZU_LEGACY_JPEG,
                        stillContainer = StillContainerType.JPEG,
                        videoContainer = measured.second,
                        totalLength = source.length,
                        primaryImageSpan = primarySpan,
                        stillSpan = stillSpan,
                        gainMapSpan = gainMapSpan,
                        videoSpan = measured.first,
                        primaryHeaderEnd = header.sosOffset,
                        presentationTimestampUs = xmp.meizuCoverTimeUs ?: xmp.presentationTimestampUs
                    )
                }
            }
        }

        return null
    }

    private fun detectGainMapSpan(
        source: ByteSource,
        primaryEnd: Long,
        xmp: XmpMotionMetadata?
    ): ByteSpan? {
        if (!JpegStructureScanner.isJpegAt(source, primaryEnd)) return null

        val declaredLen = xmp?.gainMapItem?.length
        if (declaredLen != null && declaredLen > 4L && primaryEnd + declaredLen <= source.length) {
            val endMarker = source.readBytes(primaryEnd + declaredLen - 2L, 2)
            if (endMarker.size == 2 && endMarker[0] == 0xFF.toByte() && endMarker[1] == 0xD9.toByte()) {
                return ByteSpan(primaryEnd, declaredLen)
            }
        }

        // Fallback: walk actual secondary JPEG frame boundaries
        val gmEnd = JpegStructureScanner.findJpegFrameEnd(source, primaryEnd)
        if (gmEnd > primaryEnd) {
            return ByteSpan(primaryEnd, gmEnd - primaryEnd)
        }
        return null
    }
}
