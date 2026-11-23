# Performance

Measure smoothness, don't judge it by eye.

- `scripts/edit-anim-bench.sh [runs] [x y]` toggles edit mode (a long press on a gap in the grid at x, y, then Back; make sure the point is a gap on the current page) and summarizes the HWUI frame stats: the stall before the first frame, frames shown, the worst gap, and UI and render time per frame. `FRAMES=1` lists every frame.
- A fresh install runs uncompiled. Before comparing builds, run `adb -s <serial> shell cmd package compile -m speed -f dev.ryly.deck`, then restart Deck.
- To see where a frame's time goes, run `simpleperf record -p <pid> --call-graph dwarf` as root.
- Measure release-like builds (`scripts/deck.sh deck` or `deck-release`), never `debug`.
