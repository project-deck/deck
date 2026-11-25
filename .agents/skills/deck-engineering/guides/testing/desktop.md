# Testing the desktop

Test offscreen only. A test must never open a window in the user's GNOME session or send it real input ([safety](../workflow/safety.md)).

## Build and run

```sh
./deck run desktop         # build and run in the foreground (stops a running one first)
./deck install desktop     # install for this user (menu entry, login autostart) and start it. Linux only
./deck stop desktop        # quit it
./deck uninstall desktop   # remove what install added (pairing in ~/.config/deck-desktop stays)
```

`--type release` builds the minified desktop app (`desktop/build/compose/binaries/main-release/`).

## Offscreen snapshots

```sh
desktop/build/compose/binaries/main/app/Deck/bin/Deck --snapshot out.png
```

- Renders the UI offscreen to `out.png` every 2 s, with no window.
- `--snapshot-input "c:x,y d:x,y m:x,y w s:x,y,dy"` replays mouse input: click, press, move while pressed, wait, scroll. Coordinates are window pixels at 1360×860. It waits for a deck, renders once, logs `snapshot written`, and never releases the button.
- The editor is a dry run here (`LocalDryRun`): edits are logged, not sent to the deck. Buttons on other screens still act, so script only the editor.
- Pages are by index and the user reorders them. Render once without input to find coordinates first.

## The user's running app

Only one instance can hold port 47811, so a test run replaces the user's app. Restart it afterwards:

```sh
setsid nohup desktop/build/compose/binaries/main/app/Deck/bin/Deck >/dev/null 2>&1 &
```

To find it, use `pgrep -x Deck`, never `pkill -f`.

## Debugging

For behavior you can't see, add temporary `System.err.println("DBG ...")` lines, read the log, then remove them.
