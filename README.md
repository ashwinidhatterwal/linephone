# BSNL FTTH VoIP Dialer v2 (Android)

A proper Material 3 Android SIP dialer built with the Linphone SDK (`5.3.100`) for BSNL FTTH VoIP over home Wi-Fi.

## What's New in v2
- **Proper Dialer Interface:** 3-tab Bottom Navigation (**Keypad**, **Recents**, **Contacts**) with T9 dialpad, live SIP status indicator, and full-screen in-call / incoming call UI with ringtone, mute, speakerphone, and in-call DTMF keypad.
- **Tucked-Away Settings:** Tap the top-right **gear icon** to configure SIP Username, Password, Domain, Outbound Proxy, and auto-`0` dialing. Auto-registers on app launch once saved.
- **Shared Phone Directory & Call History:** Directly reads your phone's Contacts (with search) and Call Log, resolves caller names on incoming/outgoing calls, and logs VoIP calls back to the system Call Log when permitted.
- **Automatic BSNL `0` Prefix:** Automatically converts `+91XXXXXXXXXX`, `91XXXXXXXXXX`, and 10-digit numbers to `0XXXXXXXXXX` before dialing (without double-prepending `0`).

## Build the APK on GitHub
1. Extract this ZIP and push its contents to your GitHub repository (`main` or `master`).
2. Open the **Actions** tab and wait ~2–3 minutes for **Build Android APK** to complete.
3. Download **bsnl-voip-debug-apk** from the run's **Artifacts** and install `app-debug.apk`.
