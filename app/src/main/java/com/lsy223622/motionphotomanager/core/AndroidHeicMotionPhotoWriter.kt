package com.lsy223622.motionphotomanager.core

import java.io.OutputStream

/**
 * Lossless Google Motion Photo 1.0 HEIC writer.
 * Strips proprietary `sefd` / old `mpvd`, upserts standard Motion Photo 1.0 XMP as the
 * first `application/rdf+xml` `infe` entry in `meta/iinf` (linked via `cdsc` to primary item),
 * shifts `iloc` offsets accurately for both `meta`-before-`mdat` and `mdat`-before-`meta` files,
 * preserves all HEIC GainMap items (`tmap`/`hdrgm`/`HDRGainMap`), and appends clean `mpvd` at EOF.
 */
object AndroidHeicMotionPhotoWriter {

    fun write(
        heicSource: ByteSource,
        hasGainMap: Boolean,
        oldMotionXmpSpans: List<ByteSpan> = emptyList(),
        videoSource: ByteSource,
        videoSpan: ByteSpan,
        videoContainer: VideoContainerType,
        presentationTimestampUs: Long?,
        output: OutputStream
    ): Boolean {
        if (!HeicMotionPhotoParser.isHeicAt(heicSource) || videoSpan.length <= 16L) return false

        val cleanVideoSpan = IsoBmffVideoCleaner.trimTrailingVendorUuid(videoSource, videoSpan)
        if (cleanVideoSpan.length <= 16L) return false

        val majorBrand = IsoBmffVideoCleaner.readMajorBrand(videoSource, cleanVideoSpan)
        val videoMime = if (majorBrand == "qt  " || videoContainer == VideoContainerType.QUICKTIME) {
            VideoContainerType.QUICKTIME.mimeType
        } else {
            VideoContainerType.MP4.mimeType
        }

        val safePtsUs = (presentationTimestampUs ?: 0L).coerceAtLeast(0L)
        val xmpXml = buildHeicMotionPhotoXmp(
            hasGainMap = hasGainMap,
            videoMime = videoMime,
            videoLength = cleanVideoSpan.length,
            presentationTimestampUs = safePtsUs
        )

        return HeicMetadataRewriter.rewrite(
            source = heicSource,
            removeTopLevelTypes = setOf("mpvd", "sefd"),
            upsertXmpXml = xmpXml,
            sanitizeExifFlagsInPlace = true,
            sanitizeOldXmpSpans = oldMotionXmpSpans,
            trailingBoxType = "mpvd",
            trailingBoxSource = videoSource,
            trailingBoxSpan = cleanVideoSpan,
            output = output
        )
    }

    internal fun buildHeicMotionPhotoXmp(
        hasGainMap: Boolean,
        videoMime: String,
        videoLength: Long,
        presentationTimestampUs: Long
    ): String {
        val hdrNs = if (hasGainMap) "\n      xmlns:hdrgm=\"http://ns.adobe.com/hdr-gain-map/1.0/\"" else ""
        val hdrVer = if (hasGainMap) "\n      hdrgm:Version=\"1.0\"" else ""
        val gainMapEntry = if (hasGainMap) {
            """
          <rdf:li rdf:parseType="Resource">
            <Container:Item
              Item:Semantic="GainMap"
              Item:Mime="image/heic"
              Item:Length="0"/>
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
              Item:Mime="image/heic"
              Item:Padding="8"/>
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
}
