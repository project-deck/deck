# Safety

You are working on the user's live devices. The deck, the desktop session, OBS and Home Assistant are all in real use.

## Live devices

- **Deck layout.** Back up `/data/data/dev.ryly.deck/shared_prefs/deck.xml` before anything that could change the layout, and diff against the backup afterwards. Keep on-device tests read-only where you can. How to back up and restore: [deck-device](../testing/deck-device.md).
- **Take your turn.** Other agents test on the same deck. Hold the device lock while you change anything on it ([deck-device](../testing/deck-device.md#taking-turns)). Interrupting the user is fine.
- **Stay inside Deck:** don't open other apps on the deck.
- **The TV** is the user's real TV. Stay inside DeckTV (check it's in front before sending keys), never turn off a system app on it without asking, and put back any change your test makes to Home's apps. Details: [tv-device](../testing/tv-device.md).
- **Desktop session.** Never send real keystrokes, text or mouse input to the user's desktop session (GNOME, macOS or Windows). Only F24 on Linux is allowed, read back from the uinput event device; on macOS and Windows, none. Desktop tests must not open windows ([desktop](../testing/desktop.md)). Put back any audio volume or mute you change.
- **Home Assistant** controls real devices in the user's home. Keep tests short and put everything back as it was.
- **OBS** is the user's live OBS. Read its state freely, but never start or stop streaming, recording or the virtual camera. Ask before switching scenes or changing sources. Put back any mute or volume you change.
- **Device firmware.** Don't flash partitions without approval. Don't delete `/data/local/tmp/kimg/boot_b.img` (the stock boot backup).
- **Charger controls.** Write down the original values first, restore them afterwards, and leave the charge limiter as you found it.

## Code that must stay safe

- **Pairing:** never weaken certificate pinning or the token check. Desktop commands run shell code.
- **Secrets** stay in the deck's secret store. Expand them only in what the user configured, never in what an endpoint sends. Don't put them in the layout, and never send their values to desktops (names only). That includes requests to installed plugins, which go through a desktop: secrets are never expanded into `desktop://` URLs.
- **The plugin relay** only lets paired decks through (their id and pairing token), and installed plugins listen only on their own PC. Don't loosen either.
- **Root and Shizuku** calls (`sys/Shell.kt`) are best effort. Never crash or block when `su` or Shizuku is denied or missing, and test the path with neither ([architecture](../code/architecture.md)).
