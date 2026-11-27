# Testing the desktop

Test offscreen only. A test must never open a window in the user's desktop session or send it real input ([safety](../workflow/safety.md)).

## Build and run

```sh
./deck run desktop         # build and run in the foreground (stops a running one first)
./deck install desktop     # install for this user (menu entry, login autostart) and start it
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

## Windows

- Use `deck.cmd` (from cmd or PowerShell). It needs a JDK 21 with `jpackage` (Temurin: `winget install EclipseAdoptium.Temurin.21.JDK`). The Android SDK isn't needed for the desktop app.
- The build is `desktop/build/compose/binaries/main/app/Deck/Deck.exe`. Install copies it to `%LOCALAPPDATA%\Programs\Deck`, adds a Start menu shortcut, and starts it at login through the `Deck` value in `HKCU\Software\Microsoft\Windows\CurrentVersion\Run` (the app's Start at login switch writes the same value).
- Settings live in `%LOCALAPPDATA%\deck-desktop`.
- Nothing needs setting up: keystrokes go through `SendInput`, volume through Core Audio, Now Playing through the system media controls (GSMTC, WinRT). Keystrokes don't reach apps running as administrator.
- The first run asks Windows Defender Firewall to allow Deck. Without Allow on private networks, decks can't reach it over Wi-Fi.
- Backends are in `sys/Win*.kt`, with JNA bindings and COM and WinRT calls by vtable index in `WinNative.kt`. For a read-only check, run a throwaway `.java` file with `java -cp "desktop/build/compose/binaries/main/app/Deck/app/*" Probe.java`; delete it afterwards.
- Git Bash mangles `cmd /c` arguments; run `deck.cmd` through `powershell.exe -Command` instead.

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

On Windows, start `%LOCALAPPDATA%\Programs\Deck\Deck.exe --hidden` if it was installed.

To find it, use `pgrep -x Deck` (Windows: `tasklist /FI "IMAGENAME eq Deck.exe"`, then `taskkill /PID`), never `pkill -f`.

## Debugging

For behavior you can't see, add temporary `System.err.println("DBG ...")` lines, read the log, then remove them.
