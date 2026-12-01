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
- **Other networks update every ~30 s**, evenly spaced, because Android lets an app scan only 4 times every 2 minutes. Turn that limit off and they update every 10 s, or **every 2.5 s while you're tracking or sweeping one**:
  1. Settings › About phone › tap **Build number** 7 times (this unlocks Developer options).
  2. Settings › System › **Developer options** › turn **Wi-Fi scan throttling** OFF.
- Distance is estimated from signal strength. Walls and people make it rough.
- **🧭 Find direction.** Tap a network, then *Find direction*. Hold the phone flat in front of your chest and turn slowly in a full circle (about 30 s). Your body blocks WiFi, so the signal peaks when you face the router. The app builds a "signal flower", then shows an arrow ("↻ Turn right 40°") and places that network at its real direction on the radar, which now turns with your compass. Works best on the network you're connected to (live readings) or with scan throttling off. Sweep again after you move a few metres.
- Networks you haven't swept are shown at placeholder positions; only swept ones (with a beam line) are at their real direction.

## Build it yourself

Needs JDK 17+ and the Android SDK (platform 35).

```bash
./gradlew assembleRelease          # -> app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest        # Robolectric tests + a screenshot in app/build/
```

The release APK is signed with the local debug key so it can be sideloaded. Because of that, an APK built on a different machine can't install over an existing copy; uninstall first.
