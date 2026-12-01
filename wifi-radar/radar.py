#!/usr/bin/env python3
"""
WiFi Radar - scan nearby WiFi access points and show them on a live radar.

Run:
    python radar.py            # real scan using your OS's WiFi tools
    python radar.py --demo     # simulated networks (works anywhere)

Then open http://localhost:8765 (it opens automatically).

Standard library only. Scanning uses:
    Windows : netsh wlan show networks mode=bssid
    Linux   : nmcli (NetworkManager)
    macOS   : system_profiler SPAirPortDataType -json
"""

import argparse
import hashlib
import json
import math
import os
import platform
import random
import re
import subprocess
import threading
import time
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))


# ----------------------------------------------------------------- helpers

def pct_to_dbm(pct):
    """Convert a 0-100 signal quality (Windows/nmcli) to approximate dBm."""
    return round(min(max(pct, 0), 100) / 2 - 100)


def channel_to_freq(ch):
    if ch is None:
        return None
    if 1 <= ch <= 13:
        return 2407 + 5 * ch
    if ch == 14:
        return 2484
    if 32 <= ch <= 177:
        return 5000 + 5 * ch
    return None


def band_of(freq):
    if not freq:
        return "?"
    if freq < 3000:
        return "2.4 GHz"
    if freq < 5925:
        return "5 GHz"
    return "6 GHz"


def estimate_distance(rssi, freq, n=3.0):
    """
    Rough distance in metres from signal strength using the log-distance
    path-loss model, with a typical -40 dBm at 1 m on 2.4 GHz (higher
    frequencies lose a little more). Walls, bodies and antennas make this
    +/- a lot - treat it as a guide, not a measurement.
    """
    f = freq or 2437
    ref = -40 - 20 * math.log10(f / 2437)          # dBm received at 1 m
    d = 10 ** ((ref - rssi) / (10 * n))
    return round(max(0.5, min(d, 100.0)), 1)


def stable_angle(key):
    """A fixed bearing per access point (WiFi gives no real direction)."""
    h = hashlib.sha1(key.encode("utf-8", "ignore")).digest()
    return int.from_bytes(h[:2], "big") / 65535 * 360


def run(cmd, timeout=20):
    return subprocess.run(
        cmd, capture_output=True, text=True, timeout=timeout,
        encoding="utf-8", errors="replace",
    ).stdout


# ---------------------------------------------------------------- scanners

def scan_windows():
    out = run(["netsh", "wlan", "show", "networks", "mode=bssid"])
    nets, ssid, auth = [], "", ""
    cur = None
    for raw in out.splitlines():
        line = raw.strip()
        m = re.match(r"^SSID\s+\d+\s*:\s*(.*)$", line)
        if m:
            ssid, auth = m.group(1).strip(), ""
            continue
        m = re.match(r"^Authentication\s*:\s*(.*)$", line)
        if m:
            auth = m.group(1).strip()
            continue
        m = re.match(r"^BSSID\s+\d+\s*:\s*([0-9a-fA-F:]{17})", line)
        if m:
            cur = {"ssid": ssid, "bssid": m.group(1).lower(), "security": auth}
            nets.append(cur)
            continue
        if cur is None:
            continue
        m = re.match(r"^Signal\s*:\s*(\d+)%", line)
        if m:
            cur["rssi"] = pct_to_dbm(int(m.group(1)))
            continue
        m = re.match(r"^Channel\s*:\s*(\d+)", line)
        if m:
            cur["channel"] = int(m.group(1))
    return nets


def _split_nmcli(line):
    """Split nmcli terse output on ':' while honouring '\\:' escapes."""
    parts, buf, esc = [], [], False
    for ch in line:
        if esc:
            buf.append(ch)
            esc = False
        elif ch == "\\":
            esc = True
        elif ch == ":":
            parts.append("".join(buf))
            buf = []
        else:
            buf.append(ch)
    parts.append("".join(buf))
    return parts


def scan_linux():
    try:
        out = run(["nmcli", "-t", "-f", "SSID,BSSID,SIGNAL,CHAN,FREQ,SECURITY",
                   "device", "wifi", "list", "--rescan", "yes"])
    except FileNotFoundError:
        raise RuntimeError("nmcli not found - install NetworkManager or use --demo")
    nets = []
    for line in out.splitlines():
        p = _split_nmcli(line)
        if len(p) < 6:
            continue
        ssid, bssid, sig, chan, freq, sec = p[:6]
        try:
            nets.append({
                "ssid": ssid, "bssid": bssid.lower(),
                "rssi": pct_to_dbm(int(sig)),
                "channel": int(chan) if chan.isdigit() else None,
                "freq": int(re.sub(r"\D", "", freq) or 0) or None,
                "security": sec,
            })
        except ValueError:
            continue
    return nets


def scan_macos():
    out = run(["system_profiler", "SPAirPortDataType", "-json"], timeout=40)
    data = json.loads(out or "{}")
    nets = []
    for block in data.get("SPAirPortDataType", []):
        for iface in block.get("spairport_airport_interfaces", []):
            groups = []
            cur = iface.get("spairport_current_network_information")
            if cur:
                groups.append([cur])
            groups.append(iface.get("spairport_airport_other_local_wireless_networks", []))
            for group in groups:
                for n in group:
                    sn = n.get("spairport_signal_noise", "")
                    m = re.search(r"(-\d+)\s*dBm", sn)
                    if not m:
                        continue
                    chm = re.match(r"(\d+)", str(n.get("spairport_network_channel", "")))
                    ssid = n.get("_name", "")
                    nets.append({
                        "ssid": ssid,
                        # macOS hides BSSIDs; build a stable pseudo id.
                        "bssid": n.get("spairport_network_bssid")
                                 or "mac-" + hashlib.md5((ssid + str(chm and chm.group(1))).encode()).hexdigest()[:10],
                        "rssi": int(m.group(1)),
                        "channel": int(chm.group(1)) if chm else None,
                        "security": n.get("spairport_security_mode", "").replace("spairport_security_mode_", ""),
                    })
    return nets


class DemoScanner:
    NAMES = ["HomeNet_5G", "TP-Link_8A2C", "Starbucks WiFi", "NETGEAR42",
             "Office-Guest", "DIRECT-HP-Printer", "", "Vodafone-7F21",
             "Pixel_Hotspot", "CoffeeBar", "Linksys00451", "eduroam"]

    def __init__(self):
        rnd = random.Random(7)
        self.aps = []
        for i, name in enumerate(self.NAMES):
            ch = rnd.choice([1, 6, 11, 36, 44, 149])
            self.aps.append({
                "ssid": name,
                "bssid": ":".join(f"{rnd.randint(0, 255):02x}" for _ in range(6)),
                "base": rnd.uniform(-88, -38),
                "channel": ch,
                "security": rnd.choice(["WPA2", "WPA2", "WPA3", "Open", "WPA2/WPA3"]),
                "phase": rnd.uniform(0, 6.28),
            })

    def scan(self):
        t = time.time()
        out = []
        for ap in self.aps:
            rssi = ap["base"] + 4 * math.sin(t / 6 + ap["phase"]) + random.uniform(-2, 2)
            if rssi < -90 and random.random() < 0.5:
                continue
            out.append({k: ap[k] for k in ("ssid", "bssid", "channel", "security")}
                       | {"rssi": round(rssi)})
        return out


# ------------------------------------------------------------ scan worker

class Radar:
    def __init__(self, demo=False, interval=3.0, path_loss=3.0):
        self.demo = DemoScanner() if demo else None
        self.interval = interval
        self.n = path_loss
        self.lock = threading.Lock()
        self.aps = {}          # bssid -> state
        self.error = None
        self.scans = 0
        self.last_scan = None
        sysname = platform.system()
        self.source = "demo" if demo else {"Windows": "netsh", "Linux": "nmcli",
                                           "Darwin": "system_profiler"}.get(sysname, sysname)
        self.scanner = (self.demo.scan if demo else
                        {"Windows": scan_windows, "Linux": scan_linux,
                         "Darwin": scan_macos}.get(sysname))

    def loop(self):
        while True:
            try:
                if not self.scanner:
                    raise RuntimeError(f"Unsupported OS '{platform.system()}' - try --demo")
                self.merge(self.scanner())
                self.error = None
            except Exception as e:  # keep the radar alive on scan errors
                self.error = str(e) or e.__class__.__name__
            time.sleep(self.interval)

    def merge(self, results):
        now = time.time()
        with self.lock:
            self.scans += 1
            self.last_scan = now
            for r in results:
                if r.get("rssi") is None:
                    continue
                key = r["bssid"] or r["ssid"]
                freq = r.get("freq") or channel_to_freq(r.get("channel"))
                ap = self.aps.get(key)
                if ap is None:
                    ap = self.aps[key] = {"bssid": key, "angle": stable_angle(key),
                                          "smooth": float(r["rssi"]), "first_seen": now,
                                          "history": []}
                ap["smooth"] = 0.6 * ap["smooth"] + 0.4 * r["rssi"]   # EMA smoothing
                ap.update(ssid=r.get("ssid", ""), rssi=r["rssi"], channel=r.get("channel"),
                          freq=freq, band=band_of(freq), security=r.get("security", ""),
                          last_seen=now)
                ap["history"] = (ap["history"] + [r["rssi"]])[-40:]
            # forget access points not seen for 60 s
            for k in [k for k, a in self.aps.items() if now - a["last_seen"] > 60]:
                del self.aps[k]

    def snapshot(self):
        now = time.time()
        with self.lock:
            aps = []
            for a in self.aps.values():
                aps.append({
                    "bssid": a["bssid"], "ssid": a["ssid"], "rssi": a["rssi"],
                    "smooth": round(a["smooth"], 1), "channel": a["channel"],
                    "band": a["band"], "security": a["security"], "angle": a["angle"],
                    "distance": estimate_distance(a["smooth"], a["freq"], self.n),
                    "age": round(now - a["last_seen"], 1), "history": a["history"],
                })
            aps.sort(key=lambda a: -a["smooth"])
            return {"aps": aps, "error": self.error, "scans": self.scans,
                    "source": self.source, "interval": self.interval,
                    "lastScan": self.last_scan, "now": now}


# ------------------------------------------------------------------ server

def make_handler(radar):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def send(self, code, body, ctype):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            if self.path.startswith("/api/scan"):
                self.send(200, json.dumps(radar.snapshot()).encode(), "application/json")
            elif self.path in ("/", "/index.html"):
                with open(os.path.join(HERE, "index.html"), "rb") as f:
                    self.send(200, f.read(), "text/html; charset=utf-8")
            else:
                self.send(404, b"not found", "text/plain")
    return Handler


def main():
    ap = argparse.ArgumentParser(description="Live WiFi radar")
    ap.add_argument("--demo", action="store_true", help="use simulated networks")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--host", default="127.0.0.1",
                    help="use 0.0.0.0 to view the radar from your phone on the same network")
    ap.add_argument("--interval", type=float, default=3.0, help="seconds between scans")
    ap.add_argument("--path-loss", type=float, default=3.0,
                    help="path-loss exponent: 2 = open space, 3 = home/office, 4 = many walls")
    ap.add_argument("--no-browser", action="store_true")
    args = ap.parse_args()

    radar = Radar(demo=args.demo, interval=args.interval, path_loss=args.path_loss)
    threading.Thread(target=radar.loop, daemon=True).start()

    server = ThreadingHTTPServer((args.host, args.port), make_handler(radar))
    url = f"http://localhost:{args.port}"
    print(f"WiFi Radar running ({radar.source}) -> {url}   (Ctrl+C to stop)")
    if not args.no_browser:
        threading.Timer(0.8, lambda: webbrowser.open(url)).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nbye")


if __name__ == "__main__":
    main()
