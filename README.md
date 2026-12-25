<p align="center">
  <img src="android/app/src/main/res/drawable/ic_vanibook_logo.png" alt="VaniBook Logo" width="112" />
</p>

<h1 align="center">VaniBook — HIM Production</h1>

<p align="center">
  <strong>100% Free, Unlimited, Offline Android Audiobook Reader for Hindi (देवनागरी) &amp; English</strong><br/>
  Turn unlimited pasted text, PDFs, and Word documents (<code>.docx</code> / <code>.doc</code>) into a real book-reading audio experience at any speed.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B-10B981?style=for-the-badge&logo=android&logoColor=white" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Input%20Limit-Unlimited-E61E25?style=for-the-badge" alt="Unlimited Input" />
  <img src="https://img.shields.io/badge/Languages-Hindi%20%2B%20English-2563EB?style=for-the-badge" alt="Hindi + English" />
  <img src="https://img.shields.io/badge/Price-Free%20%26%20Offline-F59E0B?style=for-the-badge" alt="Free and Offline" />
</p>

<p align="center">
  <a href="https://github.com/YOUR_USERNAME/YOUR_REPO/releases/latest/download/VaniBook-Android.apk">
    <img src="https://img.shields.io/badge/Download-VaniBook--Android.apk-E61E25?style=for-the-badge&logo=android&logoColor=white" alt="Download VaniBook APK" />
  </a>
</p>

---

## Why VaniBook?

Most text-to-speech apps restrict free users to a few thousand characters, require paid cloud subscriptions, or break on long Hindi PDFs. **VaniBook** runs completely on your Android phone with **zero character caps, zero subscriptions, and zero cloud tracking**.

## Key Features

- **Zero Input Limit (Any Book Length):**
  - **Paste Unlimited Text:** Paste Hindi (देवनागरी), English, or Hinglish text of any length with 1-tap clipboard paste and live word count.
  - **PDF, Word & Text Import:** Native on-device streaming import for **`.pdf`** (page-by-page), **`.docx`**, legacy **`.doc`**, and **`.txt`**.
  - **Share & Open-With Support:** Send text or open documents directly into VaniBook from WhatsApp, Chrome, Files, or Drive.
  - **Low-Memory SQLite Paging:** Streams every book into indexed local SQLite storage with an LRU-cached `RecyclerView`, keeping 1,000-page books fast and remembering your exact reading position.

- **Real Book-Reading Experience:**
  - **3 Reading Themes:** Warm **Paper (Sepia)**, **Night (Dark)**, and **Day (Light)** with serif book typography and adjustable font size (`14sp` – `28sp`).
  - **Live Active Highlight & Auto-Scroll:** Highlights the paragraph currently being spoken and follows along smoothly. Tap any paragraph to jump there immediately.

- **Full Speed & Pitch Control (`0.5x` – `4.0x`):**
  - **8 Instant Speed Presets:** `0.75x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`, `2.5x`, `3.0x`, and `4.0x` plus a smooth `0.1x` slider and voice pitch slider.
  - **Instant Apply:** Changing speed updates playback immediately on the active sentence.

- **Smart Hindi + English Narration & Offline Translate-and-Read:**
  - **Auto Script Switch:** Detects Devanagari vs. Latin script per sentence and switches between your Hindi (`hi-IN`) and English (`en-IN` / `en-US`) voices automatically.
  - **Offline Hindi ↔ English Translation:** Free, unlimited on-device translation powered by Google ML Kit (one-time ~30 MB language pack download) with translated text displayed right below each paragraph.
  - **Unlimited Utterance Chunking:** Respects Hindi poorna viram (`।`), `॥`, and English punctuation to bypass Android's 4,000-character TTS cap seamlessly.

- **Background & Lock-Screen Audiobook Player:**
  - Foreground media playback service with lock-screen controls (**Prev / Play-Pause / Next / Stop**).
  - Auto-pauses on incoming phone calls or unplugged earphones.
  - Built-in **Sleep Timer** (`15m`, `30m`, `60m`).

---

## Installation on Android

1. Download **`VaniBook-Android.apk`** from the [Releases](https://github.com/YOUR_USERNAME/YOUR_REPO/releases) page (or from the latest green run in the **Actions** tab → **Artifacts**).
2. Open the APK on your Android phone and allow **Install unknown apps** if prompted.
3. *(Recommended for best Hindi voices)* Inside VaniBook, tap **TTS Voices** in the top-right to download free offline Google Speech voices for **Hindi (India)** and **English (India)**.

---

## Tech Stack

| Component | Technology |
| :--- | :--- |
| **App Core** | Native Kotlin · Android SDK 24–34 · Material 3 |
| **Storage & Paging** | Local SQLite (WAL mode) + LRU-Cached `RecyclerView` |
| **Document Parsing** | `pdfbox-android` (`.pdf`), Streaming `ZipInputStream` + `XmlPullParser` (`.docx`), Apache POI Scratchpad (`.doc`) |
| **Voice Engine** | Android `TextToSpeech` (Offline `hi-IN` & `en-IN`/`en-US`) |
| **Offline Translation** | Google ML Kit On-Device Translate (`hi ↔ en`) |
| **CI/CD Build** | Automated GitHub Actions signed `.apk` pipeline |

---

## Build From Source

- **Automatic Cloud Build:** Push to `main` or publish a tag like `v1.0.0` to trigger `.github/workflows/build-android.yml` and compile `VaniBook-Android.apk` automatically.
- **Local Build (Android Studio):** Open the `android/` folder in Android Studio (JDK 17) and run `Build → Build APK(s)`.

---

## License

MIT © **HIM Production**
