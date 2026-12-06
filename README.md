# LandlineFi — Fiber Wi-Fi Landline Dialer (v4.1)

Clean, lightweight Android Wi-Fi dialer for FTTH/fiber landline VoIP connections (BSNL FTTH & custom SIP), targeting Android 16 (API 36).

## Fixes & Polish in v4.1
- **Fixed Edge-to-Edge Toolbar Overlap:** Top toolbar and gear icon now sit cleanly below the status bar on Android 15/16 with zero clipping.
- **Fixed Crash/Minimize When Calling:** Removed the Android 14+ `CallStyle` foreground-notification crash and permanent silent notification.
- **Polished Full-Screen Calling UI:** Opens immediately when dialing with caller avatar, live call timer, Mute, Hold, expandable DTMF keypad (with digit preview), and Speaker/Bluetooth audio picker.
- **No Proximity Sensor Screen-Off:** Removed proximity wake-lock completely; screen stays reliably visible during calls.
- **UI & Stability Refinements:** Perfectly centered auto-sizing dialpad display, higher-contrast dialpad keys, tappable SIP status bar, non-blocking contact lookups, empty states, and safe back-button handling.
