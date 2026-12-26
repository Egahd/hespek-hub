# WiFi Radar

A live radar screen showing the WiFi networks around you: how strong each one is, roughly how far away, a **Track** mode (with Geiger-counter beeps) to walk toward a router, and a **direction finder**. Three more tabs help you fix bad WiFi: **Rooms**, **Channels** and **Check**. There's also an Android version in [`android/`](android/).

## Get it

Needs Python 3.9+ and no other installs.

1. Download `radar.py` and `index.html` from the latest release into the same folder:
   https://github.com/Egahd/hespek-hub/releases/tag/wifi-radar-pc-latest
2. Run it:

```bash
python radar.py          # scan real networks
python radar.py --demo   # simulated networks, to try it anywhere
```

It **updates itself**: when a new build is out, a card appears on the page. Click **Update now** and the radar downloads it, checks it, and restarts (it keeps the previous version as `radar.py.bak`). You can also click **Check for updates** at the bottom. It checks GitHub on start and every 6 hours; turn this off with `--no-update-check`. Running straight from a copy of the repo shows as `dev`.

Your browser opens at http://localhost:8765.

| Your computer | What it uses to scan |
|---|---|
| Windows | `netsh wlan` (built in). Also asks Windows for a fresh scan each round, and reads your connected network live every second. |
| Linux   | `nmcli` (NetworkManager), plus `/proc/net/wireless` for a live reading of your connected network every second |
| macOS   | CoreWLAN through `osascript` (built in), with a live reading of the connected network; names may show as "hidden" unless Location Services is allowed for Terminal |

### View it on your phone
```bash
python radar.py --host 0.0.0.0
```
Then open `http://<your-computer-ip>:8765` on a phone on the same WiFi. The computer does the scanning.

### Options
- `--interval 3`: seconds between scans
- `--path-loss 3`: distance model. Use 2 for open space, 3 for a home or office, 4 for lots of walls.
- `--port 8765`, `--no-browser`

## The tabs
- **Rooms:** carry the laptop to each room, name it and measure for 12 seconds. You get a ranked list, what each spot is good for, and where to move the router. A room with no connection is saved as a dead spot. Measure again after a change to see if it helped. Results stay in your browser.
- **Channels:** shows which networks share your router's channel and whether a quieter one is worth switching to. Computers don't report channel width, so typical widths are assumed.
- **Check:** "is it the WiFi or the internet?" It times your router and 1.1.1.1, and downloads up to 25 MB from speed.cloudflare.com, only when you press the button. It also says how your network is protected.

## How to read it
- **Distance from the centre** is estimated from signal strength (dBm). It's a rough guide; walls and bodies change it a lot.
- **Direction:** a WiFi card can't tell which way a signal comes from. Unmeasured networks sit at placeholder positions; only ones you've measured with *Find direction* (beam line) show a real direction.
- **To find a router:** click it, turn on sound, and walk around. The number gets closer to 0 and the beeps get faster as you approach. The network you're connected to (white ring, "Connected") updates every second; the others update every scan (about 3 s).
- **Find direction:** click a network, then *Find direction*. Hold the laptop in front of you and turn 45° to the right 8 times, clicking each time; at each step the app waits for a reading taken after you turned. Your body blocks WiFi, so the signal peaks when you face the router. A computer has no compass, so the answer is relative to the way you faced at the start (e.g. "117° to the RIGHT of where you started"), and the radar shows that network with a beam line, with ↑ = your starting direction. Works best on the network you're connected to.

Web pages can't scan WiFi, and iOS doesn't let apps do it either. For Android, use the app in [`android/`](android/).
