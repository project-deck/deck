# Deck (launcher app)

`dev.ryly.deck` is a Jetpack Compose, Material 3 Expressive home app. It has two screens side by side:

1. **Launcher**: a console-style home. Status bar, a row of recently used apps (plus an All apps tile), and a row of round system buttons: Deck, Files, Wi-Fi, Bluetooth, Brightness, Volume, Settings, Power.
2. **Deck**: a paged grid of widgets, 6×3 by default and adjustable from 3×2 to 8×5. Used as the macro pad when docked. Cells are always square and the gap is the same both ways (snapped to whole pixels); leftover space goes to the margins, so the grid is centered.

The design aims for minimal text, icons first, labels shown only on focus, dark OLED surfaces, and full support for both the gamepad and touch.

## Build and install

```sh
./gradlew assembleRelease     # minified, signed with the local debug key
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell cmd package set-home-activity dev.ryly.deck/.MainActivity   # first time only
```

Use release builds on the device; debug Compose builds are noticeably slower there.

Toolchain: AGP 9.5.2, Gradle 9.8.2 (JDK 21 daemon), Kotlin Compose plugin 2.4.21. `compileSdk` 37, `minSdk` 33, `targetSdk` 36. Main libraries: Compose BOM, Material 3 1.5.0, `graphics-shapes`, `material-kolor` (seed-color themes).

## Code map

```
app/src/main/java/dev/ryly/deck/
  MainActivity.kt     window, gamepad mapping, dock watcher, idle dim/off
  MainViewModel.kt    all UI state: screen, panels, settings, deck layout editing
  data/
    Apps.kt           launchable apps, usage stats, Games/Software auto-detection
    Deck.kt           WidgetType catalogue, Widget, DeckLayout (grid fitting), DeckStore
    Settings.kt       Settings + AppPrefs and their stores
  sys/
    DeviceState.kt    live brightness/volume/battery/network/radios/media + setters, isDocked()
    Root.kt           `su -c` wrapper, permission self-grant, sleep/reboot/shutdown
  ui/
    App.kt            root composable: launcher/deck switch, overlays
    Launcher.kt       home screen, status bar, system dock
    AllApps.kt        Games / Software tabs, sort and filter
    Deck.kt           grid pages, edit mode (drag/resize), pixel shift
    Widgets.kt        widget rendering (shaped buttons, toggles, media, clock, battery)
    WidgetSidebar.kt  per-widget editor (label, color, shape, options)
    Panels.kt         modal panels: sliders, power, app options, add widget, sort, filter
    SettingsScreen.kt settings: Appearance, Home, Deck, About
    Components.kt     shared pieces: focus ring, menu item, BigSlider, AppIcon
    Theme.kt          dynamic color, seed presets, container-color repair
```

The state lives in one `MainViewModel` as Compose `mutableStateOf` values; there's no navigation library. `Screen` (LAUNCHER/DECK) plus the `allApps`, `panel` and `settingsOpen` flags decide what's on screen.

## Controls

| Input | Action |
|---|---|
| A | Confirm (remapped to D-pad center). Held-A repeats are dropped so long-press menus don't fire on release |
| B | Back |
| X / Y | Options menu (remapped to Menu) |
| L1 / R1 | Launcher: R1 opens the deck. Also switches tabs in All apps and sections in Settings |
| Select | Launcher: open the deck |
| Start | Nothing |
| Home | Back to the launcher |

**On the deck the gamepad is off** except B (back: leaves edit mode, otherwise goes home) and Home. Every other button, the d-pad and the sticks are swallowed in `MainActivity.dispatchKeyEvent` (`isPadKey`), so they're free for shortcuts later. Menus opened over the deck (settings, panels) still take the gamepad.

Gamepad focus (everywhere except the deck):

- **Every menu** focuses its first item when it opens (single-choice lists like Sort focus the current choice). If a menu was opened by touch, nothing can be focused until the gamepad is used, so `autoFocus()` re-requests it on the first d-pad press.

- **Home:** the most recent app is focused by default: on start, on Home, and on returning from an app. Under touch nothing can be focused, so the first d-pad press focuses it.
- **All apps:** the top-left app is focused when the screen opens and when the tab changes. Left from the grid's first column goes to the filter/sort rail; right from the rail goes back to the grid. The d-pad never changes tabs (use L/R or tap a tab).
- **Settings:** each setting is one row (label left, control right) and one focus stop with a focus ring. A toggles or cycles; left/right steps choices, sliders, steppers and the color row. The controls inside a row are touch-only. Focusing a section in the rail opens it.

On the deck, the first touch or B press after the screen dims only wakes it; it doesn't also press anything.

## Deck widgets

| Type | Kind | Notes |
|---|---|---|
| Brightness, Volume | Slider | 1–2 wide, at least 2 tall |
| Screen off, Home, Power, App | Button | Power needs a second tap within 3 s |
| Wi-Fi, Bluetooth, Do not disturb | Toggle | Switched through root (`svc`, `cmd notification`) |
| Media | Media | Play/pause for the active media session. Previous and next appear when the widget is wide |
| Clock, Battery | Display | |

Each widget has a label, a color (a Material You role or a preset seed color), a shape (6 options, including expressive polygons), and a show-label flag. Buttons, toggles, sliders, App and Battery can hide their icon or swap it for another glyph (stored by name in `opts["glyph"]`; `opts["icon"]` is "0" to hide, or "1" to show on Battery, where it's off by default). In the sidebar, the icon and the App widget's app are a single row each that opens a searchable picker panel (`ui/Pickers.kt`); the icon row shows a "Default" pill while no custom glyph is set. The glyphs (about 180 Material Symbols, rounded filled) are generated: add names to `scripts/gen-glyphs.py` and run it with an `@iconify-json/material-symbols` `icons.json`; it writes `res/drawable/ic_g_*.xml` and `data/Glyphs.kt`, reusing an existing `ic_<name>` drawable where there is one. Sliders draw a pill handle bar inside the top of their fill and show their value big and centered, inverting where the fill crosses it. It shows while touched and for 1.8 s afterwards, or all the time with "Always show value" (`opts["value"]`). It's a percentage, or with `opts["fmt"] = "abs"` the raw value: backlight 1–255 or volume step. Edit mode (long-press the deck): drag to move, resize, tap to open the sidebar editor. The toolbar adds widgets and adds or removes pages. The layout is checked for overlaps, and changing the grid size re-places widgets, adding pages if needed.

Battery fills up, down, left or right (`opts["dir"]`), with a flat or wavy edge (`opts["wave"] = "1"`). The wave is a fixed-size static ripple, not animated.

**No idle animation on the deck:** nothing on the deck screen may move on its own unless it's in edit mode or explicitly requested. Transitions in response to input or state changes (presses, toggles, value changes, page swipes) are fine.

## Docked behavior

- **Dock detection:** polls `/sys/class/power_supply/usb/present` every 500 ms and only acts after 2 matching readings. Android's own plugged state can't be used, because the [charge limiter](charging.md) suspends input while draining and Android then reports "unplugged". Reading the file works because SELinux is permissive.
- **Auto switching:** docking opens the deck, but only from the plain launcher, never out of a menu. Undocking returns home. Both can be turned off in Settings.
- **While on the deck:** the screen stays on, dims after `dimAfterSec` (default 30 s) to `dimLevel`, and goes black after `offAfterMin` (default 10 min). Pixel shift nudges the grid by up to 3 px every minute.

## Root usage

On start, `Root.ensurePermissions` grants itself `GET_USAGE_STATS` and `WRITE_SETTINGS` through `appops`, and `BLUETOOTH_CONNECT` through `pm grant`. Root also handles the radio/DND toggles and power actions (`input keyevent 223`, `svc power reboot|shutdown`). Everything is best effort: if root is denied, those features silently do nothing.

## Stored data

Shared prefs in `/data/data/dev.ryly.deck/shared_prefs/`:

| File | Contents |
|---|---|
| `deck.xml` | `layout`: JSON of pages, grid size and widgets. **The user's custom layout: back it up before testing** |
| `settings.xml` | `v1`: JSON of `Settings` |
| `apps.xml` | Hidden apps and Games/Software overrides |
| `launches.xml` | Last-launch times (adds to usage stats for ordering) |

## Device quirks

- **ColorBlendr monochrome theme:** it makes every dynamic `*Container` color pure black. `ui/Theme.kt` rebuilds any container darker than its surface. Check contrast on the device.
- **Battery broadcasts:** the receiver must be `RECEIVER_EXPORTED`. Android 13 doesn't deliver sticky system broadcasts to `NOT_EXPORTED` receivers.
- **Status:** dock auto-switching hasn't been tested with a real cable pull.
