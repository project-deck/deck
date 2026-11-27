# Architecture

One Gradle build, Kotlin and Compose:

| Module | What |
|---|---|
| `app/` | The deck: Android home app (`dev.ryly.deck`). Launcher plus a paged grid of widgets |
| `desktop/` | Desktop companion (Compose Multiplatform: Linux, macOS, Windows). Runs PC actions for deck widgets and edits the deck remotely |
| `keyboard/` | Deck Keyboard: a separate app, a full-screen gamepad-first keyboard (input method). Uses `shared/ui` for the theme and focus ring, and nothing else from Deck |
| `tv/` | DeckTV: a separate app, a launcher for Google TV (`dev.ryly.deck.tv`). Uses `shared/ui` for the theme, focus ring, popups (`ui/common/Popups.kt`) and focus layers (`ui/common/FocusLayer.kt`). Its app grid is its own, not Deck's `AppIconGrid` |
| `shared/core/` | Model and layout rules (`data/Model.kt`, `DeckLayout`), deck and desktop protocol, web widget JSON and plugin manifests. Android and JVM |
| `shared/ui/` | Theme, every widget's drawing, grid geometry, editing visuals, icons and font |

## Rules

- **Shared code first.** Anything both apps draw or compute goes in `shared/`, with platform parts behind `expect`/`actual`. Never copy deck code into `desktop/`. The desktop editor must show exactly what the deck shows.
- **Widgets draw once, in `shared/ui`.** They get live values and actions through `WidgetEnv`. The deck's env is in `app/.../ui/Widgets.kt`. The desktop's `PreviewEnv` uses the state the deck reports and ignores actions.
- **The deck owns the layout.** Desktops send edits, and the deck applies them with its own rules ([protocol](protocol.md)).
- **Each desktop owns its actions and commands.** PC widgets point at their desktop with `opts["src"]`.
- **Web widgets, plugins and Home Assistant run on the deck.** Desktops only set them up.
- **Desktop OS code goes behind the interfaces in `desktop/.../sys/Backends.kt`,** one backend per OS (`Platform` picks it). Anything that runs a host process goes through `HostExec` (it adds `flatpak-spawn --host` inside a Flatpak), and command widgets run through `Platform.shell` (`sh -c`, or `cmd /c` on Windows).
- **Deck runs on stock devices.** Anything that needs more than a normal app gets goes through `app/.../sys/Access.kt` (what this device allows), `Shell` (root, then Shizuku) and `SystemActions` (lock, power, Quick Settings, recents, each with its fallbacks). Never call `Root` directly. Each feature gets a getter on `AccessState` (`canLock`, `canToggleRadios`), and its UI is hidden when the device can never do it, or sends you to Setup when it needs a grant ([settings](../../../deck-design/guides/components/settings.md#organization)). New access goes in Setup (`ui/Setup.kt`).
- **Sharing with DeckTV never changes Deck.** Code moves into `shared/ui` only as it is, with no change to how Deck behaves, and Deck is built after the move. When DeckTV needs something different, it gets its own code in `tv/` instead of a new option on Deck's.
- **Icons are Compose resources** (`Ico(Res.drawable.ic_x)`). To add Material Symbols glyphs, add their names to `scripts/glyphs.txt` and run `./deck glyphs path/to/icons.json`.

## Where to start reading

| For | Read |
|---|---|
| Deck UI state | `app/.../MainViewModel.kt` |
| Deck window, input, dock, dimming | `app/.../MainActivity.kt` |
| Widget kinds and layout rules | `shared/core/.../data/Model.kt` |
| Widget drawing | `shared/ui/.../ui/common/Widgets.kt` |
| Deck and desktop link | `app/.../link/DeckLink.kt`, `desktop/.../link/Hub.kt` |
| Desktop editor | `desktop/.../ui/Editor.kt` |
| DeckTV | `tv/.../TvState.kt` (what's on screen, Home's order and editing), `Screens.kt` (Home and the options popup), `ScreenSavers.kt` (the Clock and the Screen savers screen), `Ribbons.kt` (the Ribbons screen saver), `Usage.kt` (last opened and time used, for Home's order), `TvGrid.kt` (the tile grid, d-pad moves and scrolling), `Apps.kt` (installed apps and Home's saved order), `HomeService.kt` (the Home button), `MainActivity.kt` (keys and the idle blank) |
| Deck Keyboard | `keyboard/.../KeyboardService.kt` (input and the app's text), `KeyboardState.kt` (editing and focus), `Layout.kt` (the key grid), `Settings.kt` (settings and button bindings), `SettingsActivity.kt` (settings screen) |
