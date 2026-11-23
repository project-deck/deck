# Testing on the deck

There are no automated tests. A clean compile is not a test: UI behavior is only verified once you've seen it on the device. Follow the user's testing instruction exactly. If they say they'll test, or only want a build, just build and install. When you do test, reproduce the exact condition they described (for example "only in edit mode"), check that the new build is the one installed, and say what you didn't test.

Read [safety](../workflow/safety.md) first.

## Build and install

```sh
scripts/deck.sh deck           # dev build: installs and opens Deck. Use this while iterating
scripts/deck.sh deck-release   # R8-minified build
```

- Don't test `debug` builds on the device. Compose debug builds are much slower.
- `deck.sh` finds the deck among the adb devices (`DECK_SERIAL` overrides). Several devices are usually connected, so always pass `-s <serial>` to plain `adb`.
- If Deck crashes, Android forgets it as the home app: `adb -s <serial> shell cmd package set-home-activity dev.ryly.deck/.MainActivity`.

## Using the device

- Take a screenshot right before every tap: `adb -s <serial> exec-out screencap -p > x.png`.
- The deck dims after 30 s. The first tap after that only wakes it.
- Gamepad: `adb -s <serial> shell input keyevent DPAD_UP|DPAD_DOWN|DPAD_LEFT|DPAD_RIGHT|DPAD_CENTER|BACK` (A is D-pad center, B is Back). After any focus change, check with the d-pad that focus lands somewhere sensible, and that touch still works.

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
