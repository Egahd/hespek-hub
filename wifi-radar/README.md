# WiFi Radar

A live radar screen showing the WiFi networks around you: how strong each one is, roughly how far away, a **Track** mode (with Geiger-counter beeps) to walk toward a router, and a **direction finder**. A second tab, **Fix my WiFi**, tests your connection where you are and tells you what to do. There's also an Android version in [`android/`](android/).

## Get it

Needs Python 3.9+ and no other installs.

1. Download `radar.py` and `index.html` from the latest release into the same folder:
   https://github.com/Egahd/hespek-hub/releases/tag/wifi-radar-pc-latest
2. Run it:

```bash
python radar.py          # scan real networks
python radar.py --demo   # simulated networks, to try it anywhere
```

It **updates itself**: when a new build is out, a card appears on the page. Click **Update now** and the radar downloads it, starts it in a temporary folder to make sure it works, then swaps it in and restarts (it keeps the previous version as `radar.py.bak`). You can also click **Check for updates** at the bottom. It checks GitHub on start and every 6 hours; turn this off with `--no-update-check`. Running straight from a copy of the repo shows as `dev`.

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

The page only answers requests made to this computer's own address, and updates can only be started on the computer itself.

## Fix my WiFi
Press **Test here** where the WiFi is bad. In about 15 seconds it measures the signal, asks your router and 1.1.1.1, downloads up to 25 MB from speed.cloudflare.com, and gives one answer: the WiFi is the slow part, the internet is, or all is well. Naming the room is optional. Test more rooms and it compares them and says where to move the router. A room with no connection is saved as a dead spot. Results stay in your browser.

Below that: whether a quieter router channel is worth switching to (typical channel widths are assumed), and how your network is protected.

**Seeing only one network on a Mac?** The page says why and offers **Copy details**, which copies what macOS answered, without any network names.

## How to read it
- **Distance from the centre** is estimated from signal strength (dBm). It's a rough guide; walls and bodies change it a lot.
- **Direction:** a WiFi card can't tell which way a signal comes from. Unmeasured networks sit at placeholder positions; only ones you've measured with *Find direction* (beam line) show a real direction.
- **To find a router:** click it, turn on sound, and walk around. The number gets closer to 0 and the beeps get faster as you approach. The network you're connected to (white ring, "Connected") updates every second; the others update every scan (about 3 s).
- **Find direction:** click a network, then *Find direction*. Hold the laptop in front of you and turn 45° to the right 8 times, clicking each time; at each step the app waits for a reading taken after you turned. Your body blocks WiFi, so the signal peaks when you face the router. A computer has no compass, so the answer is relative to the way you faced at the start (for example "117° to the right of where you started"), and the radar shows that network with a beam line, with ↑ = your starting direction. If the signal is too even to tell, it says so instead of guessing. Works best on the network you're connected to.

Web pages can't scan WiFi, and iOS doesn't let apps do it either. For Android, use the app in [`android/`](android/).
