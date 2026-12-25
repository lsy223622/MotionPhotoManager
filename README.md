<div align="center">

# Motion Photo Manager

**A crafted local Android utility for managing Motion Photos — built with a deep focus on fluid physics, interruptible gestures, and gallery-grade UI craftsmanship.**

**English** | [简体中文](./README_zh.md)

[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Privacy](https://img.shields.io/badge/Processing-100%25%20Local-0F9D58)](#privacy)

</div>

---

## Why This Project Exists

Motion Photos pack a full MP4 video clip inside a single JPEG file, quietly consuming gigabytes of gallery space. While batch-splitting or stripping motion parts is straightforward in principle, **Motion Photo Manager** is an exploration into how far a focused utility can push **Jetpack Compose interaction design**: interruptible spring transitions, seamless multi-state morphing surfaces, pixel-accurate gesture handoffs, and restrained haptic feedback.

---

## UI & Interaction Craftsmanship

### Interruptible Shared-Element Transitions
- **Mid-flight interruption & catch**: Drag down during an opening zoom to immediately intercept the spring and pull the photo back, or tap a returning thumbnail mid-flight to catch it and re-open seamlessly.
- **Top-chrome Z-order split blending**: Photos partially tucked beneath the top bar or sticky date header open from underneath, cross above once clear, and clip cleanly on return with a blended top slice.
- **Scroll-preserving dismissal**: Returning from any photo — even after swiping to an off-screen item — never hijacks your grid scroll position; off-screen returns gracefully shrink and fade toward the screen center.
- **Thumbnail-proximal selection fade**: Selection tints and checkboxes travel with the hero photo and fade only within the 35% range closest to the grid cell, avoiding distracting color flashes during full-screen zoom.

### Morphing Floating Console & Pull-Up Details Sheet
- **Capsule-to-filmstrip metamorphosis**: An idle floating capsule expands with selection stats, then morphs into a full-width, transparent bottom filmstrip in preview while a selected-count badge peeks out horizontally from behind the thumbnail row.
- **Integrated pull-up details panel**: Swipe up on either the photo or the bottom bar to pull out an integrated EXIF & storage sheet while the filmstrip stays anchored at the top and the photo smoothly scales into the remaining viewport.
- **Two-stage vertical dismissal**: Swiping down when details are open first collapses the sheet; a second swipe down dismisses the preview back to the grid.
- **Rich local metadata**: Displays total, still-photo, and embedded-video sizes, motion duration (`MediaMetadataRetriever`), camera device & exposure parameters (`ExifInterface`), storage path, and reverse-geocoded shot location (`Geocoder`, with coordinate fallback and tap-to-open-Maps confirmation).

### Gallery-Grade Motion Preview
- **Zero-black-frame video reveal**: Preloads a 3-photo sliding window (current + adjacent photos & videos) and keeps the static image underneath until `MediaPlayer` confirms the first video frame is rendered.
- **Focal-point zoom & long-press playback**: Double-tap or pinch-zoom anchored at your finger's focal point; long-press anywhere (with haptic confirmation) to play the embedded clip, with session-persistent mute state across swipes.
- **Immersive & All-Photos modes**: Single-tap to toggle distraction-free immersive mode without shifting home-screen top bar insets; tap the preview title area to drop down a centered All-Photos filmstrip for instant jumping.

### Effortless Grid Browsing, Sorting & Haptics
- **5 custom-drawn sort modes**: Switch between newest/oldest date, largest video size, largest still photo size, or largest total file size via unified `2.dp`-stroke square vector icons with directional triangle badges.
- **Drag-to-select with edge auto-scroll**: Long-press any thumbnail and drag across the grid to batch-select or deselect, with smooth edge auto-scrolling and subtle `CLOCK_TICK` haptics on every newly crossed item.
- **Hidden fast scroller**: A slim right-edge thumb appears while scrolling, revealing a floating month or file-size bubble as you scrub.
- **Long-press clear confirmation**: Long-press *"Selected N"* on the floating console to quickly clear your entire selection.

---

## Core Capabilities

- **Batch Processing Modes**:
  - **Retain Photo**: Export the still JPEG/HEIC without the embedded video payload (preserving Ultra HDR GainMap when present).
  - **Retain Video**: Extract the clean embedded MP4/MOV clip as a standalone video file (stripping trailing vendor containers such as Samsung SEF, OPPO `jxrs`/sub-video, and Huawei/Honor `LIVE_` footers).
  - **Photo + Video**: Split and export both the still image and clean video.
- **Safe Original Handling**: Optionally keep original Motion Photos untouched, or move them to the system trash after successful export (with system confirmation dialogs).
- **Live Storage Insights**: Real-time calculation of original vs. converted sizes and reclaimed space before and during batch runs.
- **Bilingual UI**: Full support for English and Simplified Chinese.

---

## How to Use

1. Grant media access permissions on first launch (`READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` / `ACCESS_MEDIA_LOCATION`). Video permission is optional and only needed to pair dual-file Live Photos (vivo / Apple).
2. Tap any photo to preview, or tap checkboxes / long-press and drag to batch-select items.
3. Choose **Photo**, **Video**, or **Photo+Video** in the top bar, and toggle **Delete original** as needed.
4. Tap the primary action button on the floating console and confirm to start processing.
5. Exported files are saved alongside the original file (or in `DCIM/Camera` if the source path is unavailable).

---

## Output File Naming

| Output Type | Example Filename |
| --- | --- |
| Still Photo | `STILL_IMG_20260101_120000.jpg` |
| Motion Video | `VIDEO_IMG_20260101_120000.mp4` |

---

## Compatibility

- **OS**: Android 10 (API 29) and above
- **ABI**: `arm64-v8a`
- **Supported Formats**: Scans JPEG & HEIC/HEIF photos (no filename prefix restrictions, with local metadata scan caching) plus optional paired companion videos:
  - **Google Pixel / Android Standard**: Motion Photo 1.0 (JPEG / HEIC `mpvd`) & legacy MicroVideo (with Ultra HDR GainMap preserved)
  - **Samsung Galaxy**: One UI SEF JPEG (`MotionPhoto_Data`, `mpv2`/`mpv3`, dual-stream `MotionPhoto_AutoPlay`) & HEIC (`mpvd` / `sefd`, with Ultra HDR GainMap preserved)
  - **Xiaomi / Redmi**: MIUI / HyperOS `MicroVideo` & `MotionPhoto` (including `0x8897` EXIF flag cleanup & Ultra HDR GainMap preservation)
  - **OPPO / OnePlus / Realme**: ColorOS 15/16 `OpCamera` / `OLivePhoto` (cleanly stripping `jxrs` footer and secondary `live.subVideo` while preserving Ultra HDR GainMap)
  - **vivo / iQOO**: OriginOS single-file Motion Photos & dual-file `.jpg + .mp4` pairs (stripping `vivo` footer cleanly)
  - **Huawei / Honor**: 40-byte & 60-byte versioned `LIVE_` trailer formats (EMUI / HarmonyOS / MagicOS)
  - **Meizu**: Legacy `LivePhoto` XMP format
  - **Apple iOS**: Synced `.HEIC`/`.JPG` + `.MOV` Live Photo pairs matched by `ContentIdentifier` UUID (preserving Apple `HDRGainMap`)

> [!NOTE]
> Motion Photo containers and filename conventions vary across device manufacturers. Please test with a few photos first before enabling **Delete original** on large batches.

---

## Tech Stack

- **Language & UI**: Kotlin, Jetpack Compose, Material 3, [Capsule](https://github.com/Kyant0/Capsule) continuous rounded rectangles
- **Media & Storage**: Android `MediaStore`, `ExifInterface`, `MediaMetadataRetriever`, `MediaPlayer`, `Geocoder`
- **Image Loading**: [Coil](https://coil-kt.github.io/coil/)

---

## Build from Source

1. Clone the repository:
   ```bash
   git clone https://github.com/lsy223622/MotionPhotoManager.git
   ```
2. Open the project in Android Studio and let Gradle sync.
3. Build and run the `app` module on an `arm64-v8a` device (Android 10+).

---

## Privacy

All scanning, previewing, metadata extraction, and file splitting happen **100% locally on your device**. The app declares no `INTERNET` permission and never uploads your photos anywhere.

---

## Feedback

Found an unrecognized Motion Photo format or device-specific quirk? Please open an [Issue](https://github.com/lsy223622/MotionPhotoManager/issues) with your device model, Android version, and reproduction steps (please avoid attaching private original photos).
