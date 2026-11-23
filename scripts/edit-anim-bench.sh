#!/usr/bin/env bash
# Measures how smooth Deck's edit-mode transition is on the RP5, from HWUI frame stats.
# Usage: scripts/edit-anim-bench.sh [runs] [x y]
# Long-presses an empty grid gap at (x, y) (screen px, default 650 372) to enter edit mode, records
# the frames, presses Back to leave, records again. Repeats [runs] times (default 5).
# Read-only for the layout: it never taps a widget. Make sure (x, y) is a gap on the current page.
# Stops (rather than pressing Back on the wrong screen) unless the deck is showing, and only presses
# Back once the edit toolbar's Done button (white, bottom right) is on screen.
set -euo pipefail
cd "$(dirname "$0")/.."
runs=${1:-5}; X=${2:-650}; Y=${3:-372}
S=${DECK_SERIAL:-$(adb devices -l | awk '/model:Retroid_Pocket_5/ && /usb:/ {print $1; exit}')}
[[ -n "$S" ]] || S=$(adb devices -l | awk '/model:Retroid_Pocket_5/ {print $1; exit}')
PKG=dev.ryly.deck
if [[ -n "${DECK_LOCK_OWNER:-${T3CODE_THREAD_ID:-${CLAUDE_CODE_SESSION_ID:-}}}" ]]; then
    scripts/device-lock.sh acquire --wait 540 --note "edit-anim-bench" || exit 1
fi
a() { adb -s "$S" "$@"; }

# Summarizes the frames recorded since the last reset. The first frame is the one that reacts
# to the switch; the animation runs in the WINDOW ms after it.
#   stall  time from that first frame's vsync until it was done drawing (composing the new mode)
#   shown  frames finished within the window, out of the vsyncs it spans
#   gap    longest time between two finished frames in the window (16.7 ms is perfectly smooth)
#   ui/rt  median main-thread and render-thread time per animation frame
# FRAMES=1 also prints every frame.
WINDOW=400
stats() {
    a shell dumpsys gfxinfo "$PKG" framestats | tr -d '\r' | awk -F, -v label="$1" -v win="$WINDOW" -v verbose="${FRAMES:-0}" '
        /^---PROFILEDATA---/ { inp = !inp; hdr = 0; next }
        inp && !hdr { for (i = 1; i <= NF; i++) col[$i] = i; hdr = 1; next }
        inp && hdr && $col["Flags"] == 0 {
            n++
            iv[n] = $col["IntendedVsync"] / 1e6; done[n] = $col["FrameCompleted"] / 1e6
            ui[n] = ($col["SyncQueued"] - $col["HandleInputStart"]) / 1e6
            rt[n] = ($col["FrameCompleted"] - $col["SyncQueued"]) / 1e6
            vs = $col["FrameInterval"] / 1e6
        }
        function median(a, m,   k, b) { for (k = 1; k <= m; k++) b[k] = a[k]; asort(b); return b[int((m + 1) / 2)] }
        END {
            if (n < 2) { printf "%-6s too few frames (%d)\n", label, n; exit }
            if (vs <= 0 || vs > 100) vs = 16.67
            m = 0; gap = 0; last = done[1]
            for (i = 1; i <= n; i++) {
                if (verbose) printf "    +%6.1f ms  ui %5.1f  rt %5.1f  total %5.1f\n", iv[i] - iv[1], ui[i], rt[i], done[i] - iv[i]
                if (i == 1 || done[i] > iv[1] + win) continue
                m++; u[m] = ui[i]; r[m] = rt[i]
                if (done[i] - last > gap) gap = done[i] - last
                last = done[i]
            }
            printf "%-6s stall %5.1f ms  shown %2d/%2d  gap %5.1f ms  ui %4.1f  rt %4.1f ms\n",
                label, done[1] - iv[1], m, int(win / vs), gap, m ? median(u, m) : 0, m ? median(r, m) : 0
        }'
}

# The darkest and brightest channel (0-255) of one screen pixel, from a raw screencap.
pix() {
    a exec-out screencap | python3 -c '
import sys, struct
d = sys.stdin.buffer.read(); w, h, f = struct.unpack("<3I", d[:12])
hdr = 16 if (len(d) - 16) == w * h * 4 else 12
o = hdr + (int(sys.argv[2]) * w + int(sys.argv[1])) * 4
print(min(d[o:o + 3]), max(d[o:o + 3]))' "$1" "$2"
}
on_deck() { local p; p=($(pix 960 20)); [[ ${p[1]} -lt 8 ]]; }       # the deck background is pure black
editing() { local p; p=($(pix 1700 950)); [[ ${p[0]} -gt 240 ]]; }   # the white Done button

on_deck || { echo "Deck isn't showing; open it first." >&2; exit 1; }
a shell input tap "$X" "$Y"   # wakes the dimmed deck; a tap on a gap only clears the selection
sleep 1
for i in $(seq "$runs"); do
    a shell dumpsys gfxinfo "$PKG" reset >/dev/null
    a shell input swipe "$X" "$Y" "$X" "$Y" 700     # long press: enter edit mode
    sleep 1.2
    stats "enter"
    editing || { echo "Edit mode didn't open; stopping." >&2; exit 1; }
    a shell dumpsys gfxinfo "$PKG" reset >/dev/null
    a shell input keyevent BACK                       # leave edit mode
    sleep 1.2
    stats "exit"
    on_deck && ! editing || { echo "Not back on the deck; stopping." >&2; exit 1; }
done
