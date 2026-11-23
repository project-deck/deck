# AGENTS.md

Deck: an Android home app that turns a handheld or tablet into a stream deck, plus a desktop companion. Kotlin, Compose Multiplatform, one Gradle build (`app/`, `desktop/`, `shared/core/`, `shared/ui/`).

**You are working on the user's live devices:** the deck, their desktop session, OBS and Home Assistant are in real use. Read [safety](.agents/skills/deck-engineering/guides/workflow/safety.md) before touching any of them.

## Terms

Use these words, with these meanings, in code, UI text, docs and replies. Add new terms here.

**Apps and devices**
- **Deck**: the Android app. Also the name of the whole project.
- **the deck**: the device running Deck ("the deck owns the layout").
- **Desktop**: the desktop companion app (`desktop/`). **A desktop** is one PC running it, paired with the deck. Code says `PC` (`PC_VOLUME`).
- **Docked**: the deck is on USB power. Docking switches to the Deck screen.

**Screens on the deck**
- **Home**: the console-style home screen (code: `Screen.LAUNCHER`, `Launcher.kt`). It has the status bar, the recents row, and the system buttons (code: `SystemDock`).
- **Deck screen**: the paged grid of widgets, used as the macro pad (code: `Screen.DECK`). It sits below Home.
- **All apps**: every app, in Games and Software tabs, with filter and sort. Sometimes called App grid.
- **App grid**: the grid of app tiles (`AppIconGrid`). Reuse it wherever apps appear as a grid.
- **App switcher**, **Notifications panel**, **Settings** (sections: Appearance, Home, Deck, Integrations, Setup, About).

**The Deck screen**
- **Widget**: one tile on the grid. Its **type** (`WidgetType`) is fixed. Its **look** comes from its label, icon (**glyph**), color, **tone** (Bright, Dim, Flat) and shape.
- **Page**: one screen of the grid, with its own colors (a page's `Look`).
- **Edit mode**: entered with a long press on the Deck screen. Move, resize, add and remove widgets, and manage pages.
- **Sidebar**: the per-widget editor on the deck in edit mode. On the desktop the same thing is the **inspector**.
- **Add widget**: the panel of new widgets, grouped by **source**: This device, each desktop, each integration, Web, Plugins.
- **Recently removed**: removed or **parked** widgets (ones that no longer fit), kept for 24 hours.
- **Dim**, **Blank**, **Lock**: idle states of the screen. Blank is pure black with the backlight off, without locking.

**Connections**
- **Pairing**: linking the deck and a desktop by confirming a 6-digit code on both.
- **Editor**: the desktop's remote editor for the deck's layout (its "Deck" tab).
- **Integration**: a third-party service with built-in widgets. Home Assistant is connected by the deck. OBS and AI usage go through a desktop. Settings → Integrations also lists paired desktops.
- **Web widget**: a widget whose state comes from an **endpoint** (a URL that returns state JSON) and whose actions are HTTP requests.
- **Plugin**: an HTTP server with a manifest that lists web widgets.
- **Secret**: a token stored only on the deck, used as `{secret:name}`.

**UI parts**
- **Panel** or **popup**: a modal over the current screen.
- **Picker**: a popup for choosing from a long list (icon, app, entity).
- **Focus ring**: the outline on the element that has gamepad focus.

## Guides

Rules live in two skills, as small files. Read `SKILL.md` first; it says which guide to open for each task.

- [deck-design](.agents/skills/deck-design/SKILL.md): every UI, text, motion and input change
- [deck-engineering](.agents/skills/deck-engineering/SKILL.md): planning, safety, testing, architecture

Docs for people are in [docs/](docs/). Don't repeat their content in the guides; link to them.

The design guides are still being written. Until one is filled in, follow the conventions in [docs/_archive/AGENTS.md](docs/_archive/AGENTS.md).
