# AGENTS.md

A rooted Retroid Pocket 5 used as a docked stream deck / macro pad. Two parts:

- `app/`: **Deck** (`dev.ryly.deck`), a Compose home app with a launcher and a widget grid. See [docs/launcher.md](docs/launcher.md).
- `scripts/charge-limit.sh`: a Magisk boot script for the charge limit and bypass charging. See [docs/charging.md](docs/charging.md).

Device facts, root and kernel details, and Android upgrade research are in [docs/device.md](docs/device.md). Read the relevant doc before changing anything; this file covers only what you need to work safely.

PC and home control isn't built yet; don't start it without being asked.

## Working with the device

- Check `adb devices -l` first. ADB is sometimes over Wi-Fi (`10.10.1.71:5555`) instead of USB, so `usb/present=0` may just mean the device is unplugged.
- Root: `adb shell "su -c '...'"`. The device shell has no brace expansion, and `su -c` gets its arguments split up. For anything multi-step, push a script to `/data/local/tmp/` and run it with `sh`.
- **Don't** use `pkill -f <pattern>` through `su -c`; it kills its own shell. Find the PID and kill that.
- The user customizes the deck on the device. Back up `/data/data/dev.ryly.deck/shared_prefs/deck.xml` before any test that could change it, and keep on-device tests read-only where possible.
- Before writing to charger controls, record the original values, restore them afterwards, and leave the limiter's state as you found it. If the limiter isn't running, normal charging should be in effect.
- `/data/local/tmp/kimg/boot_b.img` is the stock boot backup. Don't delete it. Don't flash partitions without explicit approval.

## Building

```sh
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

Test on the device with release builds; debug Compose builds are much slower. There are no automated tests. Check changes on the device, and say so when something hasn't been tested on the device.

## Conventions

- **UI:** Material 3 Expressive, icons first, minimal text (no subtitles or flavor text, labels only on focus), dark near-black OLED surfaces. Everything must work with both gamepad and touch. Ask before adding explanatory copy.
- **No idle animation on the deck screen.** Nothing there may move on its own (looping or ambient motion like an animated wave, pulse or shimmer) unless it's in edit mode or the user explicitly asked for it. Transitions in response to input or state changes are fine. The deck sits on all day, on an OLED.
- **State:** all of it lives in `MainViewModel` as Compose state. Settings are stored as JSON strings in SharedPreferences. When adding a setting, update both `SettingsStore.load` and `SettingsStore.save`.
- **Root calls** go through `sys/Root.kt` and must be best effort: no crash and no blocking if `su` is denied.
- **Gamepad:** key remapping is in `MainActivity.dispatchKeyEvent`. Held-A repeats are dropped deliberately (`CONFIRM_KEYS`). The bare deck ignores the gamepad except B and Home (`isPadKey`), because the buttons are reserved for shortcuts.
- **Charge script:** POSIX `sh`/mksh only. Keep the exit handler that restores normal charging, and keep the re-applying of values on every loop.

## Keep docs current

When behavior, commands or device findings change, update the matching `docs/` file. Keep `README.md` short and written for people; detail belongs in `docs/`.
