# AGENTS.md

A rooted Retroid Pocket 5 (RP5) used as a docked stream deck / macro pad. One Gradle build:

| Module | What |
|---|---|
| `app/` | **Deck** (`dev.ryly.deck`), the Android home app: launcher + widget grid. [docs/launcher.md](docs/launcher.md) |
| `desktop/` | **Desktop companion** (Compose Multiplatform, Linux first): PC actions for deck widgets, remote editor. [docs/desktop.md](docs/desktop.md) |
| `shared/core/` | Model and layout rules (`data/Model.kt`), wire protocol, web widget JSON and plugin manifests (`web/`, [docs/widgets.md](docs/widgets.md)). Android + JVM |
| `shared/ui/` | Theme, every widget's drawing, grid, editing visuals, all icons and the font |
| `scripts/` | `deck.sh` (build/install/run), `charge-limit.sh` ([docs/charging.md](docs/charging.md)), `gen-glyphs.py` |
| `examples/` | `plugin-demo/server.py`: a reference plugin (every web widget kind, stdlib Python) |

Device and firmware facts: [docs/device.md](docs/device.md). Read the relevant doc before changing things. Commit only when asked.

## Safety

- **The deck is the user's live setup.** Back up `/data/data/dev.ryly.deck/shared_prefs/deck.xml` before anything that could change the layout, and diff against it afterwards. Keep on-device tests read-only where possible.
- **The desktop runs in the user's live GNOME session.** Never send real keystrokes, text or mouse input (F24 only, read back from the uinput event device). Restore any audio volume/mute you change.
- **Web widgets (and Home Assistant) run on the deck** and are set up from the desktop. Testing HA widgets changes real devices in the user's home: keep it brief and put things back. Secrets stay in the deck's secret store and are only expanded in what the user configured, never in what an endpoint sends; don't put them in the layout or send their values to desktops.
- **OBS is the user's live OBS.** Read its state freely, but never start or stop streaming, recording or the virtual camera, and ask before switching scenes or changing sources. Put back any mute or volume you change.
- Don't flash partitions without approval. Don't delete `/data/local/tmp/kimg/boot_b.img` (stock boot backup).
- Charger controls: record the original values, restore them, and leave the limiter as you found it.
- Root calls (`sys/Root.kt`) are best effort: never crash or block when `su` is denied.
- Never weaken pairing (certificate pinning, token check): desktop commands run shell code.

## Build, install, run

```sh
scripts/deck.sh deck                # dev APK → RP5, opens Deck (non-minified, fast; use for iteration)
scripts/deck.sh deck-release        # R8-minified APK
scripts/deck.sh desktop             # build and run the desktop app in the foreground
scripts/deck.sh desktop-install     # install for this user (menu entry, login autostart), start it
scripts/deck.sh desktop-stop        # also: desktop-uninstall
```

The T3 Code project buttons run these. `deck.sh` finds the RP5 by model (USB first, then Wi-Fi `10.10.1.71:5555`; `DECK_SERIAL` overrides). Several adb devices are usually connected (the RP5 twice plus a phone), so always pass `-s` to plain `adb`. Don't test `debug` builds on the device; Compose debug builds are much slower. There are no automated tests: check on the device, and say what wasn't tested.

## Testing workflows

**Deck (on the device)**
- Screenshot right before every tap (`adb -s <serial> exec-out screencap -p > x.png`): the user may be using the device. The deck dims after 30 s, and the first tap only wakes it.
- Restore a layout: push the backup, then in a pushed script: `am force-stop dev.ryly.deck`, `cat backup > .../deck.xml` (keeps owner and mode), `am start -n dev.ryly.deck/.MainActivity`. Diff afterwards.
- Root shell: `adb shell "su -c '...'"` splits arguments and mksh has no brace expansion; push a script to `/data/local/tmp/` and run it with `sh`. Never `pkill -f` (it matches its own shell, on the device and here); kill by PID, or `pgrep -x Deck` on the desktop.
- Animation smoothness: `scripts/edit-anim-bench.sh [runs]` toggles edit mode (long press on a grid gap, Back) and summarizes HWUI frame stats: stall before the first frame, frames shown, worst gap, per-frame UI/render time (`FRAMES=1` lists every frame). A fresh install runs uncompiled (`cmd package compile -m speed -f dev.ryly.deck`, then restart, to compare fairly). `simpleperf record -p <pid> --call-graph dwarf` as root shows where a frame goes.
- Web widgets: run `examples/plugin-demo/server.py`, `adb -s <serial> reverse tcp:8787 tcp:8787`, and put test widgets pointing at `http://127.0.0.1:8787/...` on a temporary first page of a copy of the backed-up `deck.xml` (restore it afterwards, and delete `plugins.xml`/`secrets.xml` if you created them). The server's log shows every fetch and action.
- Home Assistant: the deck stays connected while set up. To see the setup screens, back up `secrets.xml` and `homeassistant.xml`, sign out, then restore them with the app stopped. That only works with a long-lived token: signing out revokes a sign-in's refresh token. Sliders on real lights: check after letting go too (Cync lights report old values for seconds).
- If the home app crashes, Android forgets it as home: `adb shell cmd package set-home-activity dev.ryly.deck/.MainActivity`.

**Desktop (offscreen, no window)**
- `Deck --snapshot out.png` renders the UI offscreen every 2 s. Add `--snapshot-input "c:x,y d:x,y m:x,y w"` (click, press, move while pressed, wait; window px at 1360×860; `s:x,y,dy` scrolls the wheel) to replay mouse input: it waits for a deck, renders once, logs `snapshot written`, and never releases the button. The editor there is a **dry run** (`LocalDryRun`): edits are logged, not sent. Other screens' buttons would still act, so script only the editor.
- Only one instance can hold port 47811: a test run replaces the user's running app. Afterwards restart it (`setsid nohup desktop/build/compose/binaries/main/app/Deck/bin/Deck >/dev/null 2>&1 &`).
- Pages are by index and the user reorders them; render once without input to find coordinates first.
- For behavior you can't see, add temporary `System.err.println("DBG ...")` lines, read the log, then remove them.

## Conventions

- **UI:** Material 3 Expressive, icons first, minimal text (no subtitles or flavor text, labels on focus), dark near-black OLED surfaces, gamepad and touch everywhere. Ask before adding explanatory copy.
- **Motion:** bouncy springs (`*SpatialSpec`) only where overshoot is deliberate (page dots, press feedback, drop settle). Otherwise `tween` or `*EffectsSpec()`. Springs on `0..1` or cell units need a sub-pixel `visibilityThreshold`.
- **No idle animation on the deck screen** outside edit mode: it's on all day on an OLED. Responses to input are fine.
- **Shared code first:** anything both apps draw or compute goes in `shared/` (platform bits via `expect`/`actual`); never copy deck code into `desktop/`. Icons are Compose resources (`Ico(Res.drawable.ic_x)`); glyphs come from `scripts/gen-glyphs.py`.
- **Deck ↔ desktop:** the deck owns the layout; desktops send `EditOp`s and the deck applies them with `DeckLayout`. Change the protocol only compatibly (new optional fields or message types).
- **State:** the deck's state lives in `MainViewModel` as Compose state; settings are JSON in SharedPreferences (update `SettingsStore.load` and `save`).
- **Deck input:** single-pointer only (`MainActivity.dispatchPrimaryOnly`). The bare deck ignores the gamepad except B and Home (`isPadKey`); held-A repeats are dropped (`CONFIRM_KEYS`). Don't make Left/Right edit a focused row directly: A enters the control, Left/Right adjusts, A or B leaves.
- **Charge script:** POSIX `sh`/mksh; keep the exit handler and the re-apply on every loop.
- Keep `docs/` current when behavior, commands or device findings change. `README.md` stays short and for people.
- **Screenshots:** always update the relevant reference screenshots in `screenshots/` ([screenshots/README.md](screenshots/README.md)) when updating UI, and add new screenshots (and list entries) whenever new screens or popups are added.

## Pitfalls we've hit

- **State in constructors:** `MainViewModel` (and `DeckLink`) can be created inside a composition, where state can't be written. Use `mutableStateOf(initial)`; never mutate state in a constructor.
- **Drag/resize previews:** compute from the geometry at gesture start plus the pointer delta, never from the already-previewed layout (that compounds, one cell at a time).
- **Gesture endings:** a gesture can stop without its end callback (try/finally), coroutines launched from drag callbacks can run after the end (don't let them write gesture state), and a cancelled gesture ends with a fake, already-consumed release: check `isConsumed` before treating an up as a drop.
- **Widget previews keep their (disabled) click handlers,** which take presses first. The desktop editor reads input in `PointerEventPass.Initial`.
- **Pagers keep their page by key** when pages are reordered: track pages by id, not index.
- Compose `lerp(Color, Color)` blends in Oklab: a small blend from black stays black. Use `copy(alpha = …)` for faint overlays.
- **Controller focus must never be lost.** Whenever the focused element disappears, becomes unfocusable or hands off to something else (a row that hides itself on click like Reset, a field whose keyboard closes, a panel that swaps content), move focus somewhere sensible first, usually the control that started it, and check it on the device with the d-pad. Touch must keep working through the same path.
- Gamepad focus is contained by `FocusLayer` (`ui/Focus.kt`); new overlays need one. The deck grid is touch-only (`noFocus`).
- Gboard ignores `IME_FLAG_NO_FULLSCREEN`; `InlineKeyboard` in `ui/Focus.kt` adds `IME_FLAG_NO_EXTRACT_UI`.
- Device and theme quirks (ColorBlendr black containers, exported battery receiver, animator scale) are in docs/launcher.md.
