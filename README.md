# 📺 TV Alerts

> **Universal, ultra-lightweight, 100% private local-network notification & call bridge connecting Android phones to Android TV & Google TV.**

[![Android](https://img.shields.io/badge/Platform-Android_TV_%7C_Google_TV-blue?logo=android)](https://www.android.com/tv/)
[![Privacy](https://img.shields.io/badge/Privacy-100%25_Local_LAN_(Zero_Cloud)-success?logo=wireguard)](#-privacy--security)
[![Latest Release](https://img.shields.io/github/v/release/OfflineDeveloper-Mac/TV-Alert?color=emerald)](https://github.com/OfflineDeveloper-Mac/TV-Alert/releases/latest)
[![License](https://img.shields.io/badge/License-MIT-purple)](#)

---

## ⚡ Highlights & Features

- **🍏 tvOS Glassmorphic Overlay**: Floating notifications in the top-right corner designed with obsidian glass, blurred backgrounds, and subtle app color accents. Completely non-intrusive (`FLAG_NOT_FOCUSABLE`), so video playback and D-pad remote navigation are never interrupted.
- **🔐 Dynamic Ephemeral QR Pairing**: Single-use pairing QR codes that auto-expire every 120 seconds with a live countdown timer (`⏱️ Expires in 1:45`) and rotating 6-digit PIN. Replay-proof and immune to photo/screenshot interception.
- **🔔 Find My Phone**: Lost your phone in the cushions? Click **`[🔔 Ring My Phone]`** directly from the TV remote. The phone blasts a loud alarm and pulses vibration at maximum volume, bypassing Silent & Do Not Disturb modes via `STREAM_ALARM`.
- **📡 Native mDNS Auto-Discovery**: TVs announce themselves automatically via Zeroconf / `NsdManager` (`_notifybridge._tcp`). Phones detect active screens instantly with zero manual configuration.
- **🔇 Media Playback Spam Suppression**: Intelligently silences ongoing media player notifications (YouTube video buffering, Spotify track progress) while preserving real messages and call alerts.
- **🛡️ Privacy Shield**: On-device regex engine automatically redacts one-time passwords (OTPs), verification codes, credit card digits, and banking transactions before displaying on the big screen.
- **📶 High-Performance Wi-Fi Locks**: TV service holds `WIFI_MODE_FULL_HIGH_PERF`, `MulticastLock`, and `WakeLock` to bypass aggressive TV OEM sleep states, reducing ping latency from ~5,000ms to **under 200ms**.

---

## 📁 Repository Structure

```
TV Alerts/
├── releases/                # Ready-to-install prebuilt APKs
│   ├── TVAlerts-TV.apk      # Android TV receiver app
│   └── TVAlerts-Phone.apk   # Companion phone forwarder app
├── phone_app/               # Android phone companion module (Material 3)
│   ├── src/main/java/com/notifybridge/phone/
│   │   ├── MainActivity.java           # Device dashboard & QR pairing
│   │   ├── BridgeNotificationListener  # System notification interceptor
│   │   ├── PhoneCommandServer.java     # Local ringer server (port 8898)
│   │   ├── PhoneRinger.java            # DND/Silent bypass alarm controller
│   │   └── TvSender.java               # Network sender with retry & pairing
├── tv_app/                  # Android TV overlay module
│   ├── src/main/java/com/notifybridge/tv/
│   │   ├── MainActivity.java           # TV dashboard with live dynamic QR
│   │   ├── PairingManager.java         # Ephemeral token rotation & verification
│   │   ├── TvReceiverService.java      # NanoHTTP receiver & mDNS advertiser
│   │   └── OverlayManager.java         # WindowManager tvOS glass overlay
├── build.gradle             # Top-level Gradle build configuration
├── settings.gradle          # Module definitions
└── gradlew                  # Gradle wrapper script
```

---

## 🏗️ Architecture & Security

```
                  ┌───────────────────────────────────────────────┐
                  │                 Local Wi-Fi                   │
                  │                 (Zero Cloud)                  │
                  └───────┬───────────────────────────────┬───────┘
                          │                               │
        Port 8899 (POST /notify, /pair)      Port 8898 (POST /ring, /stop)
                          │                               │
                          ▼                               ▼
               ┌─────────────────────┐         ┌─────────────────────┐
               │    Android TV       │         │    Android Phone    │
               │   (Realme / Sony /  │         │   (Pixel / Samsung /│
               │      Google TV)     │         │      Xiaomi / etc)  │
               └─────────────────────┘         └─────────────────────┘
                 • WindowManager Overlay         • NotificationListener
                 • mDNS Advertiser               • mDNS Scanner
                 • Dynamic Pairing Token         • Background Ringer
                 • High-Perf Wi-Fi Lock          • Privacy Redactor
```

### Dynamic Ephemeral Pairing Handshake
1. The TV generates a cryptographically secure 6-digit PIN and nonce token valid for 120 seconds.
2. The phone scans the dynamic QR code (or user enters the PIN) and sends `POST /pair`.
3. The TV validates the token and client IP, adds the device to the trusted whitelist, and **immediately destroys the token**.
4. A fresh token is generated instantly for the next device.

---

## 🚀 Getting Started

### Quick Install (Prebuilt APKs)
Download the latest binaries directly from [GitHub Releases](https://github.com/OfflineDeveloper-Mac/TV-Alert/releases/latest):
1. **Android TV**: Download [**`TVAlerts-TV.apk`**](https://github.com/OfflineDeveloper-Mac/TV-Alert/releases/latest/download/TVAlerts-TV.apk) and install via ADB or a USB drive:
   ```bash
   adb install TVAlerts-TV.apk
   ```
2. **Android Phone**: Download [**`TVAlerts-Phone.apk`**](https://github.com/OfflineDeveloper-Mac/TV-Alert/releases/latest/download/TVAlerts-Phone.apk) and install on your companion phone.
3. Open **TV Alerts** on your TV, point your phone's camera at the dynamic QR code on the screen, and you're paired!

---

### Building from Source

Requires **JDK 17** and **Android SDK (API 34)**:

```bash
# Build TV App release APK
./gradlew :tv_app:assembleRelease

# Build Phone App release APK
./gradlew :phone_app:assembleRelease
```

Compiled APKs will be located in:
- `tv_app/build/outputs/apk/release/tv_app-release.apk`
- `phone_app/build/outputs/apk/release/phone_app-release.apk`

---

## 📄 License

This project is licensed under the [MIT License](LICENSE).
