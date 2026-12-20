# TrollDroid

TrollDroid is an Android app for downloading APK files from direct URLs, reviewing their metadata, and opening them with Android's package installer.

TrollDroid does not silently install APKs or bypass Android's package-signature checks. Android requires APKs to be signed, and Android's installer remains responsible for the installation confirmation and result.

## Requirements

- Android 11 (API 30) or newer
- Android Studio with the Android SDK required by this project

The app currently targets Android 16 (API 36).

## Features

- Browse and search apps installed through TrollDroid
- Choose an APK from local storage
- Download an APK from a direct URL, following redirects and checking the ZIP/APK header
- Review package metadata and declared permissions before opening Android's installer
- Open install links using the `trolldroid://install?url=<APK_URL>` URL scheme
- Follow the device's system light or dark theme

Android decides whether TrollDroid is allowed to launch package installation. If needed, enable **Allow from this source** in Android's **Install unknown apps** settings for TrollDroid.

## URL scheme

Use the following link format to open TrollDroid with an APK URL:

```text
trolldroid://install?url=<URL-encoded APK URL>
```

The APK URL should be URL-encoded when it contains characters such as `&` or `?`. Android manages runtime JIT behavior; TrollDroid does not provide an `enable-jit` URL scheme.

## Build

Open the project in Android Studio and build the `app` debug variant, or run:

```powershell
.\gradlew.bat assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Project status

TrollDroid is an early-stage project. Wireless ADB pairing, shell-based installation, and an APK signing tool are not implemented. Shizuku's ADB authentication code is not an APK signing tool, and unknown-app access does not bypass Android's APK signature verification.
