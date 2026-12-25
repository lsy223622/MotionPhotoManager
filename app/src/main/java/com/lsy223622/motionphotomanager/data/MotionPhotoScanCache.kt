package com.lsy223622.motionphotomanager.data

import com.lsy223622.motionphotomanager.core.MotionPhotoFormat
import com.lsy223622.motionphotomanager.core.StillContainerType
import com.lsy223622.motionphotomanager.core.VideoContainerType
import java.io.File
import java.nio.charset.StandardCharsets

enum class CachedProbeKind {
    NONE,
    SINGLE_FILE,
    PAIRED_STILL,
    PAIRED_VIDEO
}

data class CachedImageProbe(
    val kind: CachedProbeKind,
    val format: MotionPhotoFormat? = null,
    val stillContainer: StillContainerType = StillContainerType.JPEG,
    val videoContainer: VideoContainerType = VideoContainerType.MP4,
    val stillSizeBytes: Long = 0L,
    val videoStartOffset: Long = -1L,
    val videoSizeBytes: Long = 0L,
    val hasGainMap: Boolean = false,
    val pairingId: String? = null
)

data class CachedVideoProbe(
    val kind: CachedProbeKind,
    val format: MotionPhotoFormat? = null,
    val videoContainer: VideoContainerType = VideoContainerType.MP4,
    val cleanLength: Long = 0L,
    val pairingId: String? = null
)

/**
 * Lightweight persistent TSV cache keyed by `(mediaStoreId, dateModified, size)` so
 * scanning an entire gallery without filename filters stays fast on repeat launches.
 */
class MotionPhotoScanCache(private val cacheFile: File) {
    private data class Key(val id: Long, val dateModified: Long, val size: Long)

    private val imageEntries = LinkedHashMap<Key, CachedImageProbe>()
    private val videoEntries = LinkedHashMap<Key, CachedVideoProbe>()
    private var dirty = false

    fun load() {
        imageEntries.clear()
        videoEntries.clear()
        dirty = false
        if (!cacheFile.isFile) return
        runCatching {
            cacheFile.forEachLine(StandardCharsets.UTF_8) { line ->
                if (line.isBlank() || line.startsWith("#")) return@forEachLine
                val parts = line.split('\t')
                when (parts.firstOrNull()) {
                    "I" -> parseImageLine(parts)
                    "V" -> parseVideoLine(parts)
                }
            }
        }
    }

    fun save() {
        if (!dirty) return
        runCatching {
            cacheFile.parentFile?.mkdirs()
            val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tmp.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
                writer.write("# MotionPhotoScanCache v1\n")
                for ((k, v) in imageEntries) {
                    writer.write(
                        listOf(
                            "I",
                            k.id.toString(),
                            k.dateModified.toString(),
                            k.size.toString(),
                            v.kind.name,
                            v.format?.name.orEmpty(),
                            v.stillContainer.name,
                            v.videoContainer.name,
                            v.stillSizeBytes.toString(),
                            v.videoStartOffset.toString(),
                            v.videoSizeBytes.toString(),
                            if (v.hasGainMap) "1" else "0",
                            sanitizeField(v.pairingId)
                        ).joinToString("\t")
                    )
                    writer.newLine()
                }
                for ((k, v) in videoEntries) {
                    writer.write(
                        listOf(
                            "V",
                            k.id.toString(),
                            k.dateModified.toString(),
                            k.size.toString(),
                            v.kind.name,
                            v.format?.name.orEmpty(),
                            v.videoContainer.name,
                            v.cleanLength.toString(),
                            sanitizeField(v.pairingId)
                        ).joinToString("\t")
                    )
                    writer.newLine()
                }
            }
            if (!tmp.renameTo(cacheFile)) {
                tmp.copyTo(cacheFile, overwrite = true)
                tmp.delete()
            }
            dirty = false
        }
    }

    fun getImage(id: Long, dateModified: Long, size: Long): CachedImageProbe? =
        imageEntries[Key(id, dateModified, size)]

    fun putNegativeImage(id: Long, dateModified: Long, size: Long) {
        imageEntries[Key(id, dateModified, size)] = CachedImageProbe(kind = CachedProbeKind.NONE)
        dirty = true
    }

    fun putPositiveImage(id: Long, dateModified: Long, size: Long, entry: CachedImageProbe) {
        imageEntries[Key(id, dateModified, size)] = entry
        dirty = true
    }

    fun getVideo(id: Long, dateModified: Long, size: Long): CachedVideoProbe? =
        videoEntries[Key(id, dateModified, size)]

    fun putNegativeVideo(id: Long, dateModified: Long, size: Long) {
        videoEntries[Key(id, dateModified, size)] = CachedVideoProbe(kind = CachedProbeKind.NONE)
        dirty = true
    }

    fun putPairedVideo(id: Long, dateModified: Long, size: Long, entry: CachedVideoProbe) {
        videoEntries[Key(id, dateModified, size)] = entry
        dirty = true
    }

    fun pruneMissing(validImageIds: Set<Long>, validVideoIds: Set<Long>?) {
        val imgRemoved = imageEntries.keys.removeIf { it.id !in validImageIds }
        val vidRemoved = if (validVideoIds != null) {
            videoEntries.keys.removeIf { it.id !in validVideoIds }
        } else {
            false
        }
        if (imgRemoved || vidRemoved) dirty = true
    }

    private fun parseImageLine(parts: List<String>) {
        if (parts.size < 13) return
        val id = parts[1].toLongOrNull() ?: return
        val modified = parts[2].toLongOrNull() ?: return
        val size = parts[3].toLongOrNull() ?: return
        val kind = runCatching { CachedProbeKind.valueOf(parts[4]) }.getOrNull() ?: return
        val format = parts[5].takeIf { it.isNotEmpty() }?.let { runCatching { MotionPhotoFormat.valueOf(it) }.getOrNull() }
        val stillContainer = runCatching { StillContainerType.valueOf(parts[6]) }.getOrDefault(StillContainerType.JPEG)
        val videoContainer = runCatching { VideoContainerType.valueOf(parts[7]) }.getOrDefault(VideoContainerType.MP4)
        val stillSize = parts[8].toLongOrNull() ?: 0L
        val videoStart = parts[9].toLongOrNull() ?: -1L
        val videoSize = parts[10].toLongOrNull() ?: 0L
        val hasGainMap = parts[11] == "1"
        val pairingId = parts[12].takeIf { it.isNotEmpty() }
        imageEntries[Key(id, modified, size)] = CachedImageProbe(
            kind = kind,
            format = format,
            stillContainer = stillContainer,
            videoContainer = videoContainer,
            stillSizeBytes = stillSize,
            videoStartOffset = videoStart,
            videoSizeBytes = videoSize,
            hasGainMap = hasGainMap,
            pairingId = pairingId
        )
    }

    private fun parseVideoLine(parts: List<String>) {
        if (parts.size < 9) return
        val id = parts[1].toLongOrNull() ?: return
        val modified = parts[2].toLongOrNull() ?: return
        val size = parts[3].toLongOrNull() ?: return
        val kind = runCatching { CachedProbeKind.valueOf(parts[4]) }.getOrNull() ?: return
        val format = parts[5].takeIf { it.isNotEmpty() }?.let { runCatching { MotionPhotoFormat.valueOf(it) }.getOrNull() }
        val videoContainer = runCatching { VideoContainerType.valueOf(parts[6]) }.getOrDefault(VideoContainerType.MP4)
        val cleanLength = parts[7].toLongOrNull() ?: 0L
        val pairingId = parts[8].takeIf { it.isNotEmpty() }
        videoEntries[Key(id, modified, size)] = CachedVideoProbe(
            kind = kind,
            format = format,
            videoContainer = videoContainer,
            cleanLength = cleanLength,
            pairingId = pairingId
        )
    }

    private fun sanitizeField(value: String?): String =
        value?.replace('\t', ' ')?.replace('\n', ' ')?.replace('\r', ' ').orEmpty()
}
