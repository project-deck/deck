# Performance

Measure smoothness, don't judge it by eye.

- `./deck bench [runs] [x y]` toggles edit mode (a long press on a gap in the grid at x, y, then Back; make sure the point is a gap on the current page) and summarizes the HWUI frame stats: the stall before the first frame, frames shown, the worst gap, and UI and render time per frame. `--frames` lists every frame. It needs Deck mode open, and its screen checks are for the RP5.
- A fresh install runs uncompiled. Before comparing builds, run `adb -s <serial> shell cmd package compile -m speed -f dev.ryly.deck`, then restart Deck.
- To see where a frame's time goes, run `simpleperf record -p <pid> --call-graph dwarf` as root.
- Measure release-like builds (`./deck run` or `./deck run --type release`), never `debug`.

## Memory

- Measure with `adb -s <serial> shell dumpsys meminfo dev.ryly.deck` (Native Heap holds the bitmaps). Deck isn't debuggable, so heap dumps don't work; compare numbers before and after instead.
- **Images load when shown.** App icons are `IconRef`s, drawn with `AppIcon`, which shows a placeholder and fades the icon in. Other images fade in too (Gallery, App switcher previews, pictures). One that's already loaded draws on the first frame, with no fade.
- **60 s after another app comes to the front**, Deck frees decoded images (`MainViewModel.releaseMemory`) and, when nothing open would be lost (`MainViewModel.unloadable`), drops the whole UI (`MainActivity.unload`). It's rebuilt from the view model on return. So a new image cache must be emptied in `releaseMemory`, and a screen with state that only lives in the composition (typed text, a scroll position that matters) must make `unloadable` false. It doesn't unload when only the screen turns off, so Deck mode wakes at once.
- **Deck mode's widgets are live** (web widgets fetch, Home Assistant is connected, media is polled) only while Deck mode or Settings is on screen, for a minute after, or while a desktop's window is open (`MainViewModel.deckLive`). Anything new that refreshes widgets should follow it.
- Settings › About › Debug has Unload right away, Unload icons right away and Slow icon loading, for checking unloads and fades without waiting.
- To test it without opening other apps, use Deck Keyboard's settings as the other app: `adb -s <serial> shell am start -n dev.ryly.deck.keyboard/.SettingsActivity`.
