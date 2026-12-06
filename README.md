# LandlineFi — Fiber Wi-Fi Landline Dialer

**LandlineFi** turns your Android phone into a clean, lightweight Wi-Fi dialer for FTTH/fiber landline VoIP connections (such as BSNL FTTH).

## Highlights (v3)
- **Accidental-Tap Protection:** Tapping a row in **Recents** or **Contacts** expands an action bar (**Call**, **Keypad**, **Copy**) instead of dialing immediately. Optional **Ask confirmation before calling** toggle in Settings.
- **Smart T9 Keypad:** Live contact suggestions appear above the keypad as you type digits; tapping a suggestion fills the number without auto-calling. Includes haptic feedback and toggleable touch tones.
- **Automatic BSNL `0` Prefix:** Automatically formats `+91` / `91` / 10-digit numbers to `0XXXXXXXXXX` before calling.
- **Polished In-Call Screen:** Proximity sensor screen-off (prevents cheek taps), **Mute**, **Hold/Resume**, **DTMF Keypad**, **Speaker**, live timer, and ringtone.
- **Lite Architecture:** Uses Linphone 5.3 native `autoIterate` with foreground/background lifecycle management (no 20ms polling loop), off-main-thread Contacts/CallLog loading with `ListAdapter + DiffUtil`, IPv4-only SIP mode, and ARM-only native ABI packaging.

## Build on GitHub
1. Extract `landlinefi-v3.zip` over your repository folder and push to `main` or `master`.
2. Open **Actions → Build LandlineFi APK** and download **landlinefi-debug-apk** from **Artifacts**.
