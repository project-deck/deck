# Testing on the TV

DeckTV is only verified on the TV: an Onn 4K Plus (Google TV, Android 14, `./deck devices` calls it `o4ps` or `coffey`), on the user's real TV, over wireless debugging. Read [safety](../workflow/safety.md) first.

## Taking turns

The TV has its own device lock, separate from the deck's, so DeckTV and Deck can be tested at the same time. Hold it whenever you change anything on the TV: installing, sending keys, changing settings. The rules are the deck's ([deck-device](deck-device.md#taking-turns)), with `--tv`:

```sh
./deck lock acquire --tv --wait 540 --note "what you're testing"
./deck lock release --tv
./deck lock status --tv
```

`./deck run tv`, `install tv` and `uninstall tv` take it for you.

## Build and install

```sh
./deck run tv                  # dev build: installs DeckTV, turns its Home button on and opens it
./deck install tv              # without opening it
./deck build tv                # build only
./deck run tv --dry-run        # show the TV and commands, without building or installing
```

- `tv` goes onto the one connected Google TV device without `--onto`, whatever the default device is. It refuses any other device: on the deck, DeckTV's Home button service would take over the deck's Home button.
- It installs with the build's baseline profile, so DeckTV starts compiled, as a Play Store install does. A plain `adb install` runs uncompiled and drops a frame on most scrolls.
- Always pass `-s <serial>` to plain `adb`; the deck is usually connected too.
- Wireless debugging turns itself off whenever the TV drops off Wi-Fi. If the TV is gone from `adb devices`, ask the user to turn it back on; don't try to reconnect by changing settings.

## DeckTV as Home

Google TV only lets its own launcher (`com.google.android.apps.tv.launcherx`) be the Home app. With it off, Home goes to its setup app's recovery screen (`com.google.android.tungsten.setupwraith/.RecoveryActivity`, which has a higher Home priority than any other app can have), never to DeckTV. So DeckTV leaves it on, and its **Home button service** (`tv/.../HomeService.kt`, an accessibility service) opens DeckTV over it: on the Home button, and whenever Google's home screen comes to the front. `./deck run tv` turns the service on.

- **Never turn off Google's launcher, its setup app or any other system app on the TV** without asking first. Turning off the setup app once dropped the TV off Wi-Fi until the user fixed it by hand.
- **Force-stopping DeckTV turns its Home button service off** (Android does that to any accessibility service it force-stops), and so does clearing its data. Home then goes to Google's home screen. `./deck run tv` or `./deck install tv` puts it back; by hand:
  ```sh
  adb -s <serial> shell settings put secure enabled_accessibility_services dev.ryly.deck.tv/dev.ryly.deck.tv.HomeService
  adb -s <serial> shell settings put secure accessibility_enabled 1
  ```
  Keep any other services already in that list (it's colon separated).
- `adb shell input keyevent KEYCODE_HOME` isn't seen by the service: Google's home screen opens for a moment first, then the service covers it. The real remote's Home button is caught, with no flash, and after a restart DeckTV shows with no flash either (the user checked, 2026-11-26). So judge Home by eye on the remote, not with adb.
- What adb can and can't do about Home (tried 2026-11-26, on Android 14 without root):
  - It can't turn off one part of a system app (`pm disable pkg/.Activity` fails: "Shell cannot change component state"). Only whole apps (`pm disable-user --user 0 <pkg>`).
  - The setup app also runs system updates (`SystemUpdateService`) and holds network-settings permission. Never turn it off.
  - Turning off Google's launcher (whole app) didn't touch Wi-Fi. Home then goes to the setup app's recovery screen, which tries to turn the launcher back on, can't, and closes without drawing anything. Google's launcher also runs the Dashboard, Google TV notifications, profiles, Gemini, Digital Wellbeing and "power on to last input", and all of those go with it.
  - DeckTV can't be a device owner (the kiosk way to force a Home app) while a Google account is signed in.
  - DeckTV already holds the Home role (`cmd role get-role-holders android.app.role.HOME`), but higher-priority Home activities win anyway.
- Before an experiment that could cut the TV off from adb, start a timer on the TV that undoes it unless you cancel it, so it recovers even if Wi-Fi drops:
  ```sh
  adb -s <serial> shell 'setsid nohup sh -c "sleep 300; [ -f /data/local/tmp/decktv-ok ] || pm enable <pkg>" >/dev/null 2>&1 < /dev/null &'
  # done: adb -s <serial> shell touch /data/local/tmp/decktv-ok, then put things back yourself
  ```
- Start DeckTV as Home, the way the service does: `adb -s <serial> shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n dev.ryly.deck.tv/.MainActivity`.

## Google TV's panels

DeckTV's Quick bar opens Google TV's own panels by intent action (`TvDevice.kt`), each listed in the manifest's `<queries>`. On the Onn 4K Plus:

| Button | Action | Opens |
|---|---|---|
| Bluetooth | `com.android.tv.settings.CONNECTED_DEVICES` | Connected devices (pair remotes, gamepads, earbuds) |
| Sound | `com.android.systemui.TV_MEDIA_OUTPUT_DIALOG` | Audio output |
| Google Home | `com.google.android.libraries.tv.smarthome.intent.action.OPEN_SMART_HOME` | The Google Home panel |
| Screen saver | `com.google.android.pano.action.SLEEP` | Starts Google TV's screen saver (TV Settings' "go to sleep" voice action) |

- `Settings.ACTION_BLUETOOTH_SETTINGS` resolves to nothing on Google TV, and `com.android.systemui/.Somnambulator` doesn't exist.
- To look for others: `adb -s <serial> shell dumpsys package r activity`, then try one with `am start -W -a <action>` (Back closes it).
- The remote is an external `JOYSTICK` input device, not a `GAMEPAD`, so a gamepad check must ask for `SOURCE_GAMEPAD`.
- This box can't switch the TV's inputs: it's an HDMI output, sees no other HDMI-CEC devices, and apps can't send CEC. The remote's Input button does it by IR.

## Using the TV

- **Check DeckTV is in front before sending keys.** Keys sent to Google TV act on its home screen and open real apps there:
  ```sh
  adb -s <serial> shell dumpsys activity activities | grep -m1 topResumedActivity   # must show dev.ryly.deck.tv
  ```
- Keys: `adb -s <serial> shell input keyevent DPAD_UP|DPAD_DOWN|DPAD_LEFT|DPAD_RIGHT|DPAD_CENTER|BACK|MENU`. Hold OK with `input keyevent --longpress DPAD_CENTER` (`--duration` doesn't work on this TV). MENU opens a tile's options too.
- After 60 s without input, DeckTV goes blank (a faint clock). The next key only wakes it.
- Screenshot: `adb -s <serial> exec-out screencap -p > x.png` (1920 × 1080; DeckTV lays out at 960 × 540 dp).
- **Home's order is the user's.** They change it on the TV themselves. When a test removes, adds or moves apps, put back only what your test changed, and say what you did.

## Smoothness

- Screenshots are too slow to show motion. Record the screen, then measure it frame by frame:
  ```sh
  adb -s <serial> shell screenrecord --time-limit 3 --size 960x540 /sdcard/x.mp4   # in the background, then send the keys
  adb -s <serial> pull /sdcard/x.mp4 && adb -s <serial> shell rm /sdcard/x.mp4
  ffmpeg -i x.mp4 -vf fps=60 frames/%04d.png                                     # then compare frames
  ```
- Frame times: `adb -s <serial> shell dumpsys gfxinfo dev.ryly.deck.tv reset`, send the keys, then `dumpsys gfxinfo dev.ryly.deck.tv` (janky frames, 99th percentile). Scroll a few rows first: the first scrolls after an install still compile DeckTV's own code.
- Big-screen motion rules: [motion](../../../deck-design/guides/style/motion.md).
