# Pk Downloader

An Android video and audio downloader with a dark Material 3 interface.

## Features

- Paste a supported media-page URL or a direct media-file URL.
- Inspect available formats with the bundled yt-dlp extractor.
- Download audio-only and combined audio/video formats where the source provides them.
- Pair separate video and audio streams and merge them with FFmpeg on supported 64-bit ARM devices.
- Background extractor downloads with a persistent notification, progress, speed, ETA, pause, resume, cancel, and a sequential waiting queue.
- Direct media-file downloads handled by Android DownloadManager.
- Downloads and history screens, plus a configurable folder name under the public Downloads directory.
- Best-quality preference and clipboard paste.

## Compatibility and limitations

- Minimum Android version: Android 8.0 (API 26).
- The separate-stream FFmpeg merge option is enabled only on devices with the supported `arm64-v8a` ABI. The bundled FFmpeg package does not provide a prebuilt 32-bit ARM library in this configuration.
- Source extraction depends on yt-dlp and the source website. Some websites, URLs, formats, login-protected media, DRM-protected media, and age/region-restricted content may not be accessible. Website changes can temporarily break extraction; this app does not guarantee that every URL will work.
- Direct-file download mode expects a URL whose path ends in a recognized media extension, such as MP4, WebM, MP3, or M4A.
- Background queue, pause/resume, and media merging have been compiled in CI but still require real-device and real-source testing before being considered fully validated.

## Build

The GitHub Actions workflow at `.github/workflows/android.yml` builds a debug APK using JDK 17, Python 3.11, and Gradle 8.11.1. Open the repository's **Actions** tab, select **Build Pk Downloader APK**, and download the `Pk-Downloader-debug` artifact from a successful run.

To build locally with the same toolchain:

```bash
gradle assembleDebug
```

The APK is generated at:

```
app/build/outputs/apk/debug/app-debug.apk
```

## Third-party components

- yt-dlp — media extraction and downloading.
- Chaquopy — embedded Python runtime.
- FFmpegKit Maintained — audio/video stream merging.
- Android DownloadManager and MediaStore — direct downloads and public Downloads storage.

Respect the terms of service, copyright, and applicable laws for each source. Only download content you are authorized to save.
