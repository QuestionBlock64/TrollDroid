# TrollDroid

TrollDroid is an Android app for downloading APK files from direct URLs, reviewing their metadata, and opening them with Android's package installer.

TrollDroid does not silently install APKs or bypass Android's package-signature checks. Android requires APKs to be signed, and Android's installer remains responsible for the installation confirmation and result.

When the user starts an APK installation, TrollDroid checks for a persistent, app-private signing identity called `pmsd`. If it is missing or damaged, it verifies the Helper Binder shell transport (UID 2000), then initializes the identity and records its version. APKs are signed in-process with that identity before Android's installer opens. This provides a normal APK signature; it does not bypass Android's installer, developer-verification policy, or signature checks. Re-signing an already installed package with a different identity can prevent it from updating that existing installation. Samsung's Auto Blocker reminder is also shown only when an APK installation is requested.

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

Open the project in Android Studio and build both APK modules, or run:

```powershell
.\gradlew.bat :app:assembleDebug :helper:assembleDebug
```

TrollDroid and TrollDroid Helper are separate APKs. Their debug outputs are written under `app/build/outputs/apk/debug/` and `helper/build/outputs/apk/debug/` respectively. Both modules use the same optional root `keystore.properties`; without it they use the local Android debug keystore.

The Helper Binder server is a separate shell process. Install both APKs and allow Helper notifications. For first pairing, tap **Pair with Wireless Debugging** in Helper. It starts pairing-only mDNS discovery and opens Developer options at Wireless debugging. Choose **Pair device with pairing code**; when the pairing endpoint appears, Helper's notification changes to **Pairing service found**. Enter the six-digit code with the notification action. The notification carries the exact mDNS-discovered port into the pairing service. After pairing, Helper stops pairing discovery, starts a separate `_adb-tls-connect._tcp` search, and launches its UID 2000 server over `127.0.0.1`. Later Helper launches reconnect while Wireless Debugging is available. The monitor notification reports Binder startup failures and includes a retry action. TrollManagerS packaging and launch automation are not part of this repository.

## Project status

TrollDroid is an early-stage project. `pmsd` is an in-process signing library with a persistent app-private key; there is no separate executable to copy or chmod. The separate Helper APK contains the Wireless ADB pairing client and exposes a Binder service through its UID 2000 server. After initial pairing, Helper can reconnect through loopback while it remains active and Wireless Debugging is enabled. Unknown-app access and local signing do not bypass Android's package or developer-verification checks.
