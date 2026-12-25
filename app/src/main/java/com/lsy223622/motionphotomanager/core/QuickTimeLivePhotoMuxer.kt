package com.lsy223622.motionphotomanager.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

enum class MuxResult {
    OK,
    UNSUPPORTED_CODEC,
    FAILED
}

/**
 * Pure-Kotlin lossless MP4/MOV -> iOS-conformant QuickTime Live Photo `.MOV` remuxer.
 * Zero video/audio re-encoding: copies compressed `mdat` bytes verbatim while adapting
 * container atoms for Apple AVFoundation / Photos compatibility:
 * - `ftyp` major brand `"qt  "`
 * - Shifts `stco` / `co64` chunk offsets across all media tracks
 * - Relabels HEVC `hev1` sample entries to `hvc1` (when `hvcC` is present)
 * - Converts ISO MP4 v0 `mp4a` (`esds`) audio entries into QuickTime `SoundSampleEntry` v1 (`wave` box)
 * - Normalizes `hdlr` (`mhlr` / `dhlr`) and `dinf/dref` (`alis`)
 * - Appends iPhone-exact `mebx` `com.apple.quicktime.still-image-time` track (`elst` + 9B sample)
 * - Writes movie-level `moov/meta` (`hdlr("mdta")`, `keys`, `ilst`) with `com.apple.quicktime.content.identifier`
 */
object QuickTimeLivePhotoMuxer {
    private const val STREAM_BUFFER_SIZE = 64 * 1024
    private const val KEY_CONTENT_ID = "com.apple.quicktime.content.identifier"
    private const val KEY_STILL_IMAGE_TIME = "com.apple.quicktime.still-image-time"

    private val ALLOWED_VIDEO_CODECS = setOf("avc1", "hvc1", "hev1")
    private val ALLOWED_AUDIO_CODECS = setOf("mp4a", "lpcm", "sowt", "twos")

    // Exact 9-byte QuickTime mebx still-image-time sample (verified against real iPhone 15 .MOV):
    // [4B size=9][4B local_key_id=1][1B int8 value=0xFF (-1)]
    private val STILL_IMAGE_TIME_SAMPLE = byteArrayOf(
        0x00, 0x00, 0x00, 0x09,
        0x00, 0x00, 0x00, 0x01,
        0xFF.toByte()
    )

    private data class RawBox(
        val type: String,
        val bytes: ByteArray
    )

    private data class MdatMapping(
        val oldRelPayloadStart: Long,
        val oldRelPayloadEnd: Long,
        val newAbsPayloadStart: Long
    )

    fun remuxToAppleLiveMov(
        source: ByteSource,
        videoSpan: ByteSpan,
        contentIdentifier: String,
        stillImageTimeUs: Long?,
        output: OutputStream
    ): MuxResult {
        if (videoSpan.length <= 16L || videoSpan.endExclusive > source.length) return MuxResult.FAILED

        val topBoxes = IsoBmffScanner.listTopLevelBoxes(source, videoSpan.start, videoSpan.endExclusive)
        if (topBoxes.isEmpty()) return MuxResult.FAILED
        if (topBoxes.any { it.type == "moof" }) return MuxResult.UNSUPPORTED_CODEC

        val moovBox = topBoxes.firstOrNull { it.type == "moov" } ?: return MuxResult.FAILED
        val mdatBoxes = topBoxes.filter { it.type == "mdat" && it.payloadSize > 0L }
        if (mdatBoxes.isEmpty() || moovBox.size > 16L * 1024L * 1024L) return MuxResult.FAILED

        val moovBytes = source.readBytes(moovBox.offset, moovBox.size.toInt())
        if (moovBytes.size != moovBox.size.toInt()) return MuxResult.FAILED

        // Build QuickTime ftyp (20 bytes)
        val ftypBytes = ByteArrayOutputStream(20).apply {
            writeU32(this, 20L)
            write("ftyp".toByteArray(StandardCharsets.US_ASCII))
            write("qt  ".toByteArray(StandardCharsets.US_ASCII))
            writeU32(this, 0L)
            write("qt  ".toByteArray(StandardCharsets.US_ASCII))
        }.toByteArray()

        val totalMediaPayload = mdatBoxes.sumOf { it.payloadSize }
        val totalOutMdatPayload = totalMediaPayload + STILL_IMAGE_TIME_SAMPLE.size.toLong()
        val use64BitMdat = (8L + totalOutMdatPayload) > 0xFFFF_FFFFL
        val outMdatHeaderLen = if (use64BitMdat) 16L else 8L
        val outMdatDataStart = ftypBytes.size.toLong() + outMdatHeaderLen

        // Compute exact old-relative -> new-absolute offset mappings for every source mdat
        val mdatMappings = mutableListOf<MdatMapping>()
        var outPayloadCursor = outMdatDataStart
        for (mb in mdatBoxes) {
            val oldRelStart = mb.payloadOffset - videoSpan.start
            val oldRelEnd = mb.endExclusive - videoSpan.start
            mdatMappings.add(MdatMapping(oldRelStart, oldRelEnd, outPayloadCursor))
            outPayloadCursor += mb.payloadSize
        }
        val stillSampleAbsOffset = outPayloadCursor

        // Parse & rewrite moov children
        val moovChildren = parseChildBoxes(moovBytes, 8, moovBytes.size)
        val origMvhd = moovChildren.firstOrNull { it.type == "mvhd" }?.bytes ?: return MuxResult.FAILED
        val movieTiming = parseMvhdTiming(origMvhd) ?: return MuxResult.FAILED

        val newMoovChildren = mutableListOf<ByteArray>()
        var hasVideoTrack = false
        var maxTrackId = 0

        for (child in moovChildren) {
            when (child.type) {
                "mvhd" -> Unit // added at index 0 after computing nextTrackId
                "trak" -> {
                    val handlerType = findTrackHandlerType(child.bytes)
                    if (handlerType != "vide" && handlerType != "soun") {
                        // Drop old meta/text/tmcd tracks; we emit a clean Apple mebx track
                        continue
                    }
                    val trackId = parseTrackId(child.bytes)
                    if (trackId > maxTrackId) maxTrackId = trackId

                    val adaptedResult = adaptMediaTrack(child.bytes, handlerType, mdatMappings)
                    if (adaptedResult.first != MuxResult.OK) {
                        return adaptedResult.first
                    }
                    if (handlerType == "vide") hasVideoTrack = true
                    newMoovChildren.add(adaptedResult.second!!)
                }
                "meta", "udta", "uuid", "mvex" -> Unit // replaced / stripped
                else -> newMoovChildren.add(child.bytes)
            }
        }

        if (!hasVideoTrack) return MuxResult.FAILED

        // Build clean Apple still-image-time `mebx` timed metadata track
        val metaTrackId = maxTrackId + 1
        val stillTicks = computeStillImageTicks(movieTiming, stillImageTimeUs)
        val mebxTrack = buildStillImageTimeTrack(
            trackId = metaTrackId,
            movieTimescale = movieTiming.timescale,
            stillTimeTicks = stillTicks,
            sampleAbsOffset = stillSampleAbsOffset
        )
        newMoovChildren.add(mebxTrack)

        // Build movie-level QuickTime `moov/meta` with `com.apple.quicktime.content.identifier`
        val movieMeta = buildMovieMetaBox(contentIdentifier)
        newMoovChildren.add(movieMeta)

        // Update mvhd.next_track_id and prepend mvhd
        val updatedMvhd = updateMvhdNextTrackId(origMvhd, metaTrackId + 1)
        val moovBody = ByteArrayOutputStream()
        moovBody.write(updatedMvhd)
        for (c in newMoovChildren) moovBody.write(c)
        val newMoovBytes = IsoBmffVideoCleaner.buildBox("moov", moovBody.toByteArray())

        // Write final QuickTime .MOV: [ftyp("qt  ")] + [mdat] + [moov]
        output.write(ftypBytes)
        if (!use64BitMdat) {
            val hdr = ByteArray(8)
            writeU32BE(hdr, 0, 8L + totalOutMdatPayload)
            System.arraycopy("mdat".toByteArray(StandardCharsets.US_ASCII), 0, hdr, 4, 4)
            output.write(hdr)
        } else {
            val hdr = ByteArray(16)
            writeU32BE(hdr, 0, 1L)
            System.arraycopy("mdat".toByteArray(StandardCharsets.US_ASCII), 0, hdr, 4, 4)
            writeU64BE(hdr, 8, 16L + totalOutMdatPayload)
            output.write(hdr)
        }
        for (mb in mdatBoxes) {
            if (!copySpan(source, mb.payloadOffset, mb.payloadSize, output)) return MuxResult.FAILED
        }
        output.write(STILL_IMAGE_TIME_SAMPLE)
        output.write(newMoovBytes)
        return MuxResult.OK
    }

    private fun adaptMediaTrack(
        trakBytes: ByteArray,
        handlerType: String,
        mdatMappings: List<MdatMapping>
    ): Pair<MuxResult, ByteArray?> {
        val children = parseChildBoxes(trakBytes, 8, trakBytes.size)
        val out = ByteArrayOutputStream()
        for (c in children) {
            when (c.type) {
                "mdia" -> {
                    val res = adaptMdia(c.bytes, handlerType, mdatMappings)
                    if (res.first != MuxResult.OK) return res
                    out.write(res.second!!)
                }
                "meta", "uuid" -> Unit // strip vendor/track-level meta
                else -> out.write(c.bytes)
            }
        }
        return MuxResult.OK to IsoBmffVideoCleaner.buildBox("trak", out.toByteArray())
    }

    private fun adaptMdia(
        mdiaBytes: ByteArray,
        handlerType: String,
        mdatMappings: List<MdatMapping>
    ): Pair<MuxResult, ByteArray?> {
        val children = parseChildBoxes(mdiaBytes, 8, mdiaBytes.size)
        val out = ByteArrayOutputStream()
        for (c in children) {
            when (c.type) {
                "hdlr" -> out.write(normalizeMediaHdlr(c.bytes, handlerType))
                "minf" -> {
                    val res = adaptMinf(c.bytes, handlerType, mdatMappings)
                    if (res.first != MuxResult.OK) return res
                    out.write(res.second!!)
                }
                else -> out.write(c.bytes)
            }
        }
        return MuxResult.OK to IsoBmffVideoCleaner.buildBox("mdia", out.toByteArray())
    }

    private fun adaptMinf(
        minfBytes: ByteArray,
        handlerType: String,
        mdatMappings: List<MdatMapping>
    ): Pair<MuxResult, ByteArray?> {
        val children = parseChildBoxes(minfBytes, 8, minfBytes.size)
        val out = ByteArrayOutputStream()
        var wroteDataHdlr = false
        for (c in children) {
            when (c.type) {
                "hdlr" -> {
                    out.write(buildDataHdlrAlis())
                    wroteDataHdlr = true
                }
                "dinf" -> {
                    if (!wroteDataHdlr) {
                        out.write(buildDataHdlrAlis())
                        wroteDataHdlr = true
                    }
                    out.write(buildQuickTimeDinfAlis())
                }
                "stbl" -> {
                    val res = adaptStbl(c.bytes, handlerType, mdatMappings)
                    if (res.first != MuxResult.OK) return res
                    out.write(res.second!!)
                }
                else -> out.write(c.bytes)
            }
        }
        return MuxResult.OK to IsoBmffVideoCleaner.buildBox("minf", out.toByteArray())
    }

    private fun adaptStbl(
        stblBytes: ByteArray,
        handlerType: String,
        mdatMappings: List<MdatMapping>
    ): Pair<MuxResult, ByteArray?> {
        val children = parseChildBoxes(stblBytes, 8, stblBytes.size)
        val out = ByteArrayOutputStream()
        for (c in children) {
            when (c.type) {
                "stsd" -> {
                    val res = adaptStsd(c.bytes, handlerType)
                    if (res.first != MuxResult.OK) return res
                    out.write(res.second!!)
                }
                "stco" -> out.write(shiftStco(c.bytes, mdatMappings))
                "co64" -> out.write(shiftCo64(c.bytes, mdatMappings))
                else -> out.write(c.bytes)
            }
        }
        return MuxResult.OK to IsoBmffVideoCleaner.buildBox("stbl", out.toByteArray())
    }

    private fun adaptStsd(stsdBytes: ByteArray, handlerType: String): Pair<MuxResult, ByteArray?> {
        if (stsdBytes.size < 24) return MuxResult.FAILED to null
        val entryCount = readU32BE(stsdBytes, 12).toInt()
        if (entryCount <= 0) return MuxResult.FAILED to null

        val entries = parseChildBoxes(stsdBytes, 16, stsdBytes.size)
        if (entries.isEmpty()) return MuxResult.FAILED to null

        val body = ByteArrayOutputStream()
        body.write(stsdBytes, 8, 8) // version/flags + entry_count

        for (entry in entries) {
            if (handlerType == "vide") {
                if (entry.type !in ALLOWED_VIDEO_CODECS) return MuxResult.UNSUPPORTED_CODEC to null
                val patched = entry.bytes.copyOf()
                if (entry.type == "hev1") {
                    // Relabel hev1 -> hvc1 for Apple AVFoundation compatibility when hvcC is present
                    if (containsAscii(patched, "hvcC")) {
                        patched[4] = 'h'.code.toByte()
                        patched[5] = 'v'.code.toByte()
                        patched[6] = 'c'.code.toByte()
                        patched[7] = '1'.code.toByte()
                    }
                }
                body.write(patched)
            } else {
                if (entry.type !in ALLOWED_AUDIO_CODECS) return MuxResult.UNSUPPORTED_CODEC to null
                if (entry.type == "mp4a") {
                    body.write(adaptMp4aToQuickTimeV1(entry.bytes))
                } else {
                    body.write(entry.bytes)
                }
            }
        }
        return MuxResult.OK to IsoBmffVideoCleaner.buildBox("stsd", body.toByteArray())
    }

    /**
     * Converts ISO MP4 `AudioSampleEntry` v0 (`mp4a` with direct `esds` child) into QuickTime
     * `SoundSampleEntry` v1 wrapping `frma("mp4a") + mp4a(0) + esds + 8B terminator` inside `wave`.
     * Leaves existing QuickTime v1/v2 `mp4a` entries intact.
     */
    private fun adaptMp4aToQuickTimeV1(entryBytes: ByteArray): ByteArray {
        if (entryBytes.size < 36) return entryBytes
        val version = readU16BE(entryBytes, 16)
        if (version >= 1 && containsAscii(entryBytes, "wave")) {
            return entryBytes
        }

        val childBoxes = parseChildBoxes(entryBytes, 36, entryBytes.size)
        val esdsBox = childBoxes.firstOrNull { it.type == "esds" }?.bytes ?: return entryBytes
        val extraBoxes = childBoxes.filterNot { it.type == "esds" || it.type == "wave" }

        val dataRefIdx = readU16BE(entryBytes, 14)
        val channelCount = readU16BE(entryBytes, 24)
        val sampleSize = readU16BE(entryBytes, 26).takeIf { it > 0 } ?: 16
        val sampleRateFixed = readU32BE(entryBytes, 32)

        val frma = IsoBmffVideoCleaner.buildBox("frma", "mp4a".toByteArray(StandardCharsets.US_ASCII))
        val mp4aAtom = IsoBmffVideoCleaner.buildBox("mp4a", ByteArray(4))
        val terminator = byteArrayOf(0, 0, 0, 8, 0, 0, 0, 0)
        val waveBody = ByteArrayOutputStream().apply {
            write(frma)
            write(mp4aAtom)
            write(esdsBox)
            write(terminator)
        }.toByteArray()
        val waveBox = IsoBmffVideoCleaner.buildBox("wave", waveBody)

        val body = ByteArrayOutputStream().apply {
            write(ByteArray(6))                      // reserved
            writeU16(this, dataRefIdx)               // data_reference_index
            writeU16(this, 1)                        // QuickTime SoundSampleEntry version = 1
            writeU16(this, 0)                        // revision_level
            writeU32(this, 0L)                       // vendor
            writeU16(this, channelCount)             // channelcount
            writeU16(this, sampleSize)               // samplesize
            writeU16(this, 0xFFFE)                   // compression_id = -2 (variable/compressed)
            writeU16(this, 0)                        // packet_size
            writeU32(this, sampleRateFixed)          // samplerate (16.16 fixed point)
            // SoundSampleEntry v1 extra 16 bytes
            writeU32(this, 1024L)                    // samples_per_packet (AAC-LC)
            writeU32(this, 0L)                       // bytes_per_packet
            writeU32(this, 0L)                       // bytes_per_frame
            writeU32(this, 2L)                       // bytes_per_sample
            write(waveBox)
            for (extra in extraBoxes) write(extra.bytes)
        }.toByteArray()
        return IsoBmffVideoCleaner.buildBox("mp4a", body)
    }

    private fun shiftStco(stcoBytes: ByteArray, mappings: List<MdatMapping>): ByteArray {
        if (stcoBytes.size < 16) return stcoBytes
        val count = readU32BE(stcoBytes, 12).toInt()
        val newOffsets = LongArray(count)
        var needCo64 = false
        for (i in 0 until count) {
            val pos = 16 + i * 4
            if (pos + 4 > stcoBytes.size) break
            val oldOff = readU32BE(stcoBytes, pos)
            val mapped = mapOffset(oldOff, mappings)
            newOffsets[i] = mapped
            if (mapped > 0xFFFF_FFFFL) needCo64 = true
        }
        return if (!needCo64) {
            val patched = stcoBytes.copyOf()
            for (i in 0 until count) {
                val pos = 16 + i * 4
                if (pos + 4 > patched.size) break
                writeU32BE(patched, pos, newOffsets[i])
            }
            patched
        } else {
            val body = ByteArrayOutputStream(8 + count * 8)
            body.write(stcoBytes, 8, 8)
            for (off in newOffsets) {
                val b = ByteArray(8); writeU64BE(b, 0, off); body.write(b)
            }
            IsoBmffVideoCleaner.buildBox("co64", body.toByteArray())
        }
    }

    private fun shiftCo64(co64Bytes: ByteArray, mappings: List<MdatMapping>): ByteArray {
        if (co64Bytes.size < 16) return co64Bytes
        val patched = co64Bytes.copyOf()
        val count = readU32BE(patched, 12).toInt()
        for (i in 0 until count) {
            val pos = 16 + i * 8
            if (pos + 8 > patched.size) break
            val oldOff = IsoBmffScanner.readInt64BE(patched, pos)
            writeU64BE(patched, pos, mapOffset(oldOff, mappings))
        }
        return patched
    }

    private fun mapOffset(oldRelOffset: Long, mappings: List<MdatMapping>): Long {
        for (m in mappings) {
            if (oldRelOffset >= m.oldRelPayloadStart && oldRelOffset <= m.oldRelPayloadEnd) {
                return m.newAbsPayloadStart + (oldRelOffset - m.oldRelPayloadStart)
            }
        }
        val first = mappings.first()
        return oldRelOffset + (first.newAbsPayloadStart - first.oldRelPayloadStart)
    }

    private fun normalizeMediaHdlr(hdlrBytes: ByteArray, handlerType: String): ByteArray {
        val body = ByteArrayOutputStream().apply {
            writeU32(this, 0L) // version/flags
            write("mhlr".toByteArray(StandardCharsets.US_ASCII))
            write(handlerType.toByteArray(StandardCharsets.US_ASCII))
            write(ByteArray(12)) // reserved
            val name = if (handlerType == "vide") "Core Media Video" else "Core Media Audio"
            write(name.length)
            write(name.toByteArray(StandardCharsets.US_ASCII))
        }.toByteArray()
        return IsoBmffVideoCleaner.buildBox("hdlr", body)
    }

    private fun buildDataHdlrAlis(): ByteArray {
        val body = ByteArrayOutputStream().apply {
            writeU32(this, 0L)
            write("dhlr".toByteArray(StandardCharsets.US_ASCII))
            write("alis".toByteArray(StandardCharsets.US_ASCII))
            write(ByteArray(12))
            val name = "Core Media Data Handler"
            write(name.length)
            write(name.toByteArray(StandardCharsets.US_ASCII))
        }.toByteArray()
        return IsoBmffVideoCleaner.buildBox("hdlr", body)
    }

    private fun buildQuickTimeDinfAlis(): ByteArray {
        val alis = IsoBmffVideoCleaner.buildBox("alis", byteArrayOf(0, 0, 0, 1))
        val drefBody = ByteArrayOutputStream().apply {
            writeU32(this, 0L) // version/flags
            writeU32(this, 1L) // entry_count = 1
            write(alis)
        }.toByteArray()
        return IsoBmffVideoCleaner.buildBox("dinf", IsoBmffVideoCleaner.buildBox("dref", drefBody))
    }

    /**
     * Builds an iPhone-conformant `mebx` timed metadata track carrying `com.apple.quicktime.still-image-time`,
     * positioned at [stillTimeTicks] via `edts/elst`.
     */
    private fun buildStillImageTimeTrack(
        trackId: Int,
        movieTimescale: Long,
        stillTimeTicks: Long,
        sampleAbsOffset: Long
    ): ByteArray {
        val tkhdBody = ByteArrayOutputStream(84).apply {
            writeU32(this, 0x0000000FL) // version 0, flags = enabled|in_movie|in_preview|in_poster
            writeU32(this, 0L)          // creation_time
            writeU32(this, 0L)          // modification_time
            writeU32(this, trackId.toLong())
            writeU32(this, 0L)          // reserved
            writeU32(this, (stillTimeTicks + 1L).coerceAtLeast(1L)) // duration
            write(ByteArray(8))         // reserved
            writeU16(this, 0)           // layer
            writeU16(this, 0)           // alternate_group
            writeU16(this, 0)           // volume
            writeU16(this, 0)           // reserved
            // Unity matrix (36 bytes)
            writeU32(this, 0x00010000L); writeU32(this, 0L); writeU32(this, 0L)
            writeU32(this, 0L); writeU32(this, 0x00010000L); writeU32(this, 0L)
            writeU32(this, 0L); writeU32(this, 0L); writeU32(this, 0x40000000L)
            writeU32(this, 0L)          // width
            writeU32(this, 0L)          // height
        }.toByteArray()
        val tkhd = IsoBmffVideoCleaner.buildBox("tkhd", tkhdBody)

        // edts/elst: if stillTimeTicks > 0, empty edit [stillTimeTicks, -1] + marker edit [1, 0]
        val elstBody = ByteArrayOutputStream().apply {
            writeU32(this, 0L)
            if (stillTimeTicks > 0L) {
                writeU32(this, 2L)
                writeU32(this, stillTimeTicks)
                writeU32(this, 0xFFFF_FFFFL) // -1 (empty edit)
                writeU32(this, 0x00010000L)  // 1.0 rate
                writeU32(this, 1L)
                writeU32(this, 0L)
                writeU32(this, 0x00010000L)
            } else {
                writeU32(this, 1L)
                writeU32(this, 1L)
                writeU32(this, 0L)
                writeU32(this, 0x00010000L)
            }
        }.toByteArray()
        val edts = IsoBmffVideoCleaner.buildBox("edts", IsoBmffVideoCleaner.buildBox("elst", elstBody))

        val mdhdBody = ByteArrayOutputStream(24).apply {
            writeU32(this, 0L)
            writeU32(this, 0L)
            writeU32(this, 0L)
            writeU32(this, movieTimescale.coerceAtLeast(1L))
            writeU32(this, 1L) // 1 tick sample duration
            writeU16(this, 0x55C4) // und
            writeU16(this, 0)
        }.toByteArray()
        val mdhd = IsoBmffVideoCleaner.buildBox("mdhd", mdhdBody)

        val hdlrBody = ByteArrayOutputStream().apply {
            writeU32(this, 0L)
            write("mhlr".toByteArray(StandardCharsets.US_ASCII))
            write("meta".toByteArray(StandardCharsets.US_ASCII))
            write(ByteArray(12))
            val name = "Core Media Metadata"
            write(name.length)
            write(name.toByteArray(StandardCharsets.US_ASCII))
        }.toByteArray()
        val hdlr = IsoBmffVideoCleaner.buildBox("hdlr", hdlrBody)

        // gmhd -> gmin (standard QuickTime generic media header)
        val gminBody = ByteArrayOutputStream(16).apply {
            writeU32(this, 0L)
            writeU16(this, 0x0040) // graphics mode
            writeU16(this, 0x8000); writeU16(this, 0x8000); writeU16(this, 0x8000) // opcolor
            writeU16(this, 0)      // balance
            writeU16(this, 0)      // reserved
        }.toByteArray()
        val gmhd = IsoBmffVideoCleaner.buildBox("gmhd", IsoBmffVideoCleaner.buildBox("gmin", gminBody))

        // stsd -> mebx -> keys -> entry(1: keyd="mdta"+KEY_STILL_IMAGE_TIME, dtyp=0x41 signed int8)
        val keyd = IsoBmffVideoCleaner.buildBox(
            "keyd",
            ("mdta" + KEY_STILL_IMAGE_TIME).toByteArray(StandardCharsets.US_ASCII)
        )
        val dtyp = IsoBmffVideoCleaner.buildBox(
            "dtyp",
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0x41) // namespace=0, type=65 (BE signed 8-bit int)
        )
        val keyItemBody = keyd + dtyp
        val keyItem = ByteArrayOutputStream(8 + keyItemBody.size).apply {
            writeU32(this, (8 + keyItemBody.size).toLong())
            writeU32(this, 1L) // local key ID = 1
            write(keyItemBody)
        }.toByteArray()
        val keysBox = IsoBmffVideoCleaner.buildBox("keys", keyItem)
        val mebxBody = ByteArrayOutputStream(8 + keysBox.size).apply {
            write(ByteArray(6))
            writeU16(this, 1) // data_reference_index
            write(keysBox)
        }.toByteArray()
        val mebx = IsoBmffVideoCleaner.buildBox("mebx", mebxBody)
        val stsdBody = ByteArrayOutputStream(8 + mebx.size).apply {
            writeU32(this, 0L)
            writeU32(this, 1L)
            write(mebx)
        }.toByteArray()
        val stsd = IsoBmffVideoCleaner.buildBox("stsd", stsdBody)

        val stts = IsoBmffVideoCleaner.buildBox(
            "stts",
            ByteArrayOutputStream(16).apply {
                writeU32(this, 0L); writeU32(this, 1L); writeU32(this, 1L); writeU32(this, 1L)
            }.toByteArray()
        )
        val stsc = IsoBmffVideoCleaner.buildBox(
            "stsc",
            ByteArrayOutputStream(20).apply {
                writeU32(this, 0L); writeU32(this, 1L); writeU32(this, 1L); writeU32(this, 1L); writeU32(this, 1L)
            }.toByteArray()
        )
        val stsz = IsoBmffVideoCleaner.buildBox(
            "stsz",
            ByteArrayOutputStream(16).apply {
                writeU32(this, 0L)
                writeU32(this, STILL_IMAGE_TIME_SAMPLE.size.toLong())
                writeU32(this, 1L)
            }.toByteArray()
        )
        val chunkOffsetBox = if (sampleAbsOffset <= 0xFFFF_FFFFL) {
            IsoBmffVideoCleaner.buildBox(
                "stco",
                ByteArrayOutputStream(12).apply {
                    writeU32(this, 0L); writeU32(this, 1L); writeU32(this, sampleAbsOffset)
                }.toByteArray()
            )
        } else {
            IsoBmffVideoCleaner.buildBox(
                "co64",
                ByteArrayOutputStream(16).apply {
                    writeU32(this, 0L); writeU32(this, 1L)
                    val b = ByteArray(8); writeU64BE(b, 0, sampleAbsOffset); write(b)
                }.toByteArray()
            )
        }

        val stbl = IsoBmffVideoCleaner.buildBox("stbl", stsd + stts + stsc + stsz + chunkOffsetBox)
        val minf = IsoBmffVideoCleaner.buildBox("minf", gmhd + buildDataHdlrAlis() + buildQuickTimeDinfAlis() + stbl)
        val mdia = IsoBmffVideoCleaner.buildBox("mdia", mdhd + hdlr + minf)
        return IsoBmffVideoCleaner.buildBox("trak", tkhd + edts + mdia)
    }

    private fun buildMovieMetaBox(contentIdentifier: String): ByteArray {
        val hdlr = IsoBmffVideoCleaner.buildBox(
            "hdlr",
            ByteArrayOutputStream(26).apply {
                writeU32(this, 0L)
                writeU32(this, 0L)
                write("mdta".toByteArray(StandardCharsets.US_ASCII))
                write(ByteArray(12))
                write(0)
            }.toByteArray()
        )

        val keyPayload = KEY_CONTENT_ID.toByteArray(StandardCharsets.US_ASCII)
        val keyEntry = ByteArrayOutputStream(8 + keyPayload.size).apply {
            writeU32(this, (8 + keyPayload.size).toLong())
            write("mdta".toByteArray(StandardCharsets.US_ASCII))
            write(keyPayload)
        }.toByteArray()
        val keys = IsoBmffVideoCleaner.buildBox(
            "keys",
            ByteArrayOutputStream(8 + keyEntry.size).apply {
                writeU32(this, 0L)
                writeU32(this, 1L)
                write(keyEntry)
            }.toByteArray()
        )

        val uuidBytes = contentIdentifier.toByteArray(StandardCharsets.UTF_8)
        val dataBox = IsoBmffVideoCleaner.buildBox(
            "data",
            ByteArrayOutputStream(8 + uuidBytes.size).apply {
                writeU32(this, 1L) // UTF-8
                writeU32(this, 0L) // locale
                write(uuidBytes)
            }.toByteArray()
        )
        val ilstItem = ByteArrayOutputStream(8 + dataBox.size).apply {
            writeU32(this, (8 + dataBox.size).toLong())
            writeU32(this, 1L) // 1-based key index
            write(dataBox)
        }.toByteArray()
        val ilst = IsoBmffVideoCleaner.buildBox("ilst", ilstItem)

        // QuickTime movie-level meta box (plain container without extra 4B version/flags, matching iPhone 15 .MOV)
        return IsoBmffVideoCleaner.buildBox("meta", hdlr + keys + ilst)
    }

    private fun computeStillImageTicks(timing: MovieTiming, stillImageTimeUs: Long?): Long {
        if (timing.timescale <= 0L || timing.duration <= 0L) return 0L
        if (stillImageTimeUs == null || stillImageTimeUs < 0L) {
            return timing.duration / 2L
        }
        val ticks = (stillImageTimeUs * timing.timescale) / 1_000_000L
        return ticks.coerceIn(0L, (timing.duration - 1L).coerceAtLeast(0L))
    }

    private fun parseMvhdTiming(mvhd: ByteArray): MovieTiming? {
        if (mvhd.size < 28) return null
        val ver = mvhd[8].toInt() and 0xFF
        return if (ver == 1) {
            if (mvhd.size < 40) return null
            MovieTiming(readU32BE(mvhd, 28), IsoBmffScanner.readInt64BE(mvhd, 32))
        } else {
            MovieTiming(readU32BE(mvhd, 20), readU32BE(mvhd, 24))
        }
    }

    private fun updateMvhdNextTrackId(mvhd: ByteArray, nextTrackId: Int): ByteArray {
        val copy = mvhd.copyOf()
        if (copy.size >= 4) {
            writeU32BE(copy, copy.size - 4, nextTrackId.toLong())
        }
        return copy
    }

    private fun parseTrackId(trak: ByteArray): Int {
        val tkhd = parseChildBoxes(trak, 8, trak.size).firstOrNull { it.type == "tkhd" }?.bytes ?: return 0
        if (tkhd.size < 24) return 0
        val ver = tkhd[8].toInt() and 0xFF
        return if (ver == 1 && tkhd.size >= 32) {
            readU32BE(tkhd, 28).toInt()
        } else {
            readU32BE(tkhd, 20).toInt()
        }
    }

    private fun findTrackHandlerType(trak: ByteArray): String? {
        val mdia = parseChildBoxes(trak, 8, trak.size).firstOrNull { it.type == "mdia" }?.bytes ?: return null
        val hdlr = parseChildBoxes(mdia, 8, mdia.size).firstOrNull { it.type == "hdlr" }?.bytes ?: return null
        if (hdlr.size < 20) return null
        return String(hdlr, 16, 4, StandardCharsets.US_ASCII)
    }

    private fun parseChildBoxes(buf: ByteArray, start: Int, end: Int): List<RawBox> {
        val list = mutableListOf<RawBox>()
        var pos = start
        while (pos + 8 <= end) {
            val sz = readU32BE(buf, pos).toInt()
            if (sz < 8 || pos + sz > end) break
            val type = String(buf, pos + 4, 4, StandardCharsets.US_ASCII)
            list.add(RawBox(type, buf.copyOfRange(pos, pos + sz)))
            pos += sz
        }
        return list
    }

    private fun copySpan(source: ByteSource, start: Long, length: Long, output: OutputStream): Boolean {
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        var pos = start
        var remaining = length
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = source.readAt(pos, buf, 0, toRead)
            if (read <= 0) return false
            output.write(buf, 0, read)
            pos += read.toLong()
            remaining -= read.toLong()
        }
        return true
    }

    private fun containsAscii(buf: ByteArray, needle: String): Boolean {
        val n = needle.toByteArray(StandardCharsets.US_ASCII)
        val limit = buf.size - n.size
        var i = 0
        while (i <= limit) {
            if (buf[i] == n[0]) {
                var j = 1
                while (j < n.size && buf[i + j] == n[j]) j++
                if (j == n.size) return true
            }
            i++
        }
        return false
    }

    private fun readU16BE(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)

    private fun readU32BE(buf: ByteArray, off: Int): Long =
        ((buf[off].toLong() and 0xFF) shl 24) or
            ((buf[off + 1].toLong() and 0xFF) shl 16) or
            ((buf[off + 2].toLong() and 0xFF) shl 8) or
            (buf[off + 3].toLong() and 0xFF)

    private fun writeU16(out: OutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeU32(out: OutputStream, value: Long) {
        out.write(((value ushr 24) and 0xFF).toInt())
        out.write(((value ushr 16) and 0xFF).toInt())
        out.write(((value ushr 8) and 0xFF).toInt())
        out.write((value and 0xFF).toInt())
    }

    private fun writeU32BE(buf: ByteArray, off: Int, value: Long) {
        buf[off] = ((value ushr 24) and 0xFF).toByte()
        buf[off + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[off + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 3] = (value and 0xFF).toByte()
    }

    private fun writeU64BE(buf: ByteArray, off: Int, value: Long) {
        for (i in 0 until 8) {
            buf[off + i] = ((value ushr ((7 - i) * 8)) and 0xFF).toByte()
        }
    }
}
