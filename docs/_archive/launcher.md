# Deck (launcher app)

`dev.ryly.deck` is a Jetpack Compose, Material 3 Expressive home app. It has two screens, Home above and the Deck below:

1. **Launcher**: a console-style home. Status bar (notifications button top left; clock and battery top right), a row of recently used apps (plus an All apps tile), and a row of round system buttons: Deck, App switcher, Files, Wi-Fi, Bluetooth, Brightness, Volume, Settings, Power. Wi-Fi (signal level, off, or Ethernet), Bluetooth (off, on, connected) and Volume (muted, low, high) show live status in their icons, and the focus labels show the network name (read through root `dumpsys wifi` when Android hides it), the connected Bluetooth device count, and the brightness and volume levels; long-press Wi-Fi or Bluetooth toggles the radio through root.
2. **Deck**: a paged grid of widgets, 6×3 by default and adjustable from 3×2 to 8×5. Used as the macro pad when docked. Cells are always square and the gap is the same both ways (snapped to whole pixels); leftover space goes to the margins, so the grid is centered.

Switching screens (button, dock, Home key) slides the deck up into view or back down, cross-fading both, on a critically damped spring. Swiping up anywhere on plain Home pulls the deck up 1:1 with the finger; letting go past about a third, or with an upward fling, finishes the switch, otherwise it springs back. There's no swipe back down. This lives in `ui/App.kt` (`progress` 0 = Home, 1 = Deck).

Swiping down on plain Home pulls the **notifications panel** down from the top 1:1 instead (the first movement picks the direction). The bell button top left (a DND icon while Do not disturb is on, with the count next to it) opens it too, reached with Up from the app row. The panel lists clearable notifications (ongoing ones and group summaries are skipped). The top row has Do not disturb, Sound, Vibration and Clear all. DND is its own toggle; while it's on, Sound and Vibration read as off and are disabled. Sound switches the ringer between normal and vibrate. It never uses `RINGER_MODE_SILENT`, because on Android 13 the system turns that into DND (`set_zen_mode: important_interruptions,ringerModeExternal` in `dumpsys notification`). Vibration sets `ring_vibration_intensity` and `notification_vibration_intensity` to 0 (off) or deletes them (system default) through root, so sound off plus vibration off is quiet without DND. Swipe a notification sideways (it follows the finger) or press Left/Right to dismiss it. Notifications with buttons show Open plus their actions (reply actions are skipped). On the gamepad, A on such a card moves focus onto its buttons, A again picks one, and B goes back to the card. Without buttons, tap or A opens it. B, tapping the scrim or dragging the panel up closes the panel. Notifications come from `sys/NotificationService.kt`, a `NotificationListenerService` that `Root.ensurePermissions` enables with `cmd notification allow_listener`.

**Pinned shortcuts.** Other apps can add shortcuts to Home ("Add to home screen", e.g. a game in Droid Deck). `PinShortcutActivity` handles `CONFIRM_PIN_SHORTCUT` and accepts the request without a dialog. `AppRepository` lists pinned shortcuts (`LauncherApps.getShortcuts`, which only works while Deck is the default home app) as `AppEntry`s with a `shortcutId`, alongside apps in recents and All apps, and launches them with `startShortcut`. The focus label shows the pinning app's icon before the name, and the options menu shows its icon and name under the shortcut's (`AppEntry.hostIcon`, `hostLabel`). Hide and Games/Software choices for a shortcut are keyed by `AppEntry.prefKey` (that shortcut), not by its package. **Name and icon overrides:** options menu → Edit renames any app or shortcut or gives it an image from the photo picker (center-cropped to a square, drawn edge to edge). Stored per `AppEntry.key` by `data/AppCustom.kt` (`app_custom` prefs, `files/app_icons/`) and applied when apps load. In the options menu, Remove unpins the shortcut instead of uninstalling. App widgets and the app picker list apps only, not shortcuts.

## Build and install

`scripts/deck.sh deck` (dev: non-minified, fast incremental builds) or `scripts/deck.sh deck-release` (R8 minified, ~4 MB). The first time, make it the home app: `adb shell cmd package set-home-activity dev.ryly.deck/.MainActivity`. Both variants are signed with the local debug key, so they replace each other without losing data. `lint.checkReleaseBuilds` is off; run `./gradlew lint` when needed.

Toolchain: AGP 9.5.2, Gradle 9.8.2 (JDK 21 daemon), Kotlin 2.4.21. `compileSdk` 37, `minSdk` 33, `targetSdk` 36. Main libraries: Compose BOM, Material 3 1.5.0, `graphics-shapes`, `material-kolor` (seed-color themes); `shared/` uses Compose Multiplatform 1.13.

## Code map

The model, layout rules, theme, widget drawing, icons and font are in `shared/` so the desktop editor uses the same code (see [desktop.md](desktop.md)):

```
shared/core/src/commonMain/kotlin/dev/ryly/deck/
  data/Model.kt       WidgetType catalogue, Widget, PageInfo, DeckLayout (placement, parking), Look, color presets
  protocol/           deck ↔ desktop messages and DTO mapping
  web/                web widgets' JSON (ViewState), durations, actions and templates, plugin manifests (docs/widgets.md)
shared/ui/src/commonMain/
  kotlin/dev/ryly/deck/ui/common/
    Widgets.kt        every widget's drawing (shaped buttons, toggles, sliders, media, clock, battery, labels); WidgetEnv supplies live values and actions
    WebWidgets.kt     web widgets folded into those primitives (endpoint state under the user's styling), progress, picture, ticking timers
    Visuals.kt        Ico, focus rings, BigSlider, BatteryGlyph
    Theme.kt          seed/dynamic schemes, AppTheme, widget colors, typography (systemScheme is per platform)
    Grid.kt           DeckGrid geometry and spacing, EmptyState, PageDots
    Editing.kt        EditSpec (corner, page-flip timing), LiftedWidget (a dragged widget), FlipTab
    Glyphs.kt         generated glyph map
  composeResources/   all icons (drawable/ic_*.xml) and Google Sans Flex
```

The app:

```
app/src/main/java/dev/ryly/deck/
  MainActivity.kt     window, gamepad mapping, dock watcher, idle dim/off
  MainViewModel.kt    all UI state: screen, panels, settings, deck layout editing
  data/
    Apps.kt           launchable apps and pinned shortcuts, usage stats, Games/Software auto-detection
    Switcher.kt       running/loaded recents + active foreground services + task snapshots via root
    Deck.kt           DeckStore (layout storage; the model is in shared/core)
    Settings.kt       Settings + AppPrefs and their stores
  link/
    DeckLink.kt       desktop companion: discovery, pairing, TLS WebSocket per paired PC (see desktop.md)
    PcStore.kt        paired desktops (pcs.xml) and this deck's id
    Mapping.kt        model <-> protocol DTOs, DeckInfo for editors
  web/
    WebSources.kt     runs web widgets and pictures: polling, SSE and WebSocket push, actions, image loading (docs/widgets.md)
    Plugins.kt        plugin manifests (fetched on the deck, offered by desktop editors)
    Stores.kt         secrets (never sent to desktops), plugin URLs, stored picture images
    HaClient.kt       Home Assistant: sign-in and tokens, mDNS discovery, the WebSocket (state, templates, service calls, entity registry), held slider values
  sys/
    DeviceState.kt    live brightness/volume/battery/network/radios/media + setters, isDocked()
    Root.kt           `su -c` wrapper, permission self-grant, sleep/reboot/shutdown
    NotificationService.kt  notification listener feeding the notifications panel
  ui/
    App.kt            root composable: launcher/deck switch, overlays
    Launcher.kt       home screen, status bar, system dock
    AllApps.kt        Games / Software tabs, sort and filter
    Notifications.kt  status-bar bell button and the slide-down notifications panel
    Switcher.kt       in-app app switcher (running apps, background services, RAM/CPU usage, 2-step close / close all)
    Deck.kt           grid pages, edit mode (drag/resize/carry, page flips, overflow mode), pixel shift
    Widgets.kt        DeckWidgetEnv: the deck's live state and actions for the shared widget drawing
    WidgetSidebar.kt  per-widget editor (label, color, shape, options)
    Panels.kt         modal panels: sliders, power, app options, add widget, page settings
    SettingsScreen.kt settings: Appearance, Home, Deck, Integrations (desktops + wizard, Home Assistant instances), Setup, About (+ Android shortcut)
    HomeAssistant.kt  connecting Home Assistant (found or typed, then its login page in a WebView), entity picker, sidebar Entity row
    Components.kt     menu item, AppIcon, Overlay (focus rings and BigSlider are in shared/ui)
    Theme.kt          per-page theme helpers (the theme itself is in shared/ui)
```

The state lives in one `MainViewModel` as Compose `mutableStateOf` values; there's no navigation library. `Screen` (LAUNCHER/DECK) plus the `allApps`, `panel` and `settingsOpen` flags decide what's on screen.

## Controls

| Input | Action |
|---|---|
| A | Confirm (remapped to D-pad center). Held-A repeats are dropped so long-press menus don't fire on release |
| B | Back |
| X | Home: open App switcher. Elsewhere (e.g. All apps): options menu (remapped to Menu) |
| Y | Home: open All apps. Elsewhere (e.g. All apps): options menu (remapped to Menu) |
| L1 / R1 | Launcher: R1 opens the deck. Also switches tabs in All apps and sections in Settings |
| Select | Launcher: open the deck |
| Start | Nothing |
| Home | Back to the launcher |

**On the deck the gamepad is off** except B (back: leaves edit mode, otherwise goes home) and Home. Every other button, the d-pad and the sticks are swallowed in `MainActivity.dispatchKeyEvent` (`isPadKey`), so they're free for shortcuts later. Menus opened over the deck (settings, panels) still take the gamepad.

Gamepad focus (everywhere except the deck):

- **Every menu** focuses its first item when it opens (single-choice lists like Sort focus the current choice). If a menu was opened by touch, nothing can be focused until the gamepad is used, so `autoFocus()` re-requests it on the first d-pad press.

- **Home:** the most recent app is focused by default: on start, on Home, and on returning from an app. Under touch nothing can be focused, so the first d-pad press focuses it. Tapping an app tile on Home or in All apps selects it first (showing its focus ring and name); a second tap launches it.
- **All apps:** the top-left app is focused when the screen opens and when the tab changes. Up from the grid's top row goes to the filter/sort header dropdowns; down from the header goes back to the grid. The d-pad never changes tabs (use L/R or tap a tab).
- **Settings:** each setting is one row (label left, control right) and one focus stop with a focus ring. Pressing Right from the sidebar focuses the first setting in the current section; pressing Left returns to the sidebar. For toggles/actions, A activates them; for adjustable controls (choices, sliders, steppers, color swatches), A enters edit mode on the control so Left/Right adjusts the value, and A or B exits back to row navigation. Touch operates controls directly. Focusing a section in the rail opens it (except the Android shortcut below About, which requires A/tap).

On the deck, the first touch or B press after the screen dims only wakes it; it doesn't also press anything.

**The deck is single-touch.** `MainActivity.dispatchPrimaryOnly` passes only the first finger of each gesture while the deck is the current screen (panels over it included); extra fingers are dropped, and if the first finger lifts while others stay down the gesture ends there. Two fingers could otherwise start a second drag or resize in the middle of one, which edit mode doesn't handle. Keep this in mind before adding any multi-touch gesture to the deck. Swiping down inside the deck 3 times in a row surfaces a temporary floating "Go home" button at the top of the screen as a fail-safe.

## Deck widgets

| Type | Kind | Notes |
|---|---|---|
| Brightness, Volume | Slider | 1–2 wide, at least 2 tall |
| Screen off, Home, Power, App | Button | Power needs a second tap within 3 s |
| Wi-Fi, Bluetooth, Do not disturb | Toggle | Switched through root (`svc`, `cmd notification`) |
| Tap sounds | Toggle | The deck's own tap sounds (`Settings.tapSounds`, also in Settings → Deck → Sound), e.g. off while streaming |
| Text | Label | Optional icon then text on one line, for page titles. Size S/M/L (`opts["size"]`), start or center (`opts["align"]`); the text shrinks to fit |
| Icon | Label | A big icon with optional text centered under it |
| Media | Media | Play/pause for the active media session. Previous and next appear when the widget is wide |
| Clock, Battery | Display | |
| PC volume, Mic volume, Mute, Mic mute, Command, Keystroke | Slider / Toggle / Button | Act on a paired desktop (`opts["src"]`); see [desktop.md](desktop.md). Listed under each PC in Add widget; dim while it's offline |
| Picture | Picture | An image picked on the deck (sidebar → Image, the system photo picker) or uploaded from a desktop, or a URL such as a camera snapshot. Fit: cover, contain or fill. See [widgets.md](widgets.md) |
| Web button, toggle, slider, progress, text | Button / Toggle / Slider / Progress / Text | Content from an HTTP endpoint (polled, or pushed over SSE or a WebSocket), actions as HTTP requests, plugin widgets. Added and set up from a desktop's editor; the deck's sidebar styles them, with "Endpoint" for color and style. See [widgets.md](widgets.md) |
| HA button, slider, meter, value | Toggle / Slider / Progress / Text | A Home Assistant entity: added from Add widget's Home Assistant section, which asks for the entity next (the sidebar's Entity row changes it). Connect one or more instances in Settings → Integrations. See [widgets.md](widgets.md#home-assistant) |

Each widget has a label, a color (a Material You role or a preset seed color), a tone for single-color widgets (buttons, Clock, labels: bright, dim, or flat = colored content with no background, `opts["tone"]`; labels start flat white), a shape (6 options, including expressive polygons), and a show-label flag. Buttons, toggles, sliders, App and Battery can hide their icon or swap it for another glyph (stored by name in `opts["glyph"]`; `opts["icon"]` is "0" to hide, or "1" to show on Battery, where it's off by default). In the sidebar, the icon and the App widget's app are a single row each that opens a searchable picker panel (`ui/Pickers.kt`); the icon row shows a "Default" pill while no custom glyph is set. The glyphs (about 180 Material Symbols, rounded filled) are generated: add names to `scripts/gen-glyphs.py` and run it with an `@iconify-json/material-symbols` `icons.json`; it writes `shared/ui/src/commonMain/composeResources/drawable/ic_g_*.xml` and `shared/ui/.../ui/common/Glyphs.kt`, reusing an existing `ic_<name>` drawable where there is one. Sliders draw a pill handle bar inside the top of their fill and show their value big and centered, inverting where the fill crosses it. It shows while touched and for 1.8 s afterwards, or all the time with "Always show value" (`opts["value"]`). It's a percentage, or with `opts["fmt"] = "abs"` the raw value: backlight 1–255 or volume step. Changing the grid size re-places widgets, adding pages if needed.

Battery fills up, down, left or right (`opts["dir"]`), with a flat or wavy edge (`opts["wave"] = "1"`). The wave is a fixed-size static ripple, not animated.

## Pages

Each page has a `PageInfo`: a stable `id` (the pager's key, so moving a page doesn't rebuild what's on it) and a `look`, either null (inherit the Home colors) or its own colors. There's no global deck theme anymore; layouts from before per-page colors get the old deck colors on every page. A fresh install starts with one pure black monochrome page, and a new page copies the current page's colors. Everything drawn over the pages (toolbars, dots, sidebar) blends between two pages' colors while the pager is between them (`BlendedPageTheme`).

Deleting a page asks first if it has widgets; they go to Recently removed. The last page can be deleted; the deck then shows "The deck is empty", and an empty page shows "This page is empty". Both say to long-press and offer a Home button.

## Editing the deck

Long-press the deck to edit. Bottom bar: Add widget and deck settings on the left; the current page's actions in the middle (move left/right, page colors, delete, add a page to the right); Done on the right. Sideways swipes on the bars flip pages instead of pressing a button, so pages can be changed without grabbing a widget.

- **Move / resize:** drag a widget, or its corner arc. Moving or resizing a widget, or switching pages, hides the widget edit sidebar. Hold a dragged widget at the screen edge and a sliver of the next page appears there (its colors, square against the screen edge, rounded on the inside, grid height, with an arrow); after 550 ms the deck flips to that page (700 ms scroll) and keeps flipping while held. While the shown page isn't the one the widget came from, a floating copy follows the finger and the original stays hidden on its page so its gesture keeps running (that page stays composed during the drag).
- **Making room** (`DeckLayout.place`): covered widgets are pushed to the nearest free cells; if that fails they swap into the spot the moved widget left (as a group, or one bigger widget at that corner); then they shrink, then the rest of the page shrinks and grows back as far as it can; whatever still doesn't fit is parked. The preview shows the result, with widgets that would leave faded.
- **Remove:** drop a widget on the Remove target that replaces the bar during a drag (bottom 110 dp), or use Remove in the sidebar.
- **Recently removed:** removed and parked widgets keep their settings at the top of Add widget for 24 hours (`PARKED_TTL_MS`), then are forgotten. They're saved immediately, so a crash doesn't lose them.
- **Add widget:** tap a tile to add it (to the tapped empty cell, or the first free spot), or long-press it (a little longer than a normal long press, so scrolling wins) and drag it onto the page. The panel hides but stays alive while carrying (`MainViewModel.carry`). Tiles are grouped under a header per device.
- **Overflow mode:** adding to a full page holds the widget over the grid with "This page is full" on top. Drag it or tap a cell to place it with the rules above, or use the bar: × cancels, Add page puts it on a new page.

Popups have a close button (touch only; B closes them on the gamepad), except the Home brightness and volume slider popups which dismiss by tapping outside or pressing B.

## Docked behavior

- **Dock detection:** polls `/sys/class/power_supply/usb/present` every 500 ms and only acts after 2 matching readings. Android's own plugged state can't be used, because the [charge limiter](charging.md) suspends input while draining and Android then reports "unplugged". Reading the file works because SELinux is permissive.
- **Auto switching:** docking opens the deck, but only from the plain launcher, never out of a menu. Undocking returns home. Both can be turned off in Settings.
- **While on Home:** has its own screen timeout (`homeOffAfterMin`, default 5 min, or `System` to follow Android's display timeout). When set, it keeps the screen on until the timeout and either blanks (`homeScreenOffMethod = BLANK`, pure black with backlight off; any tap or button wakes it) or locks (`LOCK`, via `Root.sleep()`). In blank mode, `homeSleepAfterMin` optionally locks the device after it stays blank that long.
- **While on the deck:** the screen stays on, dims after `dimAfterSec` (default 30 s) to `dimLevel`, and after `offAfterMin` (default 10 min) either blanks (`ScreenOffMethod.BLANK`, pure black with backlight off) or locks the device (`ScreenOffMethod.LOCK`, via `Root.sleep()`). In blank mode, an optional `sleepAfterMin` setting locks the device after that many minutes of being blank. The `Screen off` widget follows the same method. Pixel shift nudges the grid by up to 3 px every minute.

## Root usage

On start, `Root.ensurePermissions` grants itself `GET_USAGE_STATS` and `WRITE_SETTINGS` through `appops`, `BLUETOOTH_CONNECT` through `pm grant`, and notification listener access through `cmd notification allow_listener`. Root also handles the radio/DND toggles and power actions (`input keyevent 223`, `svc power reboot|shutdown`). Everything is best effort: if root is denied, those features silently do nothing.

## Stored data

Shared prefs in `/data/data/dev.ryly.deck/shared_prefs/`:

| File | Contents |
|---|---|
| `deck.xml` | `layout`: JSON of pages (`pageInfo`: id and colors), grid size, widgets and Recently removed (`parked`, with `removedAt`). **The user's custom layout: back it up before testing** |
| `settings.xml` | `v1`: JSON of `Settings` |
| `apps.xml` | Hidden apps and Games/Software overrides |
| `launches.xml` | Last-launch times (adds to usage stats for ordering) |
| `pcs.xml` | This deck's id and paired desktops (pinned certificate fingerprint, token, last address) |
| `secrets.xml` | Secrets for web widgets (`{secret:name}`). Only names go to desktops; excluded from Android backups |
| `plugins.xml` | Plugin manifest URLs |
| `homeassistant.xml` | Home Assistant instances JSON (id, URL, client id, name; credentials are the secrets `homeassistant[.<id>].refresh` or `homeassistant[.<id>]`) |

Picture images are in `files/images/` (by content hash); unused ones are deleted at start.

## Device quirks

- **ColorBlendr monochrome theme:** it makes every dynamic `*Container` color pure black. `ui/Theme.kt` rebuilds any container darker than its surface. Check contrast on the device.
- **Animator duration scale:** `MainActivity` pins Compose's `MotionDurationScale` to `1f` via a custom `createLifecycleAwareWindowRecomposer` and resets the process-local `ValueAnimator` duration scale (for `RippleDrawable`) to `1f`, so the system "Animator duration scale" developer option doesn't speed up or disable in-app motion. System-driven window/transition animations still follow the system setting.
- **Battery broadcasts:** the receiver must be `RECEIVER_EXPORTED`. Android 13 doesn't deliver sticky system broadcasts to `NOT_EXPORTED` receivers.
- **Status:** dock auto-switching hasn't been tested with a real cable pull.
