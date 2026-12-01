# WiFi Radar for Android

A native Android app that shows nearby WiFi networks on a live radar, with a **Track** mode (big live signal reading, warmer/colder hint, signal graph and Geiger-counter beeps) for walking toward a router.

## Install on your phone

1. On your phone, download **`WiFiRadar.apk`** (in the `wifi-radar` folder of this repo; tap *Download raw file* on GitHub).
2. Open it. Android will ask to allow installs from your browser or file app; allow it once.
3. Open **WiFi Radar** and allow **Location** (and **Nearby devices** on Android 13+). Android only gives WiFi scan results to apps with this permission. The app has no internet permission, so nothing leaves your phone.
4. Make sure **Location** is switched on in quick settings.

Works on Android 8.0 and newer.

## Tips

- **The network you're connected to updates live every second.** It has a white ring on the radar and "CONNECTED" in the list. It's the best one to track.
- **Other networks update slowly.** Android lets an app scan only 4 times every 2 minutes. For live tracking of any network, turn that limit off:
  1. Settings › About phone › tap **Build number** 7 times (this unlocks Developer options).
  2. Settings › System › **Developer options** › turn **Wi-Fi scan throttling** OFF.
- Distance is estimated from signal strength. Walls and people make it rough.
- Direction on the radar is not real. A phone's WiFi can't tell which way a signal comes from, so each network gets a fixed spot. Use Track mode and walk around to find it.

## Build it yourself

Needs JDK 17+ and the Android SDK (platform 35).

```bash
./gradlew assembleRelease          # -> app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest        # Robolectric tests + a screenshot in app/build/
```

The release APK is signed with the local debug key so it can be sideloaded. Because of that, an APK built on a different machine can't install over an existing copy; uninstall first.
