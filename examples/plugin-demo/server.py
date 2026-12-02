#!/usr/bin/env python3
"""A Deck plugin: one widget of each kind, standard library only (see docs/plugins.md).

Installed: in the desktop app, Integrations → Install plugin → From a folder, pick this folder.
The desktop runs it (plugin.json says how) and the deck reaches it through the desktop.

By address:

    python3 examples/plugin-demo/server.py [port]

Then add http://<this-pc>:8787/deck as a plugin in the desktop editor (Add widget → Plugins).
Over USB, `adb reverse tcp:8787 tcp:8787` lets the deck use http://127.0.0.1:8787/deck.
"""
import json
import math
import os
import struct
import sys
import threading
import time
import zlib
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

MANIFEST = {
    "name": "Demo",
    "icon": "extension",
    "widgets": [
        {
            "id": "sun", "title": "Sun", "view": "progress", "icon": "light_mode", "url": "sun?lat={lat}&lon={lon}", "w": 3, "h": 1,
            "options": [
                {"key": "lat", "title": "Latitude", "type": "number", "default": "51.48"},
                {"key": "lon", "title": "Longitude", "type": "number", "default": "0"},
            ],
        },
        {"id": "timer", "title": "Tea timer", "view": "button", "icon": "timer", "url": "timer", "w": 2, "h": 1},
        {"id": "counter", "title": "Pushed counter", "view": "text", "url": "counter/stream", "w": 2, "h": 1},
        {"id": "level", "title": "Level", "view": "slider", "icon": "tune", "url": "level", "w": 1, "h": 3},
        {"id": "lamp", "title": "Lamp", "view": "toggle", "icon": "lightbulb", "url": "lamp"},
        {"id": "picture", "title": "Snapshot", "view": "picture", "url": "snapshot.png", "poll": "10s", "w": 2, "h": 2},
        # A pretend machine: one endpoint serves all of these, each widget taking its part by key,
        # so the deck makes one request for all five.
        {"id": "temp", "title": "Temperature", "view": "progress", "icon": "thermostat", "url": "machine", "key": "temp", "poll": "5s", "w": 1, "h": 2},
        {"id": "job", "title": "Job", "view": "progress", "icon": "work", "url": "machine", "key": "job", "w": 3, "h": 1},
        {"id": "fan", "title": "Fan", "view": "toggle", "icon": "mode_fan", "url": "machine", "key": "fan"},
        {"id": "stop", "title": "Stop", "view": "button", "icon": "stop_circle", "url": "machine", "key": "stop"},
        {"id": "horn", "title": "Horn", "view": "button", "icon": "campaign", "url": "machine", "key": "horn"},
        # Drawings: shapes the deck draws. The mode picker's buttons are tap areas.
        {"id": "mode", "title": "Mode", "view": "drawing", "icon": "tune", "url": "machine", "key": "mode", "w": 3, "h": 1},
        {"id": "gauge", "title": "Gauge", "view": "drawing", "icon": "speed", "url": "machine", "key": "gauge", "w": 2, "h": 2},
    ],
}

state = {"timer_until": None, "level": 40.0, "lamp": False, "fan": True, "job_start": time.time(), "horn": False, "mode": "med"}
lock = threading.Lock()

# Settings, when the desktop runs this plugin (plugin.json lists them; the desktop shows them).
settings = {"tea": 3, "color": "orange"}
if os.environ.get("DECK_SETTINGS"):
    try:
        with open(os.environ["DECK_SETTINGS"]) as f:
            settings.update(json.load(f))
    except (OSError, ValueError):
        pass
TEA = float(settings["tea"]) * 60  # seconds
# A setting whose choices come from the plugin: GET /choices/color.
COLOR_CHOICES = [{"value": c, "title": c.title()} for c in ("orange", "green", "blue", "pink", "teal")]


def sun(lat: float, lon: float) -> dict:
    """Where the sun is between sunrise (0°) and sunset (180°), NOAA's simple sunrise equation."""
    now = datetime.now(timezone.utc)
    n = now.timetuple().tm_yday
    decl = math.radians(23.44) * math.sin(math.radians(360 / 365 * (n - 81)))
    cos_h = -math.tan(math.radians(lat)) * math.tan(decl)
    if cos_h <= -1 or cos_h >= 1:
        up = cos_h <= -1
        return {"value": 90 if up else 0, "label": "Midnight sun" if up else "Polar night", "refreshIn": "1h"}
    half_day = math.degrees(math.acos(cos_h)) / 15  # hours from solar noon to sunset
    noon = 12 - lon / 15  # UTC hours, ignoring the equation of time
    hours = now.hour + now.minute / 60 + now.second / 3600
    rise, set_ = noon - half_day, noon + half_day
    if hours < rise or hours > set_:
        return {"value": 0, "label": "Night", "color": "indigo", "refreshIn": "5min"}
    angle = (hours - rise) / (set_ - rise) * 180
    return {"value": round(angle, 1), "min": 0, "max": 180, "unit": "°", "fill": "right", "color": "orange", "refreshIn": "60s"}


def timer() -> dict:
    with lock:
        until = state["timer_until"]
    if until is None or until <= time.time():
        return {"label": "Tea", "icon": "timer", "style": "dim", "onPress": "POST timer/start"}
    # The deck counts down by itself; check back when it's done.
    return {"until": int(until * 1000), "icon": "hourglass_empty", "color": "red", "style": "bright",
            "onPress": "POST timer/stop", "refreshAt": int(until * 1000) + 500}


def level() -> dict:
    with lock:
        v = state["level"]
    return {"value": v, "min": 0, "max": 100, "step": 5, "unit": "%", "onValue": "POST level?v={value}"}


def lamp() -> dict:
    with lock:
        on = state["lamp"]
    return {"on": on, "label": "On" if on else "Off", "color": "yellow", "onPress": {"method": "POST", "url": "lamp", "body": {"on": "{on}"}}}


JOB = 20 * 60  # seconds
TARGET = 60.0


def temperature(t: float) -> float:
    """A temperature wandering around the target."""
    return round(TARGET + 6 * math.sin(t / 90) + 2 * math.sin(t / 17), 1)


def machine() -> dict:
    """Every machine widget's state in one answer, by key."""
    now = time.time()
    with lock:
        fan, start, horn, mode = state["fan"], state["job_start"], state["horn"], state["mode"]
    done = min(1.0, (now - start) / JOB)
    return {
        # The last 10 minutes, so the Graph look starts full ("600s" is ten minutes ago).
        "temp": {"value": temperature(now), "min": 0, "max": 100, "unit": "°", "fill": "up", "color": settings["color"],
                 "marker": TARGET, "caption": f"Target {TARGET:g}°",
                 "history": [[f"{600 - i * 15}s", temperature(now - 600 + i * 15)] for i in range(40)]},
        # The deck writes the finish time in its own clock format.
        "job": {"value": round(done * 100), "unit": "%", "label": "Job", "color": "green" if done >= 1 else "primary",
                "caption": "Done" if done >= 1 else "Ends {until:time}", "captionIcon": "flag",
                "until": int((start + JOB) * 1000), "onPress": "POST machine/restart"},
        # mode_fan isn't one of the deck's bundled icons: it downloads it.
        "fan": {"on": fan, "label": "Fan", "icon": "mode_fan", "iconOff": "mode_fan_off", "color": "cyan", "onPress": "POST machine/fan"},
        # Asks for a second tap before it acts.
        "stop": {"icon": "stop_circle", "label": "Stop", "color": "error", "confirm": True, "onPress": "POST machine/stop"},
        # Held: on while the finger is down.
        "horn": {"icon": "campaign", "label": "Honking" if horn else "Horn", "style": "bright" if horn else "dim",
                 "onPress": "POST machine/horn?on=1", "onRelease": "POST machine/horn?on=0"},
        # A tap sends {"hit": "low", "x": …, "y": …} (the tapped area, and where in the box).
        "mode": {"draw": mode_drawing(mode), "onPress": "POST machine/mode"},
        "gauge": {"draw": gauge_drawing(temperature(now))},
    }


def mode_drawing(mode: str) -> dict:
    """Three buttons in a 300 × 100 box; the chosen one filled. "content" and "background" (the
    widget's own colors) contrast in every tone the user picks, so they're used for both."""
    shapes = []
    for i, (key, title) in enumerate((("low", "Low"), ("med", "Medium"), ("high", "High"))):
        on = key == mode
        x = i * 100 + 4
        shapes.append({"type": "rect", "x": x, "y": 8, "w": 92, "h": 84, "round": 20,
                       "fill": "content", "opacity": 1 if on else 0.12, "hit": key})
        shapes.append({"type": "text", "text": title, "x": x, "y": 8, "w": 92, "h": 84, "align": "center", "size": 16,
                       "fill": "background" if on else "content"})
    return {"box": [0, 0, 300, 100], "shapes": shapes}


def gauge_drawing(t: float) -> dict:
    """A dial from 0 to 100°, with the target marked: arcs, a needle and text, fitted whole."""
    sweep = 270 * min(1.0, max(0.0, t / 100))
    angle = math.radians(-135 + sweep)  # 0° is 12 o'clock
    nx, ny = 100 + 62 * math.sin(angle), 100 - 62 * math.cos(angle)
    target = math.radians(-135 + 270 * TARGET / 100)
    return {"box": [0, 0, 200, 200], "fit": "contain", "shapes": [
        {"type": "arc", "cx": 100, "cy": 100, "r": 80, "start": -135, "sweep": 270, "stroke": "surfaceContainerHighest", "width": 14},
        {"type": "arc", "cx": 100, "cy": 100, "r": 80, "start": -135, "sweep": sweep, "stroke": settings["color"], "width": 14},
        {"type": "line", "x1": 100 + 66 * math.sin(target), "y1": 100 - 66 * math.cos(target),
         "x2": 100 + 94 * math.sin(target), "y2": 100 - 94 * math.cos(target), "stroke": "content", "width": 3},
        {"type": "line", "x1": 100, "y1": 100, "x2": round(nx, 1), "y2": round(ny, 1), "stroke": "content", "width": 4},
        {"type": "circle", "cx": 100, "cy": 100, "r": 8, "fill": "content"},
        {"type": "text", "text": f"{t:.0f}°", "x": 40, "y": 130, "w": 120, "h": 40, "align": "center", "size": 22, "weight": "bold"},
    ]}


def png(width: int, height: int, pixel) -> bytes:
    """A tiny PNG encoder (RGB), so the demo needs nothing installed."""
    rows = b"".join(b"\x00" + b"".join(bytes(pixel(x, y)) for x in range(width)) for y in range(height))

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)) + \
        chunk(b"IDAT", zlib.compress(rows, 6)) + chunk(b"IEND", b"")


def snapshot() -> bytes:
    """A gradient whose hue moves every few seconds, standing in for a camera snapshot."""
    t = time.time() / 20

    def pixel(x, y):
        h = (t + x / 320 + y / 360) % 1
        r, g, b = (int(127 + 127 * math.cos(2 * math.pi * (h + o))) for o in (0, 1 / 3, 2 / 3))
        return r, g, b

    return png(160, 90, pixel)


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
        u = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(u.query).items()}
        if u.path == "/deck":
            return self.send_json(MANIFEST)
        if u.path == "/sun":
            return self.send_json(sun(float(q.get("lat", 51.48)), float(q.get("lon", 0))))
        if u.path == "/timer":
            return self.send_json(timer())
        if u.path == "/level":
            return self.send_json(level())
        if u.path == "/lamp":
            return self.send_json(lamp())
        if u.path == "/machine":
            return self.send_json(machine())
        if u.path == "/snapshot.png":
            body = snapshot()
            self.send_response(200)
            self.send_header("Content-Type", "image/png")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            return self.wfile.write(body)
        if u.path == "/counter/stream":
            return self.stream()
        if u.path == "/choices/color":
            return self.send_json(COLOR_CHOICES)
        self.send_json({"error": "not found"}, 404)

    def stream(self):
        """Server-sent events: a full state first, then small patches, and a comment now and then."""
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        try:
            self.event({"label": "0", "icon": "sync", "color": "teal"})
            n = 0
            while True:
                time.sleep(5)
                n += 1
                self.event({"label": str(n)})
                if n % 4 == 0:
                    self.wfile.write(b": still here\n\n")
                    self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError):
            pass

    def event(self, obj: dict):
        self.wfile.write(b"data: " + json.dumps(obj).encode() + b"\n\n")
        self.wfile.flush()

    def do_POST(self):
        u = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(u.query).items()}
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else b""
        with lock:
            if u.path == "/timer/start":
                state["timer_until"] = time.time() + TEA
            elif u.path == "/timer/stop":
                state["timer_until"] = None
            elif u.path == "/level":
                state["level"] = float(q.get("v", state["level"]))
            elif u.path == "/lamp":
                state["lamp"] = json.loads(body or b"{}").get("on") == "true"
            elif u.path == "/machine/fan":
                state["fan"] = not state["fan"]
            elif u.path in ("/machine/restart", "/machine/stop"):
                state["job_start"] = time.time()
            elif u.path == "/machine/horn":
                state["horn"] = q.get("on") == "1"
            elif u.path == "/machine/mode":
                hit = json.loads(body or b"{}").get("hit")
                if hit in ("low", "med", "high"):
                    state["mode"] = hit
            else:
                return self.send_json({"error": "not found"}, 404)
        # Answering with the new state updates the widget right away.
        answer = {"/timer/start": timer, "/timer/stop": timer, "/level": level, "/lamp": lamp}.get(u.path, machine)
        self.send_json(answer())

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), fmt % args))


def exit_with_deck():
    """Run by Deck's desktop: it closes stdin when it quits or stops the plugin, so stop then."""
    def wait():
        try:
            sys.stdin.read()
        finally:
            os._exit(0)
    threading.Thread(target=wait, daemon=True).start()


if __name__ == "__main__":
    if os.environ.get("DECK_PORT"):
        # Installed: only on this PC, at the port the desktop picked. Decks come through the desktop.
        host, port = "127.0.0.1", int(os.environ["DECK_PORT"])
        exit_with_deck()
    else:
        host, port = "0.0.0.0", int(sys.argv[1]) if len(sys.argv) > 1 else 8787
    print(f"Deck demo plugin on http://{host}:{port}/deck")
    ThreadingHTTPServer((host, port), Handler).serve_forever()
