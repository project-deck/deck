# State and settings

## Deck

- All UI state lives in `MainViewModel` as Compose `mutableStateOf` values. There's no navigation library: `Screen` plus a few flags (`allApps`, `panel`, `settingsOpen`) decide what's shown.
- **Settings** are one `Settings` data class, stored as JSON in SharedPreferences (`settings.xml`, key `v1`). To add one, add the field with its default to `Settings`, then add it to **both** `SettingsStore.load` (read it with that default, so old installs keep working) and `SettingsStore.save`. Missing either one silently loses the value.
- Settings for one screen belong in that screen's section of `SettingsScreen.kt`.

Stored files in `/data/data/dev.ryly.deck/shared_prefs/`:

| File | Holds |
|---|---|
| `deck.xml` | The layout: pages, widgets, Recently removed. The user's real setup: back it up before testing |
| `settings.xml` | `Settings` |
| `pcs.xml` | Paired desktops (pinned certificate, token) |
| `secrets.xml` | Web widget secrets. Never sent to desktops, excluded from backups |
| `plugins.xml`, `homeassistant.xml` | Plugin URLs, Home Assistant instances |

## Desktop

Config is in `~/.config/deck-desktop/config.json` (`link/Config.kt`). `tls.p12` there is the desktop's certificate. Decks pin it, so deleting it means pairing every deck again.
