# Testing on the deck

There are no automated tests; UI behavior is only verified on the device. When to test at all: [process](../workflow/process.md#testing). Read [safety](../workflow/safety.md) first.

## Taking turns

Several agents share one deck. Hold the device lock (`./deck lock`) whenever you change anything on it: installing, tapping or sending keys, root commands, restoring files. Read-only commands (screenshots, `dumpsys`, logs) don't need it.

```sh
./deck lock acquire --wait 540 --note "what you're testing"   # waits in a queue for your turn
./deck lock release                                            # as soon as you're done with the device
./deck lock status
```

- `./deck run`, `./deck install`, `./deck uninstall` and `./deck bench` acquire it for you before changing the device (after building), and keep it.
- Acquiring again renews your hold. A hold expires 20 minutes after it was last acquired, so renew it during long sessions.
- If `acquire` exits 1, the deck is still busy. You keep your place in the queue for 60 s: work on something else or run it again.
- Always release when you're done, including when you stop early. Never `--force` someone else's hold unless the user says so.
- You're identified by your T3 thread (`T3CODE_THREAD_ID`). Outside T3, set `DECK_LOCK_OWNER` to a name of your own.

## Build and install

Use `./deck` from the repo root (`deck.cmd` on Windows). `./deck help` lists everything.

```sh
./deck run                     # dev build: installs and opens Deck as Home. Use this while iterating
./deck run --type release      # R8-minified build
./deck run keyboard            # Deck Keyboard dev build (minified, as it stays in memory): installs it and makes it the keyboard
./deck build [keyboard]        # build only, no device
./deck install [keyboard]      # install without opening
./deck run --dry-run           # show the device and commands, without building or installing
```

On Linux, `./deck` builds the Android apps in RAM (`/tmp/deck-builds-<user>/`) to spare the SSD, or in `build/` when RAM is low. `./deck build` prints where the APK is. Plain `./gradlew` and the desktop app still use `build/`.

DeckTV (`./deck run tv`) goes onto the TV, not the deck: [tv-device](tv-device.md).

- Don't test `debug` builds on the device. Compose debug builds are much slower.
- **Which device:** `./deck` installs on the default device, which the user chooses with `./deck pick`. It's kept in `.deck.properties` in the main checkout, so worktrees share it. Never run `./deck pick` yourself: it changes the user's default.
- `--onto <name>` (or `DECK_DEVICE`) installs on another device for one command. A name is the model's initials (`rp5`), the device name (`kona`), or the start of either. If no default is set and several devices are connected, `./deck` stops and lists them: ask the user which device to use.
- Several devices are usually connected, so always pass `-s <serial>` to plain `adb`. `./deck devices` lists their serials and marks the default.
- Force-stopping the app of the keyboard in use makes Android forget it as the keyboard (`ime set` puts it back). Deck's App switcher only removes that app's task instead (`SwitcherRepository.close`).
- Start Deck as Home: `adb -s <serial> shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n dev.ryly.deck/.MainActivity`. A plain `am start -n` makes a second Deck beside the Home one, with its own state and connections, which skews any test.
- If Deck crashes, Android forgets it as the home app: `adb -s <serial> shell cmd package set-home-activity dev.ryly.deck/.MainActivity`.
- **Updates only check in release builds** (`-PreleaseVersion=X.Y.Z`); dev builds never do. To test one, seed `shared_prefs/updates.xml` (its `body` is GitHub's release list) with releases whose files a local server hands out, rather than publishing anything. Android lets an app update another app without asking only once it installed that app itself, and at most once per app every 30 s: a second update sooner, or the first after an `adb install`, asks.

## Using the device

- Screenshot: `adb -s <serial> exec-out screencap -p > x.png`.
- The deck dims after 30 s. The first tap after that only wakes it.
- Gamepad: `adb -s <serial> shell input keyevent DPAD_UP|DPAD_DOWN|DPAD_LEFT|DPAD_RIGHT|DPAD_CENTER|BACK` (A is D-pad center, B is Back). After any focus change, check with the d-pad that focus lands somewhere sensible, and that touch still works.

## Vibration

The deck (Retroid Pocket 5) has an ERM motor with **no vibration strengths**, whatever `hasAmplitudeControl()` says:

- Short or weak one-shots (`createOneShot` under about 30 ms, at any amplitude) play but aren't felt.
- Every predefined effect (CLICK, TICK, HEAVY_CLICK...) is the same 80 ms pulse.
- So offer a strength only when `areAllPrimitivesSupported(PRIMITIVE_CLICK)` is true, and play `EFFECT_CLICK` otherwise (`keyboard/.../Feedback.kt`).
- `adb -s <serial> shell dumpsys vibrator_manager` shows a device's effects and primitives, and what each app played. A `finished` status only means it played, not that it was felt: ask the user.

## Back up and restore the layout

```sh
adb -s <serial> shell "su -c 'cat /data/data/dev.ryly.deck/shared_prefs/deck.xml'" > backups/deck-$(date +%s).xml
```

To restore, push the backup to `/data/local/tmp/deck.xml`, then push and run this script with `su -c 'sh /data/local/tmp/restore.sh'`:

```sh
am force-stop dev.ryly.deck
cat /data/local/tmp/deck.xml > /data/data/dev.ryly.deck/shared_prefs/deck.xml   # cat keeps owner and mode
am start -n dev.ryly.deck/.MainActivity
```

Then pull `deck.xml` again and diff it against the backup.

## Root shell

- `adb shell "su -c '...'"` splits arguments, and the device shell (mksh) has no brace expansion. For anything non-trivial, push a script to `/data/local/tmp/` and run it with `sh`.
- Never use `pkill -f`: it matches its own shell and kills your command. Find the PID and kill that.
- **Force-stopping Deck turns its accessibility service off**, like any app's (`am force-stop`, and some scripts do it). To restart Deck, kill its process as root instead (`kill $(pidof dev.ryly.deck)`): Android starts it again as Home and the service stays on.
- **Uninstalling Deck gives it a new UID on reinstall,** so Magisk forgets its root grant (and Android its special access). Put the grant back with `su -c 'magisk --sqlite "INSERT OR REPLACE INTO policies (uid,policy,until,logging,notification) VALUES(<uid>,2,0,1,1)"'` (the UID is `userId` in `dumpsys package dev.ryly.deck`), then tap Root in Settings › Setup so Deck checks again.
