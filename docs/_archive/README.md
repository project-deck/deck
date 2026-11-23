# Retroid Deck

Turns a rooted Retroid Pocket 5 into a docked stream deck / macro pad, which you can still pick up and game on.

- **Deck**: a home app (`dev.ryly.deck`). A console-style launcher on one side and a customizable grid of controls on the other. It switches to the grid when docked.
- **Desktop companion** (`desktop/`, Linux first): pair it with the deck to get PC controls (volume, mic, commands, shortcuts, typing, media, OBS Studio) as deck widgets, and to edit the deck's layout from the PC.
- **Charge limiter**: a Magisk boot script that keeps the battery at about 80%. While docked, it powers the device straight from USB (bypass charging).

Status: the launcher and deck work on the device. The desktop companion works on Linux (early). Home-automation control isn't built yet.

## Quick start

Needs a rooted RP5 (Magisk) connected over `adb`, and the Android SDK.

```sh
# App (scripts/deck.sh finds the RP5 among adb devices; DECK_SERIAL overrides)
scripts/deck.sh deck-release
adb shell cmd package set-home-activity dev.ryly.deck/.MainActivity

# Charge limiter (runs now and at every boot)
adb push scripts/charge-limit.sh /data/local/tmp/
adb shell "su -c 'cp /data/local/tmp/charge-limit.sh /data/adb/service.d/ && chmod 755 /data/adb/service.d/charge-limit.sh'"
adb shell "su -c 'nohup sh /data/adb/service.d/charge-limit.sh >/dev/null 2>&1 &'"
```

Grant Deck root in Magisk when it asks.

```sh
# Desktop companion (Linux)
scripts/deck.sh desktop            # build and run it here (Ctrl+C quits)
scripts/deck.sh desktop-install    # or install it: app menu entry, starts at login in the tray
```

Then on the deck: Settings → Computers, pick your PC, and confirm the code.

## Docs

- [docs/launcher.md](docs/launcher.md): how the app is built, controls, widgets, settings
- [docs/desktop.md](docs/desktop.md): the desktop companion, pairing, protocol, Linux backends, Flatpak plan
- [docs/charging.md](docs/charging.md): charge limit and bypass charging, and how they were found
- [docs/device.md](docs/device.md): device and firmware facts, root, kernel, Android upgrade options
