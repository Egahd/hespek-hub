# Present Pro — stop the dumb scroll

An Android app that steps in front of your feed apps and makes you choose on purpose. Bright, playful design: chunky buttons, streaks, levels, and a plant that grows as you choose real life.

**Pro:**
- **Strict mode**: no "continue" or timers; only a typed emergency pass, twice a day.
- **Accountability buddy**: share your weekly summary through your own apps (Present never sends anything itself).
- **30-day report** in Insights: daily minutes in feed apps against your goal.
- **Shorts & Reels only** (full edition): YouTube and Instagram stay usable; only the short-video feed is paused, and turning back leaves Shorts/Reels instead of the app.
- **Feel**: haptics, soft win chimes, sunburst celebrations, a growing plant, medal ribbons.

**Science-backed tools (Tools tab):**
- **If-then plans** (implementation intentions, Gollwitzer & Sheeran 2006): "If I reach for TikTok when I'm in bed, then I'll read two pages". The pause shows your plan with a *Follow my plan* button.
- **Urge surfing** (mindfulness-based relapse prevention, Bowen & Marlatt): a guided 60-second wave you can launch from the pause or the Tools tab.
- **Phone diet**: greyscale (Holte & Ferraro), notifications off for feed apps (Kushlev et al. 2016), icons off the home screen, charging outside the bedroom; a checklist with shortcuts.
- **Daily goal + bedtime**: a daily target for minutes in feed apps with a progress bar (pauses get longer once you're over it), and a night-time wind-down that pauses feeds with a sleepy nudge.

**Two pause styles** (switch under *Pause style*):

- **Quick pause** (default, one sec–style): a short breathing pause (1–15 s, default 3), then *"7 attempts to open Instagram in the last 24 hours"* with **I don't want to open Instagram** / **Continue**. Continue lets you in until you leave the app (or, optionally, for 2/5/10 minutes).
- **Deep pause**, described below.

**Instant mode (recommended):** turn on *Present instant pause* in Accessibility settings and the pause appears the moment the app opens, before the feed loads. Present only receives "which app opened" events; it never reads screen content. Without it, Present falls back to checking Usage Access about once a second. On Android 13+ sideloaded apps may first need *App info → ⋮ → Allow restricted settings*.

**Focus & limits:** focus hours (e.g. 9–17 on weekdays) block guarded apps — hold a button 5 s for a 2‑minute emergency pass. Daily allowances per app (e.g. 30 min of Instagram); once used up, the pause says so and only lets you in 5 minutes at a time.

**Plant:** grows through stages with your lifetime total (Seed → Sprout → Seedling → Flowering → Young tree → Tree) and looks thirsty on days you let more through than you turned back. Also available as a **home‑screen widget**.

**Weekly reflection:** a plain‑language summary of your week in Insights, and as a notification on Sunday evenings.

**Backup & restore:** Settings → Back up now / Restore… (JSON file, e.g. to Drive).

**Insights:** % of pauses where you turned back, a 7‑day chart of turned back vs. let through, and per‑app attempts (24h / 7 days) plus today's screen time.

**Deep pause — what happens when you open Instagram / TikTok / YouTube / X / Reddit…**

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

## Signing
CI signs with the key in the `PRESENT_KEYSTORE_B64` / `PRESENT_KEYSTORE_PASSWORD` repository secrets so each new APK installs over the previous one. Without them it falls back to a throwaway debug key.

## Build locally
Open `android/` in Android Studio, or run `./gradlew assembleDebug` with the Android SDK installed.
