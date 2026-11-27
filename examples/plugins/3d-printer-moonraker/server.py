#!/usr/bin/env python3
"""A Deck plugin for a Klipper 3D printer, read through Moonraker. Standard library only.

    python3 examples/plugins/3d-printer-moonraker/server.py [--moonraker http://printer:7125] [--webcam URL] [--port 8788]

Then add http://<this-pc>:8788/deck as a plugin in the desktop editor (Add widget → Plugins).
Over USB, `adb reverse tcp:8788 tcp:8788` lets the deck use http://127.0.0.1:8788/deck.

Read-only on purpose: no widget pauses, cancels or heats anything. The deck can't ask "are you
sure?" before an action, and a stray tap on a printer is worse than on a light.

Every widget is its own endpoint, and the deck fetches each one on its own. One Moonraker query
(cached for a second) serves them all, so six widgets don't mean six queries.
"""
import argparse
import json
import struct
import sys
import threading
import time
import zlib
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import quote, urlencode, urlparse
from urllib.request import urlopen

OBJECTS = ["print_stats", "display_status", "virtual_sdcard", "extruder", "heater_bed", "fan", "webhooks", "gcode_macro M73"]

args = None
cache = {"at": 0.0, "status": None, "error": None}
meta_cache = {"file": None, "meta": None}
# When M73's minutes-left last changed, so the countdown runs smoothly between whole minutes.
eta = {"key": None, "until": None}
lock = threading.Lock()


def moonraker(path: str, timeout: float = 4) -> dict:
    with urlopen(args.moonraker.rstrip("/") + path, timeout=timeout) as r:
        return json.load(r)["result"]


def status() -> dict:
    """Moonraker's printer objects, at most a second old. Raises if the printer can't be reached."""
    with lock:
        if time.time() - cache["at"] < 1.0:
            if cache["error"]:
                raise cache["error"]
            return cache["status"]
        try:
            s = moonraker("/printer/objects/query?" + "&".join(quote(o) for o in OBJECTS))["status"]
            cache.update(at=time.time(), status=s, error=None)
            return s
        except Exception as e:  # noqa: BLE001 - any failure means "offline" to the deck
            cache.update(at=time.time(), status=None, error=e)
            raise


def metadata(filename: str) -> dict | None:
    if not filename:
        return None
    with lock:
        if meta_cache["file"] == filename:
            return meta_cache["meta"]
    try:
        m = moonraker("/server/files/metadata?" + urlencode({"filename": filename}))
    except Exception:  # noqa: BLE001
        m = None
    with lock:
        meta_cache.update(file=filename, meta=m)
    return m


def state(s: dict) -> str:
    """standby, printing, paused, complete, cancelled, error, or offline (Klipper not ready)."""
    if s["webhooks"]["state"] != "ready":
        return "offline"
    return s["print_stats"]["state"]


ACTIVE = ("printing", "paused")
COLORS = {"printing": "primary", "paused": "yellow", "complete": "green", "cancelled": "grey", "error": "error", "offline": "error"}
WORDS = {"standby": "Ready", "printing": "Printing", "paused": "Paused", "complete": "Done", "cancelled": "Cancelled", "error": "Error", "offline": "Offline"}


def progress_of(s: dict) -> float:
    """0..1, as the printer's screen shows it: PrusaSlicer's M73 while it's for this print, else Klipper's."""
    m73 = s["gcode_macro M73"]
    if state(s) in ACTIVE and m73["file_size"] > 0 and m73["file_size"] == s["virtual_sdcard"]["file_size"]:
        return m73["progress"] / 100
    return s["display_status"]["progress"] or 0.0


def minutes_left(s: dict) -> int | None:
    m73 = s["gcode_macro M73"]
    if state(s) in ACTIVE and m73["minutes_left"] >= 0 and m73["file_size"] == s["virtual_sdcard"]["file_size"]:
        return m73["minutes_left"]
    return None


def until_ms(s: dict) -> int | None:
    """When the print should finish (epoch ms), held steady between M73's whole-minute updates."""
    left = minutes_left(s)
    if left is None or state(s) != "printing":
        eta.update(key=None, until=None)
        return None
    key = (s["print_stats"]["filename"], left)
    if eta["key"] != key:
        eta.update(key=key, until=int((time.time() + left * 60) * 1000))
    return eta["until"]


def poll_for(s: dict | None) -> str:
    return "5s" if s and state(s) in ACTIVE else "30s"


def offline() -> dict:
    # Answering with a state (not an error) keeps the widget readable; enabled: false dims it.
    return {"label": "Offline", "icon": "warning", "color": "error", "enabled": False, "value": 0, "refreshIn": "30s"}


# --- widgets ---------------------------------------------------------------------------------------

def w_progress() -> dict:
    s = status()
    st = state(s)
    p = progress_of(s)
    v = {"value": round(p * 100), "min": 0, "max": 100, "unit": "%", "fill": "right", "color": COLORS.get(st, "primary"), "refreshIn": poll_for(s)}
    if st == "printing":
        until = until_ms(s)
        if until:
            v["until"] = until  # The label counts down to the end
        else:
            v["label"] = "Printing"
    else:
        v["label"] = WORDS.get(st, st)
        if st == "complete":
            v["value"] = 100
        if st not in ACTIVE + ("complete",):
            v["value"] = 0
    return v


def w_layer() -> dict:
    s = status()
    info = s["print_stats"].get("info") or {}
    total, cur = info.get("total_layer"), info.get("current_layer")
    if state(s) not in ACTIVE or not total:
        return {"label": "No print", "icon": "layers", "style": "dim", "refreshIn": poll_for(s)}
    return {"label": f"{cur or 1} / {total}", "icon": "layers", "refreshIn": poll_for(s)}


def heater(name: str, top: float, title: str) -> dict:
    s = status()
    h = s[name]
    t, target = h["temperature"], h["target"]
    v = {"value": round(t), "min": 0, "max": top, "unit": "°", "fill": "up", "refreshIn": "5s" if target or t > 40 else "30s"}
    if target > 0:
        v["label"] = f"{title} → {round(target)}°"
        # Close to the target: steady color. Still heating: orange.
        v["color"] = "red" if abs(t - target) <= 3 else "orange"
    else:
        v["label"] = title
        v["color"] = "grey"
    return v


def w_hotend() -> dict:
    return heater("extruder", 300, "Hotend")


def w_bed() -> dict:
    return heater("heater_bed", 110, "Bed")


def w_fan() -> dict:
    s = status()
    speed = round(s["fan"]["speed"] * 100)
    return {"value": speed, "unit": "%", "label": "Fan", "color": "cyan" if speed else "grey", "refreshIn": poll_for(s)}


def w_status() -> dict:
    s = status()
    st = state(s)
    name = s["print_stats"]["filename"]
    shown = name.rsplit("/", 1)[-1].removesuffix(".gcode") if name and st != "standby" else WORDS[st]
    return {"label": shown, "icon": {"paused": "pause", "complete": "check_circle", "error": "warning", "offline": "warning"}.get(st, "layers"),
            "color": COLORS.get(st, "primary"), "style": "bright" if st == "printing" else "dim", "refreshIn": poll_for(s)}


def w_elapsed() -> dict:
    s = status()
    ps = s["print_stats"]
    if state(s) not in ACTIVE:
        return {"label": "—", "icon": "schedule", "style": "dim", "refreshIn": poll_for(s)}
    # A relative time, so the deck's clock and this server's don't have to agree.
    v = {"since": f"{ps['total_duration']:.1f}s", "icon": "schedule", "refreshIn": "60s"}
    if state(s) == "paused":
        # Paused: the count-up would keep going, so show a fixed time instead.
        v = {"label": fmt_duration(ps["total_duration"]), "icon": "pause", "color": "yellow", "refreshIn": "5s"}
    return v


def w_finish() -> dict:
    """The clock time the print should end, in this server's time zone (the deck can't format it)."""
    s = status()
    until = until_ms(s)
    if not until:
        return {"label": "—", "icon": "flag", "style": "dim", "refreshIn": poll_for(s)}
    at = datetime.fromtimestamp(until / 1000)
    return {"label": at.strftime("%-I:%M %p"), "icon": "flag", "refreshIn": "60s"}


def w_thumbnail() -> dict:
    """The sliced model's preview, for the picture view (JSON with an image URL)."""
    s = status()
    name = s["print_stats"]["filename"]
    m = metadata(name)
    thumbs = sorted((m or {}).get("thumbnails") or [], key=lambda t: t["width"])
    if not thumbs:
        # Not an error: an error would make the deck back off for minutes, and miss the next print.
        return {"image": "blank.png", "refreshIn": poll_for(s)}
    folder = name.rsplit("/", 1)[0] + "/" if "/" in name else ""
    path = quote(folder + thumbs[-1]["relative_path"])
    return {"image": f"{args.moonraker.rstrip('/')}/server/files/gcodes/{path}", "refreshIn": "60s"}


def fmt_duration(sec: float) -> str:
    sec = int(sec)
    return f"{sec // 3600}:{sec // 60 % 60:02d}:{sec % 60:02d}" if sec >= 3600 else f"{sec // 60}:{sec % 60:02d}"


def _png_1x1() -> bytes:
    """A transparent 1x1 PNG: what the picture shows when there's no print."""
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(b"\x00\x00\x00\x00\x00")) + chunk(b"IEND", b""))


BLANK_PNG = _png_1x1()

ENDPOINTS = {
    "/progress": w_progress, "/layer": w_layer, "/hotend": w_hotend, "/bed": w_bed, "/fan": w_fan,
    "/status": w_status, "/elapsed": w_elapsed, "/finish": w_finish, "/thumbnail": w_thumbnail,
}


def manifest() -> dict:
    widgets = [
        {"id": "progress", "title": "Print progress", "view": "progress", "icon": "layers", "url": "progress", "w": 4, "h": 1},
        {"id": "status", "title": "Print status", "view": "text", "url": "status", "w": 3, "h": 1},
        {"id": "layer", "title": "Layer", "view": "text", "url": "layer", "w": 2, "h": 1},
        {"id": "elapsed", "title": "Elapsed", "view": "text", "url": "elapsed", "w": 2, "h": 1},
        {"id": "finish", "title": "Finishes at", "view": "text", "url": "finish", "w": 2, "h": 1},
        {"id": "hotend", "title": "Hotend", "view": "progress", "icon": "local_fire_department", "url": "hotend", "w": 1, "h": 2},
        {"id": "bed", "title": "Bed", "view": "progress", "icon": "thermostat", "url": "bed", "w": 1, "h": 2},
        {"id": "fan", "title": "Part fan", "view": "progress", "icon": "sync", "url": "fan", "w": 2, "h": 1},
        {"id": "thumbnail", "title": "Model preview", "view": "picture", "url": "thumbnail", "w": 2, "h": 2},
    ]
    if args.webcam:
        widgets.append({"id": "webcam", "title": "Webcam", "view": "picture", "url": args.webcam, "poll": "10s", "w": 3, "h": 2})
    return {"name": "Printer", "icon": "layers", "widgets": widgets}


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def send_json(self, obj: dict, code: int = 200):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = urlparse(self.path).path
        if path == "/deck":
            return self.send_json(manifest())
        if path == "/blank.png":
            self.send_response(200)
            self.send_header("Content-Type", "image/png")
            self.send_header("Content-Length", str(len(BLANK_PNG)))
            self.end_headers()
            return self.wfile.write(BLANK_PNG)
        fn = ENDPOINTS.get(path)
        if fn is None:
            return self.send_json({"error": "not found"}, 404)
        try:
            return self.send_json(fn())
        except Exception as e:  # noqa: BLE001
            sys.stderr.write(f"{path}: {e}\n")
            if path == "/thumbnail":
                return self.send_json({"error": "printer offline"}, 502)
            return self.send_json(offline())

    def log_message(self, fmt, *a):
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), fmt % a))


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--moonraker", default="http://localhost:7125")
    p.add_argument("--webcam", default=None, help="snapshot URL, or empty for none (default: Mainsail's, on Moonraker's host)")
    p.add_argument("--port", type=int, default=8788)
    args = p.parse_args()
    if args.webcam is None:
        args.webcam = f"http://{urlparse(args.moonraker).hostname}/webcam/?action=snapshot"
    print(f"Deck printer plugin on http://0.0.0.0:{args.port}/deck, reading {args.moonraker}")
    ThreadingHTTPServer(("0.0.0.0", args.port), Handler).serve_forever()
