# OpenPKE Key

Android companion app for **OpenPKE**—an ESP32-C3 passive keyless entry (PKE) system for vehicles.

OpenPKE Key turns your phone into a hands-free proximity key using Bluetooth Low Energy (BLE) Resolvable Private Address (RPA) advertising. Once paired, your vehicle's OpenPKE controller resolves your phone's Identity Resolving Key (IRK) directly from passive advertisements—requiring **zero background GATT connections** during daily driving.

## Features

- **Hands-Free Passive Proximity:** Broadcasts rotating BLE RPA packets from a lightweight foreground service so your vehicle unlocks as you approach and locks when you walk away.
- **Master Key Kill-Switch & Cadence Control:** Instantly pause or resume key broadcasting from the main screen or the Android Quick Settings tile, and switch between Eco and Fast Approach advertising rates.
- **Guided 3-Step Pairing:** Discovers `OpenPKE Tracker` (`0x180D`), clears stale bonds if needed, and completes BLE SMP bonding to share your phone's IRK with the vehicle module.
- **On-Demand Range & Sensitivity Calibration:** Opens a temporary GATT session *only* while the **Range & Sensitivity** modal sheet is open—showing live vehicle signal strength in **dBm** so you can tune **Unlock** and **Lock** RSSI thresholds—and disconnects automatically when closed.
- **Bilingual UI (`EN` / `ID`):** Switch between English and Indonesian on the fly in a high-contrast dark cockpit interface built with Jetpack Compose and Material 3.

## Requirements

- **Android:** Android 10 (API 29) or newer (`targetSdk 35`) with BLE peripheral advertising support.
- **Vehicle Hardware:** ESP32-C3 controller running **OpenPKE** firmware (`v1.1.0` or later).
- **Permissions:** Bluetooth (Nearby Devices), Notifications (for the active key service indicator), and unrestricted battery usage so Android does not suspend BLE advertising while the phone is in your pocket.

## Installation

1. Download the latest signed APK (`OpenPKE-Key-v1.1.0.apk`) from [GitHub Releases](https://github.com/aditiyamahendra/openpkekey-android/releases/latest).
2. Open the APK on your Android phone and allow installation from your browser or file manager if prompted.

## Quick Start

1. **Grant Permissions:** Launch **OpenPKE Key** and complete the Bluetooth, Notification, and Battery Optimization prompts on the dashboard.
2. **Pair Vehicle:** Put your OpenPKE ESP32-C3 module into pairing mode, tap **Pair** in the app, and confirm the Android Bluetooth pairing dialog.
3. **Calibrate Range:** Stand beside your vehicle at your preferred unlock distance, open **Range & Sensitivity**, check the live **RSSI (dBm)** reading, set your **Unlock** and **Lock** thresholds, and close the sheet.

## Building from Source

### Prerequisites

- **JDK 17**
- **Android SDK** (`compileSdk 36`, `minSdk 29`, `targetSdk 35`)

### Build & Test

```bash
# Run unit tests and build a debug APK
./gradlew testDebugUnitTest assembleDebug

# Build an unsigned release APK
./gradlew assembleRelease
```

The unsigned release artifact is generated at `app/build/outputs/apk/release/app-release-unsigned.apk` and can be signed with `apksigner` using your release keystore.

## License

See [LICENSE](LICENSE) for details.
