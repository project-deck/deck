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

DeckTV (`./deck run tv`) goes onto the TV, not the deck: [tv-device](tv-device.md).

- Don't test `debug` builds on the device. Compose debug builds are much slower.
- **Which device:** `./deck` installs on the default device, which the user chooses with `./deck pick`. It's kept in `.deck.properties` in the main checkout, so worktrees share it. Never run `./deck pick` yourself: it changes the user's default.
- `--onto <name>` (or `DECK_DEVICE`) installs on another device for one command. A name is the model's initials (`rp5`), the device name (`kona`), or the start of either. If no default is set and several devices are connected, `./deck` stops and lists them: ask the user which device to use.
- Several devices are usually connected, so always pass `-s <serial>` to plain `adb`. `./deck devices` lists their serials and marks the default.
- Force-stopping the app of the keyboard in use makes Android forget it as the keyboard (`ime set` puts it back). Deck's App switcher only removes that app's task instead (`SwitcherRepository.close`).
- Start Deck as Home: `adb -s <serial> shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n dev.ryly.deck/.MainActivity`. A plain `am start -n` makes a second Deck beside the Home one, with its own state and connections, which skews any test.
- If Deck crashes, Android forgets it as the home app: `adb -s <serial> shell cmd package set-home-activity dev.ryly.deck/.MainActivity`.

## Using the device

- Screenshot: `adb -s <serial> exec-out screencap -p > x.png`.
- The deck dims after 30 s. The first tap after that only wakes it.
- Gamepad: `adb -s <serial> shell input keyevent DPAD_UP|DPAD_DOWN|DPAD_LEFT|DPAD_RIGHT|DPAD_CENTER|BACK` (A is D-pad center, B is Back). After any focus change, check with the d-pad that focus lands somewhere sensible, and that touch still works.

## Vibration

The deck (Retroid Pocket 5) has an **ERM motor** on the PM8150B haptics block, driven by the `vendor.qti.hardware.vibrator` HAL. Found on 2026-11-23 while Deck Keyboard's vibration did nothing:

- It reports `AMPLITUDE_CONTROL` and the effects CLICK, DOUBLE_CLICK, TICK, THUD, POP and HEAVY_CLICK, but no primitives (`dumpsys vibrator_manager`).
- **Short or weak one-shots aren't felt.** `createOneShot` of 12 to 26 ms, at any amplitude, plays (the history says `finished`) but doesn't spin the motor up. Plain one-shots run at the default 1.7 V (`qcom,vmax-mv`), and amplitude scales that down.
- **Every predefined effect is the same pulse**: 8 samples at 10 ms and 3.2 V, about 80 ms (`wf_0` to `wf_5` in the device tree). That's what you feel from `EFFECT_CLICK` and `performHapticFeedback`. TICK and HEAVY_CLICK feel the same as CLICK.
- So this device has **no vibration strengths**. Don't trust `hasAmplitudeControl()` to mean "levels work". Deck Keyboard offers a strength slider only when `areAllPrimitivesSupported(PRIMITIVE_CLICK)` is true, and plays `EFFECT_CLICK` otherwise (`keyboard/.../Feedback.kt`).

Checking a device:

```sh
adb -s <serial> shell dumpsys vibrator_manager | grep -A1 mVibratorControllers   # capabilities, effects, primitives
adb -s <serial> shell dumpsys vibrator_manager | grep "opPkg: <package>"          # what an app played, and its status
adb -s <serial> shell 'cat /proc/bus/input/devices | grep -A5 hapt'               # the haptics input device
d=/sys/firmware/devicetree/base/soc/qcom,spmi@c440000/qcom,pm8150b@3/qcom,haptics@c000
adb -s <serial> shell "cat $d/qcom,actuator-type; ls $d"                         # erm or lra, and the wf_N effects
```

You can't feel a vibration over adb. A `finished` status only means it played, not that it was felt, so ask the user.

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
