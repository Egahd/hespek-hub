# WiFi Radar

A live radar screen showing the WiFi networks around you: how strong each one is, roughly how far away, and a **Track** mode (with Geiger-counter beeps) to physically walk toward a router.

## Run it

Needs Python 3.9+ and no other installs.

```bash
python radar.py          # scan real networks
python radar.py --demo   # simulated networks, to try it anywhere
```

Your browser opens at http://localhost:8765.

| Your computer | What it uses to scan |
|---|---|
| Windows | `netsh wlan` (built in) |
| Linux   | `nmcli` (NetworkManager) |
| macOS   | `system_profiler` (may hide names unless Location Services is allowed for Terminal) |

### View it on your phone
```bash
python radar.py --host 0.0.0.0
```
Then open `http://<your-computer-ip>:8765` on a phone on the same WiFi. The computer does the scanning.

### Options
- `--interval 3`: seconds between scans
- `--path-loss 3`: distance model. Use 2 for open space, 3 for a home or office, 4 for lots of walls.
- `--port 8765`, `--no-browser`

## How to read it
- **Distance from the centre** is estimated from signal strength (dBm). It's a rough guide; walls and bodies change it a lot.
- **Direction is not real.** A normal WiFi card can't tell which way a signal comes from, so each network gets a fixed bearing that stays put between scans.
- **To find a router:** tap it, turn on sound, and walk around. The number gets closer to 0 and the beeps get faster as you approach.

Phones and browsers can't run this on their own: web pages can't scan WiFi, and iOS doesn't let apps do it either.
