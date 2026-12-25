<div align="center">

# Motion Photo Manager

**A crafted local Android utility for managing, extracting, and losslessly converting Motion Photos & Live Photos — built with a deep focus on fluid physics, real-time frosted glass, interruptible gestures, and gallery-grade UI craftsmanship.**

**English** | [简体中文](./README_zh.md)

[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Privacy](https://img.shields.io/badge/Processing-100%25%20Local-0F9D58)](#privacy)

</div>

---

## Why This Project Exists

Motion Photos and Live Photos across Android and iOS use fragmented vendor containers — some append MP4/MOV clips after JPEG EOI, some wrap clips in HEIC `mpvd`/`sefd` boxes, and others pair a still photo with a companion video file via EXIF MakerNote or trailer metadata. **Motion Photo Manager** unifies them into a single 100% offline Android utility for **lossless extraction** and **lossless cross-format conversion** (preserving EXIF and Ultra HDR GainMaps without re-encoding), while exploring how far a focused utility can push **Jetpack Compose interaction design**: interruptible spring transitions, real-time GPU frosted glass, seamless multi-state morphing surfaces, pixel-accurate gesture handoffs, and restrained haptic feedback.

---

## UI & Interaction Craftsmanship

### Real-Time GPU Frosted Glass & Unified Chrome
- **Unified top-bar & sticky date glass**: On Android 12+ (API 31+), the home top bar and pinned sticky date header share a single GPU-accelerated `RenderEffect` blur surface with a smooth vertical opacity gradient (translucent at the bottom, opaque at the status bar) and progressive frosted fade-in during date-header handoffs.
- **Seamless preview bars**: The preview top bar (straight bottom edge) and morphing bottom bar/details sheet (continuous-curvature `20.dp` top corners) use borderless darkened frosted glass that melts invisibly into pure black letterbox areas while keeping text crisp over bright photos.
- **Translucent control language**: Top-bar chips, option tracks, unchecked checkboxes, and the floating bottom console share a unified translucent surface treatment with opaque `primary` active indicators.

### Interruptible Everything
- **Interruptible shared-element transitions**: Drag down during an opening zoom to immediately intercept the spring and pull the photo back, or tap a returning thumbnail mid-flight to catch it and re-open seamlessly. Even a cancelled dismiss spring-back can be caught mid-return without jumping.
- **Interruptible squircle dropdown menus**: All top-bar menus (`Extract / Convert`, `Sort`, `Help`) use `ContinuousRoundedRectangle(22.dp)` driven by a single continuous spring `Animatable`, reversing smoothly from any mid-flight state when tapped again.
- **Top-chrome Z-order split blending**: Photos partially tucked beneath the top bar or sticky date header open from underneath, cross above once clear, and clip cleanly on return with a blended top slice.
- **Scroll-preserving dismissal**: Returning from any photo — even after swiping to an off-screen item — never hijacks your grid scroll position; off-screen returns gracefully shrink and fade toward the screen center.

### Morphing Floating Console & Pull-Up Details Sheet
- **Capsule-to-filmstrip metamorphosis**: An idle frosted floating capsule expands with selection stats, then morphs into a full-width frosted bottom filmstrip in preview while a selected-count badge peeks out horizontally from behind the thumbnail row.
- **Integrated pull-up details panel**: Swipe up on either the photo or the bottom bar to pull out an integrated EXIF, container format, and storage sheet while the filmstrip stays anchored at the top and the photo smoothly scales into the remaining viewport.
- **Two-stage vertical dismissal**: Swiping down when details are open first collapses the sheet; a second swipe down dismisses the preview back to the grid.
- **Rich local metadata**: Displays detected container **Format** (with `· Ultra HDR` badge when a GainMap is present), total / still / video sizes, motion duration (`MediaMetadataRetriever`), camera device & exposure parameters (`ExifInterface`), storage path, and reverse-geocoded shot location (`Geocoder`, with coordinate fallback and tap-to-open-Maps confirmation).

### Gallery-Grade Motion Preview & Effortless Grid Browsing
- **Zero-black-frame video reveal**: Preloads a 3-photo sliding window (current + adjacent photos & videos) and keeps the static image underneath until `MediaPlayer` confirms the first video frame is rendered.
- **Focal-point zoom & long-press playback**: Double-tap or pinch-zoom anchored at your finger's focal point; long-press anywhere (with haptic confirmation) to play the embedded clip, with session-persistent mute state across swipes.
- **5 custom-drawn sort modes**: Switch between newest/oldest date, largest video size, largest still photo size, or largest total file size via unified `2.dp`-stroke square vector icons with directional triangle badges.
- **Drag-to-select & thumb-only fast scroller**: Long-press any thumbnail and drag across the grid to batch-select with smooth edge auto-scrolling; the right-edge fast scroller responds only on its visible thumb so right-column checkboxes are never hijacked.

---

## Core Capabilities

Switch between **Extract** and **Convert** from the top-bar dropdown:

### Extract Mode
- **Photo**: Export the still JPEG/HEIC without the embedded video payload (preserving Ultra HDR GainMap & EXIF).
- **Video**: Extract the clean embedded MP4/MOV clip as a standalone video file (stripping trailing vendor containers such as Samsung SEF, OPPO `jxrs`/sub-video, vivo trailers, and Huawei/Honor `LIVE_` footers).
- **Both**: Split and export both the still image and clean video.

### Lossless Convert Mode (Zero Pixel / Video Re-encoding)
- **Android Standard (Google Motion Photo 1.0)**: Losslessly repackages any supported vendor or paired Live Photo into standard Google Motion Photo 1.0 (JPEG stays JPEG with recomputed `APP2 MPF` GainMap offsets; HEIC stays HEIC with shifted `iloc` offsets, primary XMP placed first in `iinf`, and trailing `mpvd`).
- **Apple Live Photo**: Losslessly exports a paired still (`.jpg` / `.heic` with Apple MakerNote Tag 17 `0x0011` ContentIdentifier UUID injected while preserving EXIF & Ultra HDR GainMap) plus an iOS-conformant QuickTime `.mov` (`ftyp("qt  ")`, `stco`/`co64` shifting, `hev1→hvc1`, QuickTime `mp4a` v1 `wave`, iPhone-exact `mebx` `still-image-time` track, and `com.apple.quicktime.content.identifier`).
- **Smart Skip Protection**: Items already in the target format are automatically skipped — never duplicated and never moved to trash even when **Delete original** is enabled, with a clear batch summary Toast.

### Safe Original Handling & Live Storage Insights
- Optionally keep original Motion Photos untouched, or move converted originals to the system trash after successful export (with system confirmation dialogs).
- Real-time calculation of original vs. output sizes and reclaimed space before and during batch runs.
- Full support for English and Simplified Chinese.

---

## How to Use

1. Grant media access permissions on first launch (`READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` / `ACCESS_MEDIA_LOCATION`). Video permission is optional and only needed to pair dual-file Live Photos (vivo / Apple).
2. Tap any photo to preview, or tap checkboxes / long-press and drag to batch-select items.
3. Choose **Extract** (`Photo` / `Video` / `Both`) or **Convert** (`Android` / `Apple Live`) in the top bar, and toggle **Delete original** as needed.
4. Tap the primary action button on the floating console and confirm to start processing.
5. Output files are saved alongside the original file (or in `DCIM/Camera` if the source path is unavailable).

---

## Output File Naming

| Mode | Output Type | Example Filename |
| --- | --- | --- |
| Extract | Still Photo | `STILL_IMG_20260101_120000.jpg` |
| Extract | Motion Video | `VIDEO_IMG_20260101_120000.mp4` |
| Convert → Android | Google Motion Photo 1.0 | `MP_IMG_20260101_120000.jpg` / `.heic` |
| Convert → Apple Live | Paired Still + QuickTime MOV | `LIVE_IMG_20260101_120000.jpg` + `LIVE_IMG_20260101_120000.mov` |

---

## Compatibility

- **OS**: Android 10 (API 29) and above (real-time GPU frosted glass on Android 12+ / API 31+, graceful translucent fallback on Android 10–11)
- **ABI**: `arm64-v8a`
- **Supported Formats**: Scans JPEG & HEIC/HEIF photos (no filename prefix restrictions, with 8-worker concurrent probing and local scan caching) plus optional paired companion videos:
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
- **Graphics & Media**: Android `RenderEffect` (`GraphicsLayer`), `MediaStore`, `ExifInterface`, `MediaMetadataRetriever`, `MediaPlayer`, `Geocoder`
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

All photo scanning, preview playback, EXIF inspection, extraction, and cross-format conversion happen **100% locally on your device**. The app declares no `INTERNET` permission and never uploads any media or metadata.

---

## Feedback & Issues

If you encounter an unrecognized Motion Photo format or device-specific issue, please open an [Issue](https://github.com/lsy223622/MotionPhotoManager/issues) with your device model, Android version, and reproduction steps (please avoid attaching private original photos).
