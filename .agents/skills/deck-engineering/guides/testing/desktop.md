# Testing the desktop

Test offscreen only. A test must never open a window in the user's GNOME session or send it real input ([safety](../workflow/safety.md)).

## Build and run

```sh
./deck run desktop         # build and run in the foreground (stops a running one first)
./deck install desktop     # install for this user (menu entry, login autostart) and start it. Linux and macOS
./deck stop desktop        # quit it
./deck uninstall desktop   # remove what install added (pairing in ~/.config/deck-desktop stays)
```

`--type release` builds the minified desktop app (`desktop/build/compose/binaries/main-release/`).

## macOS

- The build is `Deck.app` (`desktop/build/compose/binaries/main/app/Deck.app`, launcher `Contents/MacOS/Deck`). Install puts it in `~/Applications` with a LaunchAgent (`~/Library/LaunchAgents/dev.ryly.deck.desktop.plist`) for login.
- Settings live in `~/Library/Application Support/deck-desktop`.
- Packaging needs a full JDK 21 with `jpackage` from a vendor such as Corretto or Temurin. Android Studio's JBR has no `jpackage`, and Compose refuses Homebrew's `openjdk`. `./deck` finds a JDK with `/usr/libexec/java_home -v 21+`.
- Keystrokes and media keys need Accessibility. macOS gives it to the app that started Deck: the terminal for `./deck run desktop`, Deck.app when opened from Finder or `./deck install`.
- Now Playing state and seeking need `media-control` (Homebrew). Without it, play/pause, next and previous are sent as media keys.
- Backends are in `sys/Mac*.kt`. For a read-only check of one, a throwaway `main` run with `java -cp "desktop/build/libs/desktop.jar:Deck.app/Contents/app/*"` is enough; delete it afterwards.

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
open -a ~/Applications/Deck.app --args --hidden   # macOS, if it was installed
```

To find it, use `pgrep -x Deck`, never `pkill -f`.

## Debugging

For behavior you can't see, add temporary `System.err.println("DBG ...")` lines, read the log, then remove them.
