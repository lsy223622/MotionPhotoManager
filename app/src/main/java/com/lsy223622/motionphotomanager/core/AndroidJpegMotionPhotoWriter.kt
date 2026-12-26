package com.lsy223622.motionphotomanager.core

import java.io.OutputStream

/**
 * Lossless Google Motion Photo 1.0 JPEG writer.
 * Writes clean GCamera:MotionPhoto="1" + Container:Directory XMP, preserves Ultra HDR
 * GainMap JPEG with exact recomputed APP2 MPF offsets, strips trailing vendor uuid boxes
 * from the MP4 stream, and ensures non-negative PresentationTimestampUs for broad gallery support.
 */
object AndroidJpegMotionPhotoWriter {
    private const val STREAM_BUFFER_SIZE = 64 * 1024

    fun write(
        stillSource: ByteSource,
        primarySpan: ByteSpan,
        gainMapSpan: ByteSpan?,
        videoSource: ByteSource,
        videoSpan: ByteSpan,
        videoContainer: VideoContainerType,
        presentationTimestampUs: Long?,
        output: OutputStream
    ): Boolean {
        if (primarySpan.length < 4L || videoSpan.length <= 16L) return false

        val cleanVideoSpan = IsoBmffVideoCleaner.trimTrailingVendorUuid(videoSource, videoSpan)
        if (cleanVideoSpan.length <= 16L) return false

        val majorBrand = IsoBmffVideoCleaner.readMajorBrand(videoSource, cleanVideoSpan)
        val videoMime = if (majorBrand == "qt  " || videoContainer == VideoContainerType.QUICKTIME) {
            VideoContainerType.QUICKTIME.mimeType
        } else {
            VideoContainerType.MP4.mimeType
        }

        // Clamp timestamp to >= 0 (required by Xiaomi Gallery XmpHelper.isGoogleMotionPhoto)
        val safePtsUs = (presentationTimestampUs ?: 0L).coerceAtLeast(0L)
        val xmpXml = buildMotionPhotoXmp(
            hasGainMap = gainMapSpan != null,
            gainMapLength = gainMapSpan?.length,
            videoMime = videoMime,
            videoLength = cleanVideoSpan.length,
            presentationTimestampUs = safePtsUs
        )

        val writtenPrimary = JpegMetadataRewriter.rewritePrimaryJpeg(
            source = stillSource,
            primarySpan = primarySpan,
            gainMapLength = gainMapSpan?.length,
            newXmpXml = xmpXml,
            stripVendorMotionExifFlags = true,
            output = output
        )
        if (writtenPrimary <= 0L) return false

        // Copy untouched Ultra HDR GainMap JPEG right after Primary JPEG
        if (gainMapSpan != null && gainMapSpan.length > 0L) {
            if (!copySpan(stillSource, gainMapSpan, output)) return false
        }

        // Append clean video payload
        return copySpan(videoSource, cleanVideoSpan, output)
    }

    internal fun buildMotionPhotoXmp(
        hasGainMap: Boolean,
        gainMapLength: Long?,
        videoMime: String,
        videoLength: Long,
        presentationTimestampUs: Long
    ): String {
        val hdrNs = if (hasGainMap) "\n      xmlns:hdrgm=\"http://ns.adobe.com/hdr-gain-map/1.0/\"" else ""
        val hdrVer = if (hasGainMap) "\n      hdrgm:Version=\"1.0\"" else ""
        val gainMapEntry = if (hasGainMap && gainMapLength != null && gainMapLength > 0L) {
            """
          <rdf:li rdf:parseType="Resource">
            <Container:Item
              Item:Semantic="GainMap"
              Item:Mime="image/jpeg"
              Item:Length="$gainMapLength"
              Item:Padding="0"/>
          </rdf:li>"""
        } else {
            ""
        }
        return """<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="MotionPhotoManager">
  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
    <rdf:Description rdf:about=""$hdrNs
      xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
      xmlns:Container="http://ns.google.com/photos/1.0/container/"
      xmlns:Item="http://ns.google.com/photos/1.0/container/item/"$hdrVer
      GCamera:MotionPhoto="1"
      GCamera:MotionPhotoVersion="1"
      GCamera:MotionPhotoPresentationTimestampUs="$presentationTimestampUs">
      <Container:Directory>
        <rdf:Seq>
          <rdf:li rdf:parseType="Resource">
            <Container:Item
              Item:Semantic="Primary"
              Item:Mime="image/jpeg"
              Item:Length="0"
              Item:Padding="0"/>
          </rdf:li>$gainMapEntry
          <rdf:li rdf:parseType="Resource">
            <Container:Item
              Item:Semantic="MotionPhoto"
              Item:Mime="$videoMime"
              Item:Length="$videoLength"
              Item:Padding="0"/>
          </rdf:li>
        </rdf:Seq>
      </Container:Directory>
    </rdf:Description>
  </rdf:RDF>
</x:xmpmeta>"""
    }

    private fun copySpan(source: ByteSource, span: ByteSpan, output: OutputStream): Boolean {
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        var pos = span.start
        var remaining = span.length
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
}
