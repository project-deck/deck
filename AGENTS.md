# AGENTS.md

Deck: an Android home app that turns a handheld or tablet into a stream deck, plus a desktop companion. Kotlin, Compose Multiplatform, one Gradle build (`app/`, `desktop/`, `keyboard/`, `tv/`, `shared/core/`, `shared/ui/`).

**You are working on the user's live devices:** the deck, the TV, their desktop session, OBS and Home Assistant are in real use. Read [safety](.agents/skills/deck-engineering/guides/workflow/safety.md) before touching any of them.

Build, install and run the apps with `./deck` from the repo root (`./deck help`).

Never add you're self as a co author when making git commits.

## Guides

Rules live in skills under `.agents/skills/`, as small files. Read a skill's `SKILL.md` first; it says which guide to open.

- [deck-design](.agents/skills/deck-design/SKILL.md): every UI, text, motion and input change
- [deck-engineering](.agents/skills/deck-engineering/SKILL.md): planning, safety, testing, architecture
- Recipes, followed start to finish: [add-widget](.agents/skills/add-widget/SKILL.md), [add-setting](.agents/skills/add-setting/SKILL.md), [add-integration](.agents/skills/add-integration/SKILL.md), [add-keyboard-language](.agents/skills/add-keyboard-language/SKILL.md), [screenshots](.agents/skills/screenshots/SKILL.md), [deck-review](.agents/skills/deck-review/SKILL.md), [unslop](.agents/skills/unslop/SKILL.md) (for user-facing prose)

This file and the guides hold rules and facts that aren't obvious from the code. They don't describe features: don't add a feature's contents, options or variants here after building it. What to update when a change is done: [docs-and-screenshots](.agents/skills/deck-engineering/guides/workflow/docs-and-screenshots.md).

## Terms

Use these words, with these meanings, in code, UI text, docs and replies. Each term is a name and what it points to. Add one only for a new screen or idea people will call by name, and never list what it contains (its buttons, tabs, kinds or options).

**Apps and devices**
- **Deck** or **Deck app**: the Android app. Also the name of the whole project.
- **the deck**: the device running Deck ("the deck owns the layout").
- **Desktop**: the desktop companion app (`desktop/`). **A desktop** is one PC running it, paired with the deck. Say "desktop" in UI text and docs; code can keep `PC` (`PC_VOLUME`).
- **Docked**: the deck is on USB power.
- **Deck Keyboard**: the separate, gamepad-first keyboard app (`keyboard/`).
- **DeckTV**: the separate launcher app for Google TV (`tv/`), built on Deck's design and `shared/ui`.
- **the TV**: the Google TV device running DeckTV, on the user's real TV.

**Screens on the deck**
- **Home** or **Launcher** (the same thing): the home screen (`Screen.LAUNCHER`).
- **Recents** or **Recent apps**: the row of big app icons on Home.
- **Quick bar**: the row of round buttons on Home (`SystemDock`).
- **Deck mode**: the paged grid of widgets, used as the stream deck (`Screen.DECK`).
- **All apps**: every app, with filter and sort.
- **App grid**: the grid of app tiles (`AppIconGrid`), wherever apps appear as a grid.
- **Gallery**: screenshots and saved images, not camera photos.
- **App switcher**, **Notifications panel**, **Settings**.
- **Quick sidebar**: brightness and volume over any app (`ui/QuickSidebar.kt`).
- **Settings tabs**: the vertical list of Settings sections on the left. Not "sidebar". **Group links**: the selected tab's list of its page's groups.
- **Setup**: the Settings tab listing each kind of **access** Deck can use.
- **Access level**: how much access Deck has: **Stock**, **Shizuku (ADB)** or **Root** ([access levels](docs/access-levels.md)).

**Deck mode**
- **Widget**: one tile on the grid. Its **type** (`WidgetType`) is fixed. Its **look** is its label, icon (**glyph**), color, **tone** and shape.
- **Page**: one screen of the grid, with its own colors (a page's `Look`).
- **Edit mode**: moving, resizing, adding and removing widgets, and managing pages.
- **Inspector**: the per-widget editor, on the deck and in the desktop's editor. Older code calls the deck's one the sidebar.
- **Add widget**: the panel of new widgets, grouped by **source** (Basics, each integration, Web, Plugins), then by **group**, shown as **previews**.
- **Recently removed**: removed or **parked** widgets (ones that no longer fit).
- **Dim**, **Blank**, **Lock**: idle states of the screen. Blank turns the backlight off without locking.

**Connections**
- **Pairing**: linking the deck and a desktop by confirming a 6-digit code on both.
- **Editor**: the desktop's remote editor for the deck's layout.
- **Integration**: anything that provides widgets that control or show something (the deck's own controls, each desktop, Home Assistant, OBS). Self-contained widgets such as Clock are not integrations.
- **Web widget**: a widget whose state comes from an **endpoint** (a URL that returns state JSON) and whose actions are HTTP requests.
- **Plugin**: an HTTP server with a manifest that lists web widgets. An **installed plugin** is one a desktop downloads and runs; a plugin **added by address** is one the deck reaches itself, at its URL.
- **Relay**: the desktop passing a paired deck's requests on to its installed plugins.
- **Secret**: a token stored only on the deck, used as `{secret:name}`.

**DeckTV** uses Deck's words where the idea is the same (Home, Quick bar, Settings, Edit mode). Its own:
- **Tile**: one app on DeckTV's Home: its 16:9 **banner**, or its icon and name.
- **Hidden apps**: the apps that aren't on Home, under the **All apps** button.
- **Recommendations**: the row of things to watch above Home's apps, from what apps publish to Android's TV provider (**Watch Next** and their **channels**).
- **Screen saver**: what DeckTV shows when idle. Picked on the **Screen savers screen** (`SaversScreen`).
- **Home button service**: `HomeService`, the accessibility service that opens DeckTV on Home. Google TV won't let another app be the Home app.

**UI parts**
- **Panel** or **popup** (the same thing): a modal over the current screen.
- **Picker**: a popup for choosing from a long list (icon, app, entity).
- **Focus ring**: the outline on the element that has gamepad focus.
