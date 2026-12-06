# Peak Audio

**Peak Audio** is a native Android application by **PEAK LABS** (**Mikołaj Grynienko**) powered by a compiled **Rust native core** (`libpeak_audio_core.so`) and **AndroidX Media3**.

## Features

- **TikTok Audio Downloader**: Paste a TikTok link (`tiktok.com`, `vm.tiktok.com`, `vt.tiktok.com`) or share directly from the TikTok app (`Udostępnij → Pobierz w Peak Audio`). Supports both **Muzyka (MP3)** and lossless **Dźwięk z wideo (M4A)** audio-track extraction (`MediaExtractor` + `MediaMuxer`).
- **100% Offline Library**: All downloaded tracks, covers, waveforms, and playlists are stored locally in app storage with atomic Rust JSON persistence.
- **Loop & Screen-Off Playback**: Default single-track loop (`W kółko: 1 utwór`), playlist loop (`W kółko: Lista`), playback speed (`0.8x–1.25x`), sleep timer, lock-screen artwork, and background `MediaSessionService` with `WAKE_MODE_LOCAL`.
- **Rust Native Core (`rust-core/`)**: Handles TikTok URL/JSON/HTML parsing, binary audio container sniffing, 64-bar waveform peak analysis, diacritic-insensitive Polish search, and atomic library/playlist state management (`arm64-v8a`, `armeabi-v7a`, `x86_64`).

## Project Structure

- `rust-core/` — Rust JNI native library (`peak_audio_core`)
- `android-app/` — Kotlin + Jetpack Compose + AndroidX Media3 Android application

## Official Website

- [PEAK LABS Studio (`peaklabstudio.vercel.app`)](https://peaklabstudio.vercel.app)
