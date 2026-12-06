# BSNL FTTH VoIP Dialer (Android)

Minimal Android SIP dialer built with the Linphone SDK (`5.3.100`) to make and receive BSNL FTTH landline VoIP calls directly over home Wi-Fi.

## Build the APK on GitHub
1. Extract this ZIP and push the files to a new GitHub repository (`main` or `master` branch).
2. Open the **Actions** tab in your GitHub repository.
3. Wait ~2–3 minutes for **Build Android APK** to finish.
4. Download **bsnl-voip-debug-apk** from the run's **Artifacts** section, extract it, and install `app-debug.apk` on your phone.

## BSNL ONT Router Setup
BSNL VoIP runs on a private `10.x.x.x` Voice VLAN:
1. Get your SIP Username (`+91<STD><NUMBER>`), SIP Password, SIP Domain (e.g., `rj.ftth.ims.bsnl.in`), and Outbound Proxy IP from your ONT's **Application → VoIP** page.
2. Add a **Static Route** on your ONT routing the SIP proxy subnet (e.g., `10.0.0.0/255.0.0.0`) through your **Voice WAN** interface.
3. Disable **SIP ALG** if calls connect without audio.
4. Disable VoIP registration on the ONT itself while using the phone app to avoid dual-registration conflicts.
