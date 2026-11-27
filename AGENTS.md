# AGENTS.md

Deck: an Android home app that turns a handheld or tablet into a stream deck, plus a desktop companion. Kotlin, Compose Multiplatform, one Gradle build (`app/`, `desktop/`, `keyboard/`, `tv/`, `shared/core/`, `shared/ui/`).

**You are working on the user's live devices:** the deck, the TV, their desktop session, OBS and Home Assistant are in real use. Read [safety](.agents/skills/deck-engineering/guides/workflow/safety.md) before touching any of them.

Build, install and run the apps with `./deck` from the repo root (`./deck help`; how to use it on the deck: [deck-device](.agents/skills/deck-engineering/guides/testing/deck-device.md#build-and-install), on the TV: [tv-device](.agents/skills/deck-engineering/guides/testing/tv-device.md#build-and-install)).

## Terms

Use these words, with these meanings, in code, UI text, docs and replies. Add new terms here.

**Apps and devices**
- **Deck** or **Deck app**: the Android app. Also the name of the whole project.
- **the deck**: the device running Deck ("the deck owns the layout").
- **Desktop**: the desktop companion app (`desktop/`). **A desktop** is one PC running it, paired with the deck. Always say "desktop" in UI text and docs; code can keep `PC` (`PC_VOLUME`).
- **Docked**: the deck is on USB power. Docking switches to Deck mode.
- **Deck Keyboard**: the separate, gamepad-first keyboard app (`keyboard/`, `dev.ryly.deck.keyboard`). It covers the screen and types into its own text field.
- **DeckTV**: the separate launcher app for Google TV (`tv/`, `dev.ryly.deck.tv`), built on Deck's design and `shared/ui`. A proof of concept for now.
- **the TV**: the Google TV device running DeckTV (the test one is an Onn 4K Plus on the user's real TV).

**Screens on the deck**
- **Home** or **Launcher** (the same thing): the console-style home screen (code: `Screen.LAUNCHER`, `Launcher.kt`). It has the status bar, Recents, and the Quick bar.
- **Recents** or **Recent apps**: the horizontal row of big app icons on Home.
- **Quick bar**: the row of round buttons on Home: Deck mode, App switcher, Files, Gallery, Wi-Fi, Bluetooth, Brightness, Volume, Settings, Power (code: `SystemDock`).
- **Deck mode**: the paged grid of widgets, used as the stream deck (code: `Screen.DECK`). It sits below Home.
- **All apps**: every app, in Games and Software tabs, with filter and sort. Sometimes called App grid.
- **App grid**: the grid of app tiles (`AppIconGrid`). Reuse it wherever apps appear as a grid.
- **Gallery**: screenshots and saved images (not camera photos), with an album filter and a full-screen viewer. **Screenshot albums** in Settings picks which albums it shows (Screenshots and Pictures by default).
- **App switcher**, **Notifications panel**, **Settings**.
- **Quick sidebar**: brightness and volume over any app, opened by holding the Home button or Home's Brightness and Volume buttons. An accessibility overlay window, so the app under it keeps running (`ui/QuickSidebar.kt`). Pressing Home twice opens the App switcher (`sys/HomeButton.kt`). Both need Accessibility.
- **Settings tabs**: the vertical list of Settings sections on the left (Appearance, Home, Deck, Integrations, Setup, About). Not "sidebar". The selected tab lists its page's groups under it, as **group links**.
- **Setup**: the Settings tab that lists each kind of **access** Deck can use (Notification access, Accessibility, Shizuku, root...), what it turns on, and whether this device has it.
- **Access level**: how much access Deck has, shown at the top of Setup: Level 1 **Stock** (a normal app, plus the permissions Setup lists), Level 2 **Shizuku (ADB)**, Level 3 **Root**. Each level includes the ones before it. Level 4, Deck running the whole system shell (App switcher, navigation, notifications, Quick Settings), is planned. See [access levels](docs/access-levels.md).

**Deck mode**
- **Widget**: one tile on the grid. Its **type** (`WidgetType`) is fixed. Its **look** comes from its label, icon (**glyph**), color, **tone** (Bright, Dim, Flat) and shape.
- **Page**: one screen of the grid, with its own colors (a page's `Look`).
- **Edit mode**: entered with a long press in Deck mode. Move, resize, add and remove widgets, and manage pages.
- **Inspector**: the per-widget editor, in edit mode on the deck and in the desktop's editor. (Older code and docs call the deck's one the sidebar.)
- **Add widget**: the panel of new widgets, grouped by **source**: Basics (self-contained widgets), then each integration (This deck, each desktop, Home Assistant, ...), then Web and Plugins. Within a source, related widgets share a **group** (Playback, OBS), shown as a card of **previews**: each widget drawn small by its real widget code, with its name on it.
- **Recently removed**: removed or **parked** widgets (ones that no longer fit), kept for 24 hours.
- **Dim**, **Blank**, **Lock**: idle states of the screen. Blank is pure black with the backlight off, without locking.

**Connections**
- **Pairing**: linking the deck and a desktop by confirming a 6-digit code on both.
- **Editor**: the desktop's remote editor for the deck's layout (its "Deck" tab).
- **Integration**: anything that provides widgets that control or show something: the deck's own controls, each desktop, Home Assistant, OBS and AI usage (the last two go through a desktop). Self-contained widgets such as Picture, Clock and Text are not integrations.
- **Web widget**: a widget whose state comes from an **endpoint** (a URL that returns state JSON) and whose actions are HTTP requests.
- **Plugin**: an HTTP server with a manifest that lists web widgets.
- **Secret**: a token stored only on the deck, used as `{secret:name}`.

**DeckTV**

DeckTV uses Deck's words where the idea is the same (Home, Quick bar, Edit mode, Blank, popup, focus ring).
- **Home** (on DeckTV): the screen DeckTV opens on: the Quick bar and clock on top, and a 4-column grid of **tiles** below. A tile is an app's 16:9 **banner**, or its icon and name on its icon's color.
- **Quick bar** (on DeckTV): Wi-Fi, Bluetooth, Sound, Google Home, Screen saver and Settings. Bluetooth and Sound open Google TV's own panels (Connected devices, Audio output) and turn into pills showing what's connected (a gamepad, Bluetooth audio). Settings reads **Finish setup** while the Home button service is off, and then opens on Setup.
- **Settings** (on DeckTV): DeckTV's own settings, built from Deck's (`SettingsShell`): Appearance (Deck's colors, always dark), Home, Screen saver, Setup and About tabs, and a TV settings link to Google TV's.
- **Screen saver** (on DeckTV): DeckTV's **Clock** (the old Blank), **Ribbons** (glowing ribbons that wander and twist, after Windows' one, as soft bands or thin-line **Aurora**), **Fireplace** (abstract OLED fire as layered **Flames**, glowing heat **Lines**, or a low **Embers** bed with rising sparks), **Starfield** (small white stars zooming outward from the center, after Windows' one, as **Classic** dots or **Warp** streaks), **Bubbles** (see-through soap bubbles that appear over about a minute and bounce off the edges and each other, after Windows' one, over DeckTV's Home), or Google TV's own, starting after a set time on DeckTV or from the Quick bar. With more than one picked, one starts at random each time.
- **Screen savers screen** (on DeckTV): opened from Settings' Screen saver row. A row of screen savers at the top over a full-screen **preview** of the focused one. OK picks one; Down (hinted by a gear under the focused one) slides the row away and shows its **options**, see-through except the focused row (code: `SaversScreen`, `ScreenSavers.kt`).
- **All apps** button and **Hidden apps**: the button under Home's tiles. Pressed, it turns into the Hidden apps divider, with every app that isn't on Home below it, most recently opened first. A hidden app's options add it to Home.
- **Order** (on DeckTV): how Home's tiles are ordered, in Settings' Home tab: **Manual** (moved in Edit mode, the default), **Recently opened** or **Most used**. The last two need **Usage access**, in Setup.
- **Edit mode** (on DeckTV): moving Home's tiles with the d-pad. OK picks a tile up and puts it down.
- **Home button service**: `HomeService`, the accessibility service that opens DeckTV on the Home button and over Google TV's own home screen. Google TV won't let another app be the Home app.

**UI parts**
- **Panel** or **popup** (the same thing): a modal over the current screen.
- **Picker**: a popup for choosing from a long list (icon, app, entity).
- **Focus ring**: the outline on the element that has gamepad focus.

## Guides

Rules live in two skills, as small files. Read `SKILL.md` first; it says which guide to open for each task.

- [deck-design](.agents/skills/deck-design/SKILL.md): every UI, text, motion and input change
- [deck-engineering](.agents/skills/deck-engineering/SKILL.md): planning, safety, testing, architecture

Step-by-step recipes for common tasks. Follow the matching one from start to finish:

- [add-widget](.agents/skills/add-widget/SKILL.md), [add-setting](.agents/skills/add-setting/SKILL.md), [add-integration](.agents/skills/add-integration/SKILL.md), [add-keyboard-language](.agents/skills/add-keyboard-language/SKILL.md), [screenshots](.agents/skills/screenshots/SKILL.md)
- [deck-review](.agents/skills/deck-review/SKILL.md): review a change against the guides
- [unslop](.agents/skills/unslop/SKILL.md): edit prose (docs, README) to remove AI patterns. Only when the user asks

Docs for people are in [docs/](docs/). Don't repeat their content in the guides; link to them.

The old notes in [docs/_archive/](docs/_archive/) are being moved into the guides and docs. Where they disagree, the guides win.
