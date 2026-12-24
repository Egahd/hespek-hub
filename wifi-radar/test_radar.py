"""Tests for the PC radar: python -m unittest test_radar (no WiFi needed)."""
import os
import shutil
import tempfile
import unittest

import radar


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


NETSH_NETWORKS = """
Interface name : Wi-Fi
SSID 1 : HomeNet
    Authentication          : WPA2-Personal
    BSSID 1                 : aa:bb:cc:dd:ee:01
         Signal             : 88%
         Channel            : 36
    BSSID 2                 : aa:bb:cc:dd:ee:02
         Signal             : 40%
         Channel            : 6
SSID 2 :
    Authentication          : Open
    BSSID 1                 : 11:22:33:44:55:66
         Signal             : 20%
         Channel            : 11
"""

NETSH_INTERFACES = """
There is 1 interface on the system:

    Name                   : Wi-Fi
    Description            : Intel(R) Wi-Fi 6 AX201 160MHz
    State                  : connected
    SSID                   : HomeNet
    BSSID                  : aa:bb:cc:dd:ee:01
    Network type           : Infrastructure
    Radio type             : 802.11ax
    Channel                : 36
    Receive rate (Mbps)    : 1201
    Signal                 : 92%
    Profile                : HomeNet
"""

PROC_WIRELESS = """Inter-| sta-|   Quality        |   Discarded packets               | Missed | WE
 face | tus | link level noise |  nwid  crypt   frag  retry   misc | beacon | 22
wlp2s0: 0000   60.  -50.  -256        0      0      0      0     21        0
"""


class Parsers(unittest.TestCase):
    def test_netsh_networks(self):
        nets = radar.parse_netsh_networks(NETSH_NETWORKS)
        self.assertEqual([n["bssid"] for n in nets], ["aa:bb:cc:dd:ee:01", "aa:bb:cc:dd:ee:02", "11:22:33:44:55:66"])
        self.assertEqual(nets[0]["rssi"], -56)
        self.assertEqual(nets[2]["ssid"], "")

    def test_netsh_interfaces_live(self):
        self.assertEqual(radar.parse_netsh_interfaces(NETSH_INTERFACES), ("aa:bb:cc:dd:ee:01", -54, "HomeNet"))
        self.assertIsNone(radar.parse_netsh_interfaces("State : disconnected"))

    def test_nmcli_with_in_use_and_escapes(self):
        out = "*:HomeNet:AA\\:BB\\:CC\\:DD\\:EE\\:01:88:36:5180 MHz:WPA2\n :Cafe\\:Free:11\\:22\\:33\\:44\\:55\\:66:30:6:2437 MHz:\n"
        nets = radar.parse_nmcli(out)
        self.assertTrue(nets[0]["connected"])
        self.assertFalse(nets[1]["connected"])
        self.assertEqual(nets[1]["ssid"], "Cafe:Free")
        self.assertEqual(nets[0]["freq"], 5180)

    def test_corewlan_hidden_names(self):
        # macOS without Location access: no names/BSSIDs, connected one matched by channel + signal
        data = {"current": {"ssid": "", "bssid": "", "rssi": -48, "channel": 36},
                "nets": [{"ssid": "", "bssid": "", "rssi": -47, "channel": 36, "security": "WPA2"},
                         {"ssid": "", "bssid": "", "rssi": -80, "channel": 36, "security": "WPA2"},
                         {"ssid": "", "bssid": "", "rssi": -70, "channel": 6, "security": "Open"},
                         {"ssid": "Cafe", "bssid": "", "rssi": -60, "channel": 11, "security": "WPA3"},
                         {"ssid": "", "bssid": "", "rssi": 0, "channel": 1}]}
        nets = radar.parse_corewlan(data)
        self.assertEqual(len(nets), 4)
        self.assertEqual(len({n["bssid"] for n in nets}), 4)
        conn = [n for n in nets if n["connected"]]
        self.assertEqual(len(conn), 1)
        self.assertEqual(conn[0]["rssi"], -47)
        self.assertEqual(next(n for n in nets if n["ssid"] == "Cafe")["security"], "WPA3")

    def test_corewlan_with_bssids(self):
        data = {"current": {"ssid": "Home", "bssid": "aa:bb", "rssi": -50, "channel": 6},
                "nets": [{"ssid": "Home", "bssid": "aa:bb", "rssi": -52, "channel": 6},
                         {"ssid": "Other", "bssid": "cc:dd", "rssi": -51, "channel": 6}]}
        nets = radar.parse_corewlan(data)
        self.assertEqual([n["bssid"] for n in nets if n["connected"]], ["aa:bb"])

    def test_proc_wireless(self):
        self.assertEqual(radar.parse_proc_wireless(PROC_WIRELESS), (None, -50, None))
        self.assertEqual(radar.parse_proc_wireless(PROC_WIRELESS.replace("-50.", "206.")), (None, -50, None))
        self.assertIsNone(radar.parse_proc_wireless(PROC_WIRELESS.splitlines()[0]))

    def test_distance(self):
        self.assertAlmostEqual(radar.estimate_distance(-50, 2437), 2.2, delta=0.1)


class LiveMerge(unittest.TestCase):
    def test_connected_network_is_live_and_marked(self):
        r = radar.Radar(demo=True)
        r.merge(r.demo.scan())
        bssid, level, ssid = r.demo.live()
        r.merge_live(bssid, level, ssid)
        snap = {a["bssid"]: a for a in r.snapshot()["aps"]}
        self.assertTrue(snap[bssid]["connected"])
        self.assertTrue(snap[bssid]["live"])
        self.assertEqual(sum(a["connected"] for a in snap.values()), 1)
        self.assertGreater(snap[bssid]["sampleTime"], 0)

    def test_linux_live_uses_scan_connected_bssid(self):
        r = radar.Radar(demo=True)
        r.merge([{"ssid": "Home", "bssid": "aa:aa:aa:aa:aa:aa", "rssi": -60, "channel": 6, "connected": True}])
        r.merge_live(None, -48, None)     # /proc/net/wireless has no BSSID
        ap = r.aps["aa:aa:aa:aa:aa:aa"]
        self.assertEqual(ap["rssi"], -48)


class Updates(unittest.TestCase):
    def test_validate_accepts_good_update(self):
        src = read(radar.__file__).replace("VERSION = 0 ", "VERSION = 7 ", 1)
        html = read(os.path.join(radar.HERE, "index.html"))
        radar.validate_update(src, html, 7)

    def test_validate_rejects_bad_downloads(self):
        html = read(os.path.join(radar.HERE, "index.html"))
        src = read(radar.__file__).replace("VERSION = 0 ", "VERSION = 7 ", 1)
        with self.assertRaises(SyntaxError):
            radar.validate_update(src[: len(src) // 2] + "\n(", html, 7)     # truncated download
        with self.assertRaises(ValueError):
            radar.validate_update(src, html, 8)                               # wrong version
        with self.assertRaises(ValueError):
            radar.validate_update(src, "<html>error page</html>", 7)          # broken page

    def test_apply_installs_and_restarts(self):
        tmp = tempfile.mkdtemp()
        old_here = radar.HERE
        try:
            for f in ("radar.py", "index.html"):
                shutil.copy(os.path.join(old_here, f), tmp)
            new_src = read(radar.__file__).replace("VERSION = 0 ", "VERSION = 9 ", 1)
            new_html = read(os.path.join(old_here, "index.html")).replace("Radar server not reachable", "Radar server not reachable 9")
            served = {"radar.py": new_src, "index.html": new_html}
            radar.HERE = tmp
            u = radar.Updater(enabled=False)
            u._get = lambda name, timeout=20: served[name]
            restarted = []
            u.on_restart = lambda: restarted.append(True)
            u.info = {"version": 9, "notes": "test"}
            u.apply()
            self.assertEqual(u.state, "restarting", u.error)
            self.assertIn("VERSION = 9 ", read(os.path.join(tmp, "radar.py")))
            self.assertIn("Radar server not reachable 9", read(os.path.join(tmp, "index.html")))
            self.assertIn("VERSION = 0 ", read(os.path.join(tmp, "radar.py.bak")))   # previous kept
            import time
            for _ in range(50):                  # restart is scheduled ~0.8 s later
                if restarted:
                    break
                time.sleep(0.1)
            self.assertEqual(restarted, [True])
            # a broken download must leave the installed files untouched
            served["radar.py"] = "this is not python ("
            u.state, u.info = "idle", {"version": 10}
            u.apply()
            self.assertEqual(u.state, "error")
            self.assertIn("VERSION = 9 ", read(os.path.join(tmp, "radar.py")))
        finally:
            radar.HERE = old_here
            shutil.rmtree(tmp)

    def test_ci_stamp_line_exists(self):
        # the release workflow replaces exactly this line
        self.assertRegex(read(radar.__file__), r"(?m)^VERSION = 0  # stamped")


if __name__ == "__main__":
    unittest.main()
