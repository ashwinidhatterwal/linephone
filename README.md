# LandlineFi — Fiber Wi-Fi Landline Dialer (v4.0)

**LandlineFi** turns your Android phone into a full daily-driver Wi-Fi dialer for FTTH/fiber landline VoIP connections (such as BSNL FTTH), targeting Android 16 (API 36).

## What's New in v4.0
- **Background Incoming Calls & Lock-Screen Alerts:** Lightweight `phoneCall` Foreground Service with native Android `CallStyle` notifications (Answer/Decline/Hangup right from the notification shade or lock screen).
- **Home Wi-Fi Auto-Toggle:** Automatically registers on Wi-Fi (or your specific saved Home Wi-Fi SSID) and cleanly disconnects on mobile data to save battery.
- **Bluetooth & Audio Output Picker:** Switch between **Earpiece**, **Speaker**, **Bluetooth**, and **Wired Headset** during calls, with automatic audio focus (pauses music/videos during calls).
- **Favorites & Speed Dial (Keys 2–9):** Pin favorite contacts to a quick strip at the top of Contacts and assign long-press speed dial keys `2`–`9` on the Keypad.
- **ISP Quick-Setup Presets:** Switch between **BSNL FTTH (India)** and **Custom SIP** in Settings.
- **Dark Mode & Dynamic Colors:** Full Material 3 `DayNight` support with System/Light/Dark theme picker, Material You dynamic colors, and Android 15/16 edge-to-edge inset handling.
- **Play Store Ready (API 36):** Targets `compileSdk = 36` / `targetSdk = 36` with a dedicated **Build Signed Play Store AAB** workflow.

## Building on GitHub
1. **Debug APK (Automatic):** Push to `main` or `master` → download **landlinefi-debug-apk** from **Actions → Build LandlineFi APK**.
2. **Signed Play Store AAB (Manual):** Add `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` in **Repo Settings → Secrets → Actions**, then run **Actions → Build Signed Play Store AAB** manually.
