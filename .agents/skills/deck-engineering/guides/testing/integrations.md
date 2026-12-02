# Testing integrations

Web widgets, plugins added by address and Home Assistant run on the deck. They're set up from the desktop. Installed plugins run on a desktop. Read [safety](../workflow/safety.md) first.

## Web widgets and plugins added by address

1. Run `python3 examples/plugin-demo/server.py`. Its log shows every fetch and action.
2. `adb -s <serial> reverse tcp:8787 tcp:8787`
3. Back up `deck.xml` ([deck-device](deck-device.md)). In a copy, add a temporary first page with test widgets pointing at `http://127.0.0.1:8787/...`, then restore that copy to the deck.
4. Afterwards, restore the original backup. Delete `plugins.xml` and `secrets.xml` if you created them.

- The deck keeps each plugin's last manifest in `plugins.xml` and builds plugin widgets from it, so a manifest change shows after Reload plugins (or when Deck mode next opens), not straight away.
- Icons a source names that aren't bundled are downloaded to `files/icons/` on the deck (and `icons/` in the desktop's config folder). Delete that folder to download them again.

## Installed plugins

Test the desktop's side without replacing the user's running app: give a second copy its own config folder and port.

1. `XDG_CONFIG_HOME=/tmp/x`, with `/tmp/x/deck-desktop/config.json` setting another `port` (47899), `adbReverse: false`, and a test deck in `decks` (`tokenHash` is the SHA-256 hex of a token you pick).
2. List plugins in `/tmp/x/deck-desktop/plugins/installed.json` (`{"plugins": [{"id": "demo", "dir": "<repo>/examples/plugin-demo"}]}`): folders run in place.
3. Start it with `--snapshot`, so it shows no window or tray icon. Stop it by its PID.
4. `curl -k https://127.0.0.1:47899/p/<plugin>/<path> -H "X-Deck-Id: <id>" -H "X-Deck-Token: <token>"` goes through the relay. A small WebSocket client speaking the deck protocol (hello with that token) gets `plugins.installed`, and sending `info` and `layout` lets `--snapshot-input` render the editor.

- It still advertises itself on the network (mDNS), so the deck's list of desktops shows it while it runs.
- Each plugin's settings, data and log live under `plugins/<id>/` in the config folder. Delete the test folder afterwards.

## Home Assistant

- These are the user's real lights and switches. Keep tests short and put everything back.
- To see the setup screens: back up `secrets.xml` and `homeassistant.xml`, sign out, then restore both with the app stopped. This only works with a long-lived token, because signing out revokes a sign-in's refresh token.
- Sliders on real lights: check again a few seconds after letting go. Some lights (Cync) keep reporting old values for seconds.

## OBS

Read-only. Read any state you like, but never start or stop streaming, recording or the virtual camera. Ask before switching scenes or toggling sources. Put back any mute or volume you change.
