# OpenPKE Key (Android)

Dedicated native Kotlin & Jetpack Compose digital car key for **[OpenPKE](https://github.com/aditiyamahendra)** (ESP32-C3 passive keyless entry firmware built with `embassy` + `trouble-host`). Replaces generic BLE utilities like nRF Connect with one-tap Identity Resolving Key (IRK) exchange and 24/7 background Resolvable Private Address (RPA) advertising.

---

## How It Works

OpenPKE operates without maintaining an active GATT link during daily driving:

1. **One-Time IRK Exchange (`OpenPkePairer`):**
   - Evicts any stale local Android bond (`BluetoothDevice::removeBond`) so re-pairing never fails SMP with `Key Missing` after the ESP32-C3 purges bonds from RAM.
   - Scans for `"OpenPKE Tracker"` (`0x180D`), connects over `TRANSPORT_LE`, completes "Just Works" SMP bonding within OpenPKE's 15-second connection window, waits for NVS flash persistence, and disconnects cleanly.
2. **Connectionless Passive RPA Beacon (`BleKeyService`):**
   - Runs a `connectedDevice` Foreground Service broadcasting a lightweight 7-byte non-connectable BLE packet (`ADV_NONCONN_IND` with Flags + `0x180D`).
   - Uses Android's native RPA MAC rotation derived from the shared 16-byte IRK, allowing the ESP32-C3 passive observer (`active = false`) to resolve proximity and trigger lock/unlock relays via RSSI hysteresis.

---

## Features

- **One-Tap IRK Pairing & Stale-Bond Cleanup:** Automated discovery, bond eviction, and SMP handshake.
- **24/7 Background Beacon:** Survives screen-off Doze mode (with battery optimization exemption), Bluetooth toggles, and device reboots (`BootReceiver`).
- **Selectable Beacon Cadence (`ADVERTISE_TX_POWER_HIGH`):**
  - **Eco Mode (~250 ms):** Battery-saving interval aligned with OpenPKE's `120 ms` parked Eco Scan window.
  - **Fast Approach Mode (~100 ms):** Low-latency interval matched to OpenPKE's `100 ms` active scan cadence.
- **Master Key Toggle:** Pause BLE transmissions immediately without erasing the stored IRK.
- **Android 12–15 Permission & Doze Health Checks:** In-app prompts for `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE`, `POST_NOTIFICATIONS`, and unrestricted battery usage.

---

## Project Structure

```text
app/src/main/
├── AndroidManifest.xml                   # BLE permissions, connectedDevice service & boot receiver
└── java/com/openpke/key/
    ├── OpenPkeApp.kt                     # Application startup & KeyRepository initialization
    ├── MainActivity.kt                   # Jetpack Compose entry activity
    ├── ble/
    │   ├── BleKeyService.kt              # Foreground service managing BluetoothLeAdvertiser
    │   ├── BootReceiver.kt               # Restarts BLE beacon after ACTION_BOOT_COMPLETED
    │   └── OpenPkePairer.kt              # Scanner, stale-bond cleaner & SMP bonding state machine
    ├── data/
    │   └── KeyRepository.kt              # SharedPreferences persistence & StateFlow UI state
    ├── permissions/
    │   └── PermissionHelper.kt           # Runtime permission & Doze exemption helpers
    └── ui/
        └── KeyDashboardScreen.kt         # Dark automotive Jetpack Compose UI
```

---

## Building Without Android Studio (CLI + VS Code)

### Prerequisites (Ubuntu / Linux)
- **JDK 21**, **Gradle**, **ADB**, and **`scrcpy`** (optional live screen mirror)
- **Android Command-Line SDK** (`ANDROID_HOME="$HOME/Android/Sdk"`) with:
  - `platform-tools`
  - `platforms;android-36`
  - `build-tools;36.0.0`

### Build & Install Commands

```bash
# Compile debug APK
./gradlew assembleDebug

# Install over USB ADB and launch on connected phone
./gradlew installDebug && adb shell am start -n com.openpke.key/.MainActivity

# Stream OpenPKE and crash logs
adb logcat -v time OpenPKE:* AndroidRuntime:E *:S
```

If using VS Code with the **Task Buttons** extension, preconfigured tasks in `.vscode/tasks.json` provide one-click status bar buttons for **Build APK**, **Flash & Run**, **Mirror** (`scrcpy`), and **Logcat**.

---

## Usage

1. Put the ESP32-C3 into pairing mode (automatic on first boot with 0 keys, or via the car's SoftAP dashboard `POST /api/pair/irk`).
2. Open **OpenPKE Key**, grant Bluetooth and Notification permissions, and tap **Allow Unrestricted Battery**.
3. Tap **Pair Vehicle** to complete the IRK exchange. Once paired, the **Digital Key** beacon starts automatically in the background.

---

## License

See [LICENSE](LICENSE) for details.