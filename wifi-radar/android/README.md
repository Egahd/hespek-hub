# WiFi Radar for Android

A native Android app that shows nearby WiFi networks on a live radar, with a **Track** mode (big live signal reading, rising/falling hint, signal graph and Geiger-counter beeps) for walking toward a router.

## Install on your phone

1. On your phone, open https://github.com/Egahd/hespek-hub/releases/download/wifi-radar-latest/WiFiRadar.apk to download the latest build.
2. Open it. Android will ask to allow installs from your browser or file app; allow it once.
3. Open **WiFi Radar** and allow **Location** (and **Nearby devices** on Android 13+). Android only gives WiFi scan results to apps with this permission. Scan results never leave your phone; the internet is only used for app updates and for the connection test you start yourself.
4. Make sure **Location** is switched on in quick settings.

Works on Android 8.0 and newer.

## The tabs

- **Radar:** the networks around you, tracking and the direction finder.
- **Fix my WiFi:** tap **Test here** where it's bad. In about 15 seconds it measures the signal, asks your router and 1.1.1.1, downloads up to 25 MB from speed.cloudflare.com over WiFi, and says whether the WiFi or the internet is the slow part. Rooms are saved and compared, dead spots included. Channel advice and network protection are below.
- **Walk map:** draws your path from your steps and turns, coloured by signal, with rings on the strongest and weakest spots. Tap **I'm in…** to name rooms. Spots without WiFi are marked with a cross. It's a sketch for one floor, not a floor plan. The walk is saved, and pauses if you leave the app. To make it more accurate:
  - When you pass a room again, tap **I'm in…** and choose **Back in …** (or **Back at the start**). The whole path is straightened to fit.
  - Tap **Measure my step length** once and walk a distance you know. Until then a step counts as 65 cm.
  - Turns come from the gyroscope if the phone has one; the compass only sets the overall direction.
- **Share walk recording** exports the raw motion, compass and signal numbers (no names, no location) so step counting can be tested against a real walk.

## Tips

- **The network you're connected to updates live every second.** It has a white ring on the radar and "Connected" in the list. It's the best one to track.
- **Other networks update every ~30 s**, evenly spaced, because Android lets an app scan only 4 times every 2 minutes. Turn that limit off and they update every 10 s, or **every 2.5 s while you're tracking or sweeping one**:
  1. Settings › About phone › tap **Build number** 7 times (this unlocks Developer options).
  2. Settings › System › **Developer options** › turn **Wi-Fi scan throttling** OFF.
- Distance is estimated from signal strength. Walls and people make it rough.
- **Find direction.** Tap a network, then *Find direction*. Hold the phone flat in front of your chest and turn slowly in a full circle (about 30 s). Your body blocks WiFi, so the signal peaks when you face the router. The app builds a "signal flower", then shows an arrow ("↻ Turn right 40°") and places that network at its real direction on the radar, which now turns with your compass. Works best on the network you're connected to (live readings) or with scan throttling off. If the signal is too even to tell, it says so instead of guessing. Sweep again after you move a few metres.
- Networks you haven't swept are shown at placeholder positions; only swept ones (with a beam line) are at their real direction.

## Updates (over the air)

The app updates itself, like Present:

- When you open it (at most every 10 minutes), or when you tap **Check for updates** at the bottom, it reads `version.json` from the `wifi-radar-latest` GitHub release.
- If there's a newer build, a card appears with what's new. Tap **Update now**. The first time, Android asks you to allow WiFi Radar to install apps; allow it, go back and tap again. Then confirm Android's install screen.
- If the in-app install is blocked, the card offers **Download in browser** instead.

Every push that changes `wifi-radar/android/` runs `.github/workflows/wifi-radar.yml`. It runs the tests, builds the APK, signs it with the same permanent key as Present (`PRESENT_KEYSTORE_B64` / `PRESENT_KEYSTORE_PASSWORD` secrets) and publishes it, so each build installs over the last.

**One-time switch:** versions 1.0–1.2 were signed with a temporary key. Uninstall them once and install from the link above; from then on updates install over the top.

## Build it yourself

Needs JDK 17+ and the Android SDK (platform 35).

```bash
./gradlew assembleRelease          # -> app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest        # Robolectric tests + a screenshot in app/build/
```

Local builds are signed with your debug key and versioned `1.2-local`, so they never look newer than a published build. Published builds come from CI.
