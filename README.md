# VaniBook — HIM Production

A **100% free, unlimited, on-device Android audiobook reader** for **Hindi (देवनागरी)** and **English**.

## Features

- **Zero Input Limit:** Paste unlimited Hindi or English text, or import massive **PDF**, **Word (`.docx` & `.doc`)**, and **`.txt`** books. All paragraphs are streamed into local SQLite with LRU-paged rendering so even 1,000-page books open smoothly.
- **Book Reading Interface:** Warm **Paper (Sepia)**, **Night (Dark)**, and **Day (Light)** themes with adjustable font size (`14sp`–`28sp`), active paragraph highlight, auto-scroll, and tap-any-paragraph playback.
- **Any Speed (`0.5x` – `4.0x`):** Instant tap presets (**0.75x, 1.0x, 1.25x, 1.5x, 2.0x, 2.5x, 3.0x, 4.0x**) plus a smooth `0.1x` speed slider and pitch slider. Speed changes take effect immediately.
- **Smart Hindi + English + Offline Translate & Read:**
  - **Auto Mode:** Detects Devanagari vs Latin script per sentence and switches Hindi (`hi-IN`) and English (`en-IN`/`en-US`) voices seamlessly.
  - **Hindi ↔ English Translate & Read:** Free, unlimited on-device translation via Google ML Kit (one-time ~30 MB offline model download) with cached inline translation text.
- **Background & Lock-Screen Audiobook Player:** Foreground `mediaPlayback` service with notification controls (Prev, Play/Pause, Next, Stop), automatic pause on calls/unplugged earphones, and a Sleep Timer (15m / 30m / 60m).

## Build Signed Android APK Automatically (GitHub Actions)

1. Push this repository to GitHub (make sure `.github/workflows/build-android.yml` is included).
2. Open the **Actions** tab → **Build VaniBook Android APK** builds `VaniBook-Android.apk` automatically in ~3 minutes.
3. Publish a tag (e.g., `v1.0.0`) under **Releases** to attach `VaniBook-Android.apk` automatically to your public Release page.
