#!/usr/bin/env python3
"""
WiFi Radar (PC) - scan nearby WiFi access points and show them on a live radar.

Run:
    python radar.py            # real scan using your OS's WiFi tools
    python radar.py --demo     # simulated networks (works anywhere)

Then open http://localhost:8765 (it opens automatically).

Standard library only. Scanning uses:
    Windows : netsh wlan (+ the WLAN API to request fresh scans)
    Linux   : nmcli (NetworkManager) + /proc/net/wireless for live signal
    macOS   : CoreWLAN via osascript (system_profiler as a fallback)

Updates itself from the repo's "wifi-radar-pc-latest" GitHub release.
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
import sys
import tempfile
import threading
import time
import urllib.request
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

VERSION = 0  # stamped with the build number by CI; 0 = running from a source checkout
UPDATE_BASE = "https://github.com/Egahd/hespek-hub/releases/download/wifi-radar-pc-latest/"
HERE = os.path.dirname(os.path.abspath(__file__))


def version_name(v=VERSION):
    return f"build {v}" if v else "dev"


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
    """A placeholder bearing per access point (WiFi gives no real direction)."""
    h = hashlib.sha1(key.encode("utf-8", "ignore")).digest()
    return int.from_bytes(h[:2], "big") / 65535 * 360


def run(cmd, timeout=20):
    return subprocess.run(
        cmd, capture_output=True, text=True, timeout=timeout,
        encoding="utf-8", errors="replace",
    ).stdout


# ---------------------------------------------------------------- scanners

def parse_netsh_networks(out):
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


def parse_netsh_interfaces(out):
    """Connected network from `netsh wlan show interfaces` -> (bssid, dBm, ssid) or None."""
    bssid = ssid = None
    sig = None
    for raw in out.splitlines():
        line = raw.strip()
        m = re.match(r"^BSSID\s*:\s*([0-9a-fA-F:]{17})", line)
        if m:
            bssid = m.group(1).lower()
            continue
        m = re.match(r"^SSID\s*:\s*(.*)$", line)
        if m:
            ssid = m.group(1).strip()
            continue
        m = re.match(r"^Signal\s*:\s*(\d+)%", line)
        if m:
            sig = int(m.group(1))
    if bssid and sig is not None:
        return bssid, pct_to_dbm(sig), ssid or ""
    return None


def windows_request_scan():
    """Ask Windows for a fresh scan (no admin needed). netsh alone only shows a cache
    that Windows may refresh just once a minute. Results arrive a few seconds later."""
    try:
        import ctypes
        from ctypes import wintypes

        class GUID(ctypes.Structure):
            _fields_ = [("Data1", ctypes.c_ulong), ("Data2", ctypes.c_ushort),
                        ("Data3", ctypes.c_ushort), ("Data4", ctypes.c_ubyte * 8)]

        class INFO(ctypes.Structure):
            _fields_ = [("InterfaceGuid", GUID), ("strInterfaceDescription", ctypes.c_wchar * 256),
                        ("isState", ctypes.c_uint)]

        class INFO_LIST(ctypes.Structure):
            _fields_ = [("dwNumberOfItems", wintypes.DWORD), ("dwIndex", wintypes.DWORD),
                        ("InterfaceInfo", INFO * 1)]

        wlan = ctypes.windll.wlanapi
        wlan.WlanOpenHandle.argtypes = [wintypes.DWORD, ctypes.c_void_p,
                                        ctypes.POINTER(wintypes.DWORD), ctypes.POINTER(wintypes.HANDLE)]
        wlan.WlanEnumInterfaces.argtypes = [wintypes.HANDLE, ctypes.c_void_p,
                                            ctypes.POINTER(ctypes.POINTER(INFO_LIST))]
        wlan.WlanScan.argtypes = [wintypes.HANDLE, ctypes.POINTER(GUID), ctypes.c_void_p,
                                  ctypes.c_void_p, ctypes.c_void_p]
        wlan.WlanFreeMemory.argtypes = [ctypes.c_void_p]
        wlan.WlanCloseHandle.argtypes = [wintypes.HANDLE, ctypes.c_void_p]

        handle, ver = wintypes.HANDLE(), wintypes.DWORD()
        if wlan.WlanOpenHandle(2, None, ctypes.byref(ver), ctypes.byref(handle)) != 0:
            return
        try:
            plist = ctypes.POINTER(INFO_LIST)()
            if wlan.WlanEnumInterfaces(handle, None, ctypes.byref(plist)) != 0:
                return
            try:
                n = plist.contents.dwNumberOfItems
                items = (INFO * n).from_address(ctypes.addressof(plist.contents.InterfaceInfo))
                for info in items:
                    wlan.WlanScan(handle, ctypes.byref(info.InterfaceGuid), None, None, None)
            finally:
                wlan.WlanFreeMemory(plist)
        finally:
            wlan.WlanCloseHandle(handle, None)
    except Exception:
        pass  # older Windows / no WiFi adapter: fall back to the cached list


def scan_windows():
    nets = parse_netsh_networks(run(["netsh", "wlan", "show", "networks", "mode=bssid"]))
    windows_request_scan()       # fresh results for the next round
    return nets


def live_windows():
    return parse_netsh_interfaces(run(["netsh", "wlan", "show", "interfaces"], timeout=5))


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


def parse_nmcli(out):
    nets = []
    for line in out.splitlines():
        p = _split_nmcli(line)
        if len(p) < 7:
            continue
        inuse, ssid, bssid, sig, chan, freq, sec = p[:7]
        try:
            nets.append({
                "ssid": ssid, "bssid": bssid.lower(),
                "rssi": pct_to_dbm(int(sig)),
                "channel": int(chan) if chan.isdigit() else None,
                "freq": int(re.sub(r"\D", "", freq) or 0) or None,
                "security": sec,
                "connected": inuse.strip() == "*",
            })
        except ValueError:
            continue
    return nets


def scan_linux():
    try:
        out = run(["nmcli", "-t", "-f", "IN-USE,SSID,BSSID,SIGNAL,CHAN,FREQ,SECURITY",
                   "device", "wifi", "list", "--rescan", "yes"])
    except FileNotFoundError:
        raise RuntimeError("nmcli not found - install NetworkManager or use --demo")
    return parse_nmcli(out)


def parse_proc_wireless(text):
    """Live signal (dBm) of the connected network from /proc/net/wireless, or None."""
    for line in text.splitlines()[2:]:
        parts = line.split()
        if len(parts) >= 4 and parts[0].endswith(":"):
            try:
                level = float(parts[3].rstrip("."))
            except ValueError:
                continue
            if level > 0:            # some drivers report 256-based values
                level -= 256
            if level < 0:
                return None, round(level), None
    return None


def live_linux():
    try:
        with open("/proc/net/wireless") as f:
            return parse_proc_wireless(f.read())
    except OSError:
        return None


# macOS: ask CoreWLAN directly through JavaScript for Automation (built into
# osascript, nothing to install). system_profiler only reports the signal of the
# network you're connected to on recent macOS, so it's just the fallback.
MAC_SCAN_JS = r"""
ObjC.import('CoreWLAN');
var iface = $.CWWiFiClient.sharedWiFiClient.interface;
function s(v) { v = ObjC.unwrap(v); return v ? String(v) : ''; }
function ch(c) { try { return c.channelNumber; } catch (e) { return null; } }
var cur = {ssid: s(iface.ssid), bssid: s(iface.bssid), rssi: iface.rssiValue, channel: ch(iface.wlanChannel)};
var out = {current: cur, nets: []};
if (MODE === 'scan') {
  var SEC = [[0,'Open'],[1,'WEP'],[2,'WPA'],[3,'WPA/WPA2'],[4,'WPA2'],[5,'WPA2'],[6,'WEP'],
             [7,'WPA-Ent'],[8,'WPA-Ent'],[9,'WPA2-Ent'],[10,'WPA2-Ent'],[11,'WPA3'],[12,'WPA3-Ent'],[13,'WPA2/WPA3']];
  var set = iface.scanForNetworksWithNameError(null, null);
  var arr = set.allObjects;
  for (var i = 0; i < arr.count; i++) {
    var n = arr.objectAtIndex(i), sec = '';
    for (var j = SEC.length - 1; j >= 0; j--) {
      try { if (n.supportsSecurity(SEC[j][0])) { sec = SEC[j][1]; break; } } catch (e) {}
    }
    out.nets.push({ssid: s(n.ssid), bssid: s(n.bssid), rssi: n.rssiValue, channel: ch(n.wlanChannel), security: sec});
  }
}
JSON.stringify(out);
"""


def corewlan(mode, timeout=30):
    out = run(["osascript", "-l", "JavaScript", "-e", f"var MODE = '{mode}';" + MAC_SCAN_JS], timeout=timeout)
    return json.loads(out or "{}")


def parse_corewlan(data):
    """Turn the CoreWLAN JSON into scan results. Without Location access macOS
    hides names and BSSIDs, so those networks get a pseudo id from their channel."""
    cur = data.get("current") or {}
    nets, rank = [], {}
    raw = sorted((n for n in data.get("nets", []) if isinstance(n.get("rssi"), int) and n["rssi"] < 0),
                 key=lambda n: -n["rssi"])
    # which scanned network is the one we're connected to
    conn = None
    if cur.get("bssid"):
        conn = next((n for n in raw if n.get("bssid") == cur["bssid"]), None)
    if conn is None and cur.get("ssid"):
        conn = next((n for n in raw if n.get("ssid") == cur["ssid"] and n.get("channel") == cur.get("channel")), None)
    if conn is None and cur.get("channel") and isinstance(cur.get("rssi"), int) and cur["rssi"] < 0:
        same = [n for n in raw if n.get("channel") == cur["channel"]]
        conn = min(same, key=lambda n: abs(n["rssi"] - cur["rssi"]), default=None)
    for n in raw:
        ssid, chn = n.get("ssid") or "", n.get("channel")
        if n.get("bssid"):
            key = n["bssid"]
        elif ssid:
            key = "mac-" + hashlib.md5((ssid + str(chn)).encode()).hexdigest()[:10]
        else:
            rank[chn] = rank.get(chn, 0) + 1
            key = f"mac-ch{chn}-{rank[chn]}"
        if n is conn and not ssid:
            ssid = cur.get("ssid", "")
        nets.append({"ssid": ssid, "bssid": key, "rssi": n["rssi"], "channel": chn,
                     "security": n.get("security", ""), "connected": n is conn})
    return nets


def scan_macos():
    try:
        nets = parse_corewlan(corewlan("scan"))
        if nets:
            return nets
    except Exception:
        pass
    return scan_macos_profiler()


def live_macos():
    cur = corewlan("live", timeout=5).get("current") or {}
    rssi = cur.get("rssi")
    if not isinstance(rssi, int) or rssi >= 0:
        return None
    return cur.get("bssid") or None, rssi, cur.get("ssid") or None


def scan_macos_profiler():
    out = run(["system_profiler", "SPAirPortDataType", "-json"], timeout=40)
    data = json.loads(out or "{}")
    nets = []
    for block in data.get("SPAirPortDataType", []):
        for iface in block.get("spairport_airport_interfaces", []):
            groups = []
            cur = iface.get("spairport_current_network_information")
            if cur:
                groups.append(([cur], True))
            groups.append((iface.get("spairport_airport_other_local_wireless_networks", []), False))
            for group, is_current in groups:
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
                        "connected": is_current,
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
                "base": -46 if i == 0 else rnd.uniform(-88, -38),
                "channel": ch,
                "security": rnd.choice(["WPA2", "WPA2", "WPA3", "Open", "WPA2/WPA3"]),
                "phase": rnd.uniform(0, 6.28),
            })

    def level(self, ap):
        t = time.time()
        return round(ap["base"] + 4 * math.sin(t / 6 + ap["phase"]) + random.uniform(-2, 2))

    def scan(self):
        out = []
        for i, ap in enumerate(self.aps):
            rssi = self.level(ap)
            if rssi < -90 and random.random() < 0.5:
                continue
            out.append({k: ap[k] for k in ("ssid", "bssid", "channel", "security")}
                       | {"rssi": rssi, "connected": i == 0})
        return out

    def live(self):
        ap = self.aps[0]                      # pretend we're connected to the first one
        return ap["bssid"], self.level(ap), ap["ssid"]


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
        self.connected = None  # bssid of the network this computer is connected to
        sysname = platform.system()
        self.source = "demo" if demo else {"Windows": "netsh", "Linux": "nmcli",
                                           "Darwin": "CoreWLAN"}.get(sysname, sysname)
        self.scanner = (self.demo.scan if demo else
                        {"Windows": scan_windows, "Linux": scan_linux,
                         "Darwin": scan_macos}.get(sysname))
        # live (every second) reading of the connected network, where the OS offers one
        self.live = (self.demo.live if demo else
                     {"Windows": live_windows, "Linux": live_linux,
                      "Darwin": live_macos}.get(sysname))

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

    def live_loop(self):
        while self.live:
            try:
                r = self.live()
                if r:
                    self.merge_live(*r)
            except Exception:
                pass
            time.sleep(1.0)

    def _sample(self, ap, rssi, now):
        ap["smooth"] = 0.6 * ap["smooth"] + 0.4 * rssi       # EMA smoothing
        ap["rssi"] = rssi
        ap["last_seen"] = now
        ap["sample_time"] = now                             # when this reading was measured
        ap["history"] = (ap["history"] + [rssi])[-40:]

    def _get(self, key, rssi, now):
        ap = self.aps.get(key)
        if ap is None:
            ap = self.aps[key] = {"bssid": key, "angle": stable_angle(key), "smooth": float(rssi),
                                  "first_seen": now, "history": [], "ssid": "", "channel": None,
                                  "freq": None, "band": "?", "security": ""}
        return ap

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
                ap = self._get(key, r["rssi"], now)
                ap.update(ssid=r.get("ssid", ""), channel=r.get("channel"),
                          freq=freq, band=band_of(freq), security=r.get("security", ""))
                if r.get("connected"):
                    self.connected = key
                # the live reader keeps the connected network fresh every second
                if not (self.live and key == self.connected and now - ap.get("sample_time", 0) < 2):
                    self._sample(ap, r["rssi"], now)
            # forget access points not seen for 60 s
            for k in [k for k, a in self.aps.items() if now - a["last_seen"] > 60]:
                del self.aps[k]

    def merge_live(self, bssid, rssi, ssid):
        now = time.time()
        with self.lock:
            key = bssid or self.connected
            if not key:
                return
            self.connected = key
            ap = self._get(key, rssi, now)
            if ssid and not ap["ssid"]:
                ap["ssid"] = ssid
            self._sample(ap, rssi, now)

    def snapshot(self):
        now = time.time()
        with self.lock:
            aps = []
            for a in self.aps.values():
                conn = a["bssid"] == self.connected
                aps.append({
                    "bssid": a["bssid"], "ssid": a["ssid"], "rssi": a["rssi"],
                    "smooth": round(a["smooth"], 1), "channel": a["channel"],
                    "band": a["band"], "security": a["security"], "angle": a["angle"],
                    "distance": estimate_distance(a["smooth"], a["freq"], self.n),
                    "age": round(now - a["last_seen"], 1), "history": a["history"],
                    "sampleTime": a.get("sample_time", 0),
                    "connected": conn, "live": bool(conn and self.live),
                })
            aps.sort(key=lambda a: -a["smooth"])
            return {"aps": aps, "error": self.error, "scans": self.scans,
                    "source": self.source, "interval": self.interval,
                    "lastScan": self.last_scan, "now": now}


# ----------------------------------------------------------------- updates

def validate_update(src, html, version):
    """Refuse anything that isn't a complete WiFi Radar of the advertised version."""
    compile(src, "radar.py", "exec")                         # must be valid Python
    if not re.search(rf"^VERSION = {int(version)}\b", src, re.M):
        raise ValueError("downloaded radar.py has the wrong version")
    if "<title>WiFi Radar</title>" not in html or "/api/scan" not in html:
        raise ValueError("downloaded index.html looks incomplete")


class Updater:
    """Checks the GitHub release for a newer build; installs it and restarts on request."""

    CHECK_EVERY = 6 * 3600

    def __init__(self, enabled=True):
        self.enabled = enabled
        self.info = None          # {"version", "versionName", "notes"} when newer than us
        self.state = "idle"       # idle | checking | downloading | restarting | error
        self.error = None
        self.on_restart = None

    def _get(self, name, timeout=20):
        req = urllib.request.Request(UPDATE_BASE + name + f"?t={int(time.time())}",
                                     headers={"Cache-Control": "no-cache", "User-Agent": "wifi-radar"})
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.read().decode("utf-8")

    def check(self):
        self.state, self.error = "checking", None
        try:
            info = json.loads(self._get("version.json", timeout=10))
            self.info = info if int(info.get("version", 0)) > VERSION else None
            self.state = "idle"
        except Exception as e:
            self.state, self.error = "error", f"Couldn't check for updates ({e.__class__.__name__})"
        return self.info

    def loop(self):
        while self.enabled:
            self.check()
            time.sleep(self.CHECK_EVERY)

    def apply(self):
        info = self.info
        if not info or self.state in ("downloading", "restarting"):
            return
        self.state, self.error = "downloading", None
        try:
            src, html = self._get("radar.py"), self._get("index.html")
            validate_update(src, html, info["version"])
            for name, body in (("radar.py", src), ("index.html", html)):
                path = os.path.join(HERE, name)
                if os.path.exists(path):
                    with open(path, "rb") as f, open(path + ".bak", "wb") as b:
                        b.write(f.read())       # keep the previous version, just in case
                fd, tmp = tempfile.mkstemp(dir=HERE, prefix=".update-")
                with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as f:
                    f.write(body)
                os.replace(tmp, path)
            self.state = "restarting"
            threading.Timer(0.8, self.on_restart or restart).start()
        except Exception as e:
            self.state, self.error = "error", f"Update failed: {e}"

    def status(self):
        return {"version": VERSION, "versionName": version_name(), "update": self.info,
                "state": self.state, "error": self.error, "enabled": self.enabled}


def restart():
    """Start the freshly installed radar.py with the same options."""
    args = [sys.executable, os.path.join(HERE, "radar.py")] + \
        [a for a in sys.argv[1:] if a != "--no-browser"] + ["--no-browser"]
    if os.name == "nt":
        subprocess.Popen(args)
        os._exit(0)
    os.execv(sys.executable, args)


# ------------------------------------------------------------------ server

def make_handler(radar, updater):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def send(self, code, body, ctype):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def json(self, obj, code=200):
            self.send(code, json.dumps(obj).encode(), "application/json")

        def do_GET(self):
            if self.path.startswith("/api/scan"):
                self.json(radar.snapshot())
            elif self.path.startswith("/api/version"):
                if "check=1" in self.path:
                    updater.check()
                self.json(updater.status())
            elif self.path in ("/", "/index.html"):
                with open(os.path.join(HERE, "index.html"), "rb") as f:
                    self.send(200, f.read(), "text/html; charset=utf-8")
            else:
                self.send(404, b"not found", "text/plain")

        def do_POST(self):
            if self.path.startswith("/api/update"):
                threading.Thread(target=updater.apply, daemon=True).start()
                self.json({"ok": True}, 202)
            else:
                self.send(404, b"not found", "text/plain")
    return Handler


def serve(host, port, handler):
    # after a self-update the old process may still be letting go of the port
    for attempt in range(20):
        try:
            return ThreadingHTTPServer((host, port), handler)
        except OSError:
            if attempt == 19:
                raise
            time.sleep(0.5)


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
    ap.add_argument("--no-update-check", action="store_true", help="don't look for new versions")
    args = ap.parse_args()

    radar = Radar(demo=args.demo, interval=args.interval, path_loss=args.path_loss)
    threading.Thread(target=radar.loop, daemon=True).start()
    threading.Thread(target=radar.live_loop, daemon=True).start()
    updater = Updater(enabled=not args.no_update_check)
    threading.Thread(target=updater.loop, daemon=True).start()

    server = serve(args.host, args.port, make_handler(radar, updater))
    url = f"http://localhost:{args.port}"
    print(f"WiFi Radar {version_name()} running ({radar.source}) -> {url}   (Ctrl+C to stop)")
    if not args.no_browser:
        threading.Timer(0.8, lambda: webbrowser.open(url)).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nbye")


if __name__ == "__main__":
    main()
