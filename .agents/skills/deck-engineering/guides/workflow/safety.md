# Safety

You are working on the user's live devices. The deck, the desktop session, OBS and Home Assistant are all in real use, often while you work.

## Live devices

- **Deck layout.** Back up `/data/data/dev.ryly.deck/shared_prefs/deck.xml` before anything that could change the layout, and diff against the backup afterwards. Keep on-device tests read-only where you can. How to back up and restore: [deck-device](../testing/deck-device.md).
- **The deck's screen.** Take a screenshot right before every tap, because the user may be using the device. Stay inside Deck: don't open other apps.
- **Shared device.** If the user says another agent is using the deck, don't install builds on it.
- **Desktop session.** Never send real keystrokes, text or mouse input to the user's GNOME session. Only F24 is allowed, read back from the uinput event device. Desktop tests must not open windows ([desktop](../testing/desktop.md)). Put back any audio volume or mute you change.
- **Home Assistant** controls real devices in the user's home. Keep tests short and put everything back as it was.
- **OBS** is the user's live OBS. Read its state freely, but never start or stop streaming, recording or the virtual camera. Ask before switching scenes or changing sources. Put back any mute or volume you change.
- **Device firmware.** Don't flash partitions without approval. Don't delete `/data/local/tmp/kimg/boot_b.img` (the stock boot backup).
- **Charger controls.** Write down the original values first, restore them afterwards, and leave the charge limiter as you found it.

## Code that must stay safe

- **Pairing:** never weaken certificate pinning or the token check. Desktop commands run shell code.
- **Secrets** stay in the deck's secret store. Expand them only in what the user configured, never in what an endpoint sends. Don't put them in the layout, and never send their values to desktops (names only).
- **Root** calls (`sys/Root.kt`) are best effort. Never crash or block when `su` is denied.
