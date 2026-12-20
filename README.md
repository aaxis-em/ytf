# YTF

A YouTube-only Android app. It opens YouTube in a locked-down GeckoView surface, with AdBlocker Ultimate bundled as a real Firefox WebExtension.

## Why GeckoView

AdBlocker Ultimate is a browser extension. It has separate builds for Chrome, Firefox, Edge, Opera, and Yandex. Those builds only run inside those full browsers.

Android System WebView cannot load Chrome or Firefox extensions. Chrome for Android also cannot load them. Firefox for Android can.

To ship the real extension inside this app, YTF uses Mozilla GeckoView, the same engine as Firefox for Android, and installs AdBlocker Ultimate 4.4.7 from assets.

## What the app does

- Opens `m.youtube.com` with no URL bar
- Keeps top-level navigation on YouTube and Google sign-in
- Uses YouTube's Google login so recommendations, subscriptions, and history can follow the signed-in account. This is the YouTube website login, not a separate YouTube Data API OAuth client.
- Bundles AdBlocker Ultimate and a small shell extension that hides "open app" banners
- Native Home / Shorts / Search / You tabs

## Build

```bash
export ANDROID_HOME=/home/aaxis-em/Android/Sdk
./gradlew assembleDebug
```

The debug APK lands at `app/build/outputs/apk/debug/app-debug.apk`.

## Install on a phone over USB

1. On the phone, turn on Developer options and USB debugging.
2. Plug the phone in and accept the RSA prompt.
3. Run:

```bash
export ANDROID_HOME=/home/aaxis-em/Android/Sdk
./scripts/install-usb.sh
```

Or install by hand:

```bash
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n app.ytf/.MainActivity
```

The debug APK includes only `arm64-v8a` phone libraries. Emulator `x86_64` files are left out to keep the install smaller.

This machine currently has Android SDK 36, so the app pins GeckoView 146. Newer GeckoView builds need SDK 37.

## Notes

- First launch is slower than a WebView app because GeckoView starts its own engine.
- The APK is large because it includes GeckoView and the filter lists.
- YouTube may still show anti-adblock prompts. That is a YouTube-side check, not a missing extension install.
- Google sign-in runs inside the app. If 2-step verification offers a passkey or phone prompt and stalls, use Try another way and enter an authenticator or SMS code.
- Sideload this APK. Play Store listing is unlikely while ads are blocked.
- AdBlocker Ultimate is LGPL-3.0. The unmodified XPI is in `third_party/`.
- This is an unofficial client. It is not affiliated with YouTube or AdAvoid.
