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
import ipaddress
import json
import math
import os
import platform
import random
import re
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request
import webbrowser
import socketserver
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
function s(v) { try { v = ObjC.unwrap(v); return v ? String(v) : ''; } catch (e) { return ''; } }
// 64-bit integers can cross this bridge as text, so always convert
function num(f) { try { var n = Number(f()); return isNaN(n) ? null : n; } catch (e) { return null; } }
function nil(o) { try { return !o || o.isNil(); } catch (e) { return false; } }
var cur = {ssid: s(iface.ssid), bssid: s(iface.bssid), rssi: num(function () { return iface.rssiValue; }),
           channel: num(function () { return iface.wlanChannel.channelNumber; })};
var out = {current: cur, nets: [], error: ''};
if (MODE === 'scan') {
  var SEC = [[0,'Open'],[1,'WEP'],[2,'WPA'],[3,'WPA/WPA2'],[4,'WPA2'],[5,'WPA2'],[6,'WEP'],
             [7,'WPA-Ent'],[8,'WPA-Ent'],[9,'WPA2-Ent'],[10,'WPA2-Ent'],[11,'WPA3'],[12,'WPA3-Ent'],[13,'WPA2/WPA3']];
  var set = null;
  if (nil(iface)) out.error = 'WiFi is switched off, or this Mac has none';
  else try { set = iface.scanForNetworksWithNameError(null, null); } catch (e) { out.error = String(e); }
  if (!nil(iface) && nil(set)) {        // refused or busy: use what macOS found last
    out.error = out.error || 'macOS returned no scan results';
    try { set = iface.cachedScanResults; } catch (e) { out.error = String(e); }
  }
  var arr = nil(set) ? null : set.allObjects, count = arr ? num(function () { return arr.count; }) : 0;
  for (var i = 0; i < count; i++) {
    var n = arr.objectAtIndex(i), sec = '';
    for (var j = SEC.length - 1; j >= 0; j--) {
      try { if (n.supportsSecurity(SEC[j][0])) { sec = SEC[j][1]; break; } } catch (e) {}
    }
    out.nets.push({ssid: s(n.ssid), bssid: s(n.bssid), rssi: num(function () { return n.rssiValue; }),
                   channel: num(function () { return n.wlanChannel.channelNumber; }), security: sec});
  }
}
JSON.stringify(out);
"""


def corewlan(mode, timeout=30):
    p = subprocess.run(["osascript", "-l", "JavaScript", "-e", f"var MODE = '{mode}';" + MAC_SCAN_JS],
                       capture_output=True, text=True, timeout=timeout, encoding="utf-8", errors="replace")
    if not p.stdout.strip():
        raise RuntimeError(p.stderr.strip()[-200:] or f"osascript stopped with code {p.returncode}")
    return json.loads(p.stdout)


def _int(v):
    try:
        return int(float(v))
    except (TypeError, ValueError):
        return None


def parse_corewlan(data):
    """Turn the CoreWLAN JSON into scan results. Without Location access macOS
    hides names and BSSIDs, so those networks get a pseudo id from their channel."""
    def clean(n):
        return dict(n, rssi=_int(n.get("rssi")), channel=_int(n.get("channel")))
    cur = clean(data.get("current") or {})
    nets, rank = [], {}
    raw = sorted((n for n in map(clean, data.get("nets", [])) if n["rssi"] is not None and n["rssi"] < 0),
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
        elif n is conn:
            key = "mac-connected"          # the others may swap places, this one never does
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


SCAN_NOTE = None      # why the list is incomplete, shown on the page
SCAN_DETAILS = {}     # what macOS answered, without names, for the "Copy details" button


def scan_macos():
    global SCAN_NOTE, SCAN_DETAILS
    data, nets = {}, []
    try:
        data = corewlan("scan")
        nets = parse_corewlan(data)
        why = data.get("error") or ("" if len(nets) > 1 else f"{len(data.get('nets', []))} networks returned, {len(nets)} with a signal level")
    except Exception as e:
        why = str(e) or e.__class__.__name__
    SCAN_NOTE = f"macOS may be hiding nearby networks from the radar. Reason: {why}" if why else None
    SCAN_DETAILS = {"build": VERSION, "macOS": platform.mac_ver()[0], "python": platform.python_version(), "problem": why,
                    "returned": len(data.get("nets", [])), "usable": len(nets),
                    "sample": [{k: (bool(v) if k in ("ssid", "bssid") else repr(v)) for k, v in n.items()}
                               for n in data.get("nets", [])[:5]]}
    return nets or scan_macos_profiler()


def live_macos():
    cur = corewlan("live", timeout=5).get("current") or {}
    rssi = _int(cur.get("rssi"))
    if rssi is None or rssi >= 0:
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
        self.last_live = 0     # when the live reader last saw a connection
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
            # left the network: neither this scan nor the live reader sees a connection
            if not any(r.get("connected") for r in results) and now - self.last_live > 5:
                self.connected = None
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
            self.last_live = now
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
                    "lastScan": self.last_scan, "now": now, "note": SCAN_NOTE}


# -------------------------------------------------------- connection check

def parse_gateway(system, out):
    """The router's address from the operating system's routing table."""
    if system == "Darwin":                                   # route -n get default
        m = re.search(r"gateway:\s*(\d+(?:\.\d+){3})", out)
        return m and m.group(1)
    if system == "Windows":                                  # route print -4 0.0.0.0
        m = re.search(r"0\.0\.0\.0\s+0\.0\.0\.0\s+(\d+(?:\.\d+){3})", out)
        return m and m.group(1)
    for line in out.splitlines()[1:]:                        # /proc/net/route
        f = line.split()
        if len(f) > 2 and f[1] == "00000000" and f[2] != "00000000":
            return ".".join(str(b) for b in reversed(bytes.fromhex(f[2])))
    return None


def gateway():
    system = platform.system()
    if system == "Linux":
        with open("/proc/net/route") as f:
            return parse_gateway(system, f.read())
    cmd = ["route", "-n", "get", "default"] if system == "Darwin" else ["route", "print", "-4", "0.0.0.0"]
    return parse_gateway(system, run(cmd, timeout=5))


def parse_ping(out):
    """Reply times in ms. Only reply lines carry a TTL, in every language Windows speaks."""
    times = []
    for line in out.splitlines():
        m = "ttl" in line.lower() and re.search(r"[=<]\s*(\d+(?:[.,]\d+)?)\s*ms", line)
        if m:
            times.append(float(m.group(1).replace(",", ".")))
    return times


def ping(ip):
    system = platform.system()
    if system == "Windows":
        return parse_ping(run(["ping", "-n", "5", "-w", "1000", ip], timeout=15)), 5
    if not shutil.which("ping"):
        return [], 0
    wait = "1000" if system == "Darwin" else "1"            # macOS counts in ms, Linux in s
    return parse_ping(run(["ping", "-c", "10", "-i", "0.2", "-W", wait, ip], timeout=15)), 10


def median(v):
    return round(sorted(v)[len(v) // 2], 1) if v else None


def connection_check():
    """Times to the router and to the internet. The page measures download speed itself."""
    try:
        gw = gateway()
        got, sent = ping(gw) if gw else ([], 0)
    except Exception:
        got, sent = [], 0
    net, failed = [], 0
    while len(net) + failed < 8 and failed < 3:
        t = time.perf_counter()
        try:
            socket.create_connection(("1.1.1.1", 443), timeout=1.5).close()
            net.append((time.perf_counter() - t) * 1000)
        except OSError:
            failed += 1
    try:
        names = bool(socket.getaddrinfo("speed.cloudflare.com", 443))
    except OSError:
        names = False
    return {"routerMs": median(got), "routerLoss": max(0.0, 1 - len(got) / sent) if sent else 1.0,
            "netMs": median(net), "netLoss": failed / (len(net) + failed), "names": names}


# ----------------------------------------------------------------- updates

def validate_update(src, html, version):
    """Refuse anything that isn't a complete WiFi Radar of the advertised version."""
    compile(src, "radar.py", "exec")                         # must be valid Python
    if not re.search(rf"^VERSION = {int(version)}\b", src, re.M):
        raise ValueError("downloaded radar.py has the wrong version")
    if "<title>WiFi Radar</title>" not in html or "/api/scan" not in html:
        raise ValueError("downloaded index.html looks incomplete")


def trial_run(src, html, timeout=45):
    """Start the new version from a temporary folder and make sure it really works.
    A version that can't start could never offer the update that repairs it."""
    folder = tempfile.mkdtemp(prefix="wifi-radar-")
    proc = None
    try:
        for name, body in (("radar.py", src), ("index.html", html)):
            with open(os.path.join(folder, name), "w", encoding="utf-8", newline="\n") as f:
                f.write(body)
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            port = s.getsockname()[1]
        proc = subprocess.Popen([sys.executable, os.path.join(folder, "radar.py"), "--demo", "--no-browser",
                                 "--no-update-check", "--port", str(port)],
                                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        local = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        end = time.time() + timeout
        while time.time() < end and proc.poll() is None:
            try:
                scan = json.loads(local.open(f"http://127.0.0.1:{port}/api/scan", timeout=2).read())
                page = local.open(f"http://127.0.0.1:{port}/", timeout=2).read()
                if scan["aps"] and page:
                    return
            except (OSError, ValueError, KeyError):
                pass
            time.sleep(0.2)
        raise RuntimeError("the new version didn't start properly, so your current one was kept")
    finally:
        if proc:
            proc.kill()
            proc.wait()
        shutil.rmtree(folder, ignore_errors=True)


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
        url = UPDATE_BASE + name + f"?t={int(time.time())}"
        req = urllib.request.Request(url, headers={"Cache-Control": "no-cache", "User-Agent": "wifi-radar"})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read().decode("utf-8")
        except urllib.error.URLError as e:
            # Python on a Mac doesn't know certificates added to the Keychain (antivirus, VPN,
            # work networks). macOS's own curl does, and still verifies the server.
            if not isinstance(e.reason, ssl.SSLCertVerificationError) or platform.system() != "Darwin":
                raise
            p = subprocess.run(["/usr/bin/curl", "-fsSL", "--max-time", str(timeout), url], capture_output=True)
            if p.returncode:
                raise RuntimeError(p.stderr.decode("utf-8", "replace").strip()[-160:] or "curl failed") from e
            return p.stdout.decode("utf-8")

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
            trial_run(src, html)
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

def host_allowed(host):
    """Names a browser may use for this server. An unknown name means some website has pointed its own
    address at this computer (DNS rebinding); a plain IP address or this computer's name can't be faked."""
    name = re.sub(r":\d+$", "", (host or "").strip()).strip("[]").lower()
    own = socket.gethostname().lower()
    if name in ("localhost", own, own.split(".")[0], own.split(".")[0] + ".local"):
        return True
    try:
        ipaddress.ip_address(name)
        return True
    except ValueError:
        return False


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

        def refused(self):
            host, origin = self.headers.get("Host"), self.headers.get("Origin")
            other_site = self.command == "POST" and origin is not None and origin.split("://")[-1] != host
            if host_allowed(host) and not other_site:
                return False
            self.send(403, b"not allowed", "text/plain")
            return True

        def do_GET(self):
            if self.refused():
                return
            if self.path.startswith("/api/scan"):
                self.json(radar.snapshot())
            elif self.path.startswith("/api/details"):
                self.json(SCAN_DETAILS)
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
            if self.refused():
                return
            if self.path.startswith("/api/update"):
                if not ipaddress.ip_address(self.client_address[0]).is_loopback:
                    return self.send(403, b"update from the computer itself", "text/plain")
                threading.Thread(target=updater.apply, daemon=True).start()
                self.json({"ok": True}, 202)
            elif self.path.startswith("/api/check"):
                self.json({"routerMs": 4.0, "routerLoss": 0.0, "netMs": 17.0, "netLoss": 0.0, "names": True, "demo": True}
                          if radar.demo else connection_check())
            else:
                self.send(404, b"not found", "text/plain")
    return Handler


class Server(ThreadingHTTPServer):
    def server_bind(self):
        # the standard version also looks up this computer's name, which can hang for half a minute on a Mac
        socketserver.TCPServer.server_bind(self)
        self.server_name, self.server_port = self.server_address[:2]


def serve(host, port, handler):
    # after a self-update the old process may still be letting go of the port
    for attempt in range(20):
        try:
            return Server((host, port), handler)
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
