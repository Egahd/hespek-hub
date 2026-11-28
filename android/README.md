# Present — stop the dumb scroll

An Android app that steps in front of your feed apps and makes you choose on purpose.

**What happens when you open Instagram / TikTok / YouTube / X / Reddit…**

1. **Breathe first.** A breathing orb runs for 5 seconds. Every extra open *that day* adds 3 more seconds (up to 30) — the friction grows with the habit.
2. **Say why.** "Something specific", "Bored / habit", "Avoiding something", "I don't know".
3. **Choose.** Bored? You get a small real‑world quest instead. Avoiding something? A nudge to do two minutes of it. Need it? Pick 2 / 5 / 10 minutes.
4. **Time's up tap.** When your minutes run out, Present comes back: *"Did you get what you came for?"*

Every time you choose real life, your **presence plant** grows a leaf (it blooms at 5). There's also a 5‑4‑3‑2‑1 **grounding** exercise and a **quest** button for when you just need something to do with your hands.

Everything is stored on the device. No accounts, no network.

## Install
Download `Present.apk` from the **present-latest** release in this repo (built automatically by GitHub Actions), open it on your phone and allow "install unknown apps".

Then in the app grant:
- **Usage access** — so it can see which app just opened
- **Display over other apps** — so it can show the pause screen
- **Notifications** (optional) — for the quiet "Present is on" notification

Some phones (Xiaomi, Oppo, Vivo…) also need *"Display pop‑up windows while running in background"* and battery optimisation turned off for Present.

## Build locally
Open `android/` in Android Studio, or run `./gradlew assembleDebug` with the Android SDK installed.
