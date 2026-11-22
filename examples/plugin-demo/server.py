#!/usr/bin/env python3
"""A Deck plugin: one widget of each kind, standard library only (see docs/widgets.md).

    python3 examples/plugin-demo/server.py [port]

Then add http://<this-pc>:8787/deck as a plugin in the desktop editor (Add widget → Plugins).
Over USB, `adb reverse tcp:8787 tcp:8787` lets the deck use http://127.0.0.1:8787/deck.
"""
import json
import math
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
    ],
}

state = {"timer_until": None, "level": 40.0, "lamp": False}
lock = threading.Lock()
TEA = 3 * 60  # seconds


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
        if u.path == "/snapshot.png":
            body = snapshot()
            self.send_response(200)
            self.send_header("Content-Type", "image/png")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            return self.wfile.write(body)
        if u.path == "/counter/stream":
            return self.stream()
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
            else:
                return self.send_json({"error": "not found"}, 404)
        # Answering with the new state updates the widget right away.
        answer = {"/timer/start": timer, "/timer/stop": timer, "/level": level, "/lamp": lamp}[u.path]
        self.send_json(answer())

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), fmt % args))


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8787
    print(f"Deck demo plugin on http://0.0.0.0:{port}/deck")
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
