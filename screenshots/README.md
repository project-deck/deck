# App Screenshots Reference

Reference screenshots of every major page across the **Deck** (Android launcher/macro pad) and **Desktop** companion apps.

## Deck App (`app/`)

- **Onboarding** (first start, or Settings → About → Run setup again)
  - [Welcome](deck/onboarding/welcome.png)
  - [Size (Home preview)](deck/onboarding/size.png)
  - [What's Deck for?](deck/onboarding/uses.png)
  - [How should Deck open?](deck/onboarding/mode.png)
  - [Device setup](deck/onboarding/access.png)
  - [Deck grid](deck/onboarding/grid.png)
  - [Connect](deck/onboarding/connect.png)
  - [All set](deck/onboarding/done.png)
  - [Starter layout](deck/onboarding/starter-layout.png)
- **Home**
  - [Home screen](deck/home/home.png)
  - [Notifications panel](deck/home/notifications.png)
  - [All apps (Games)](deck/home/all-apps.png)
    - [All apps (Software)](deck/home/all-apps-software.png)
    - [App options popup](deck/home/app-options.png)
  - [App switcher](deck/home/app-switcher.png)
  - [Brightness popup](deck/home/brightness.png)
  - [Volume popup](deck/home/volume.png)
  - [Power popup](deck/home/power.png)
  - [Quick sidebar (hold Home, over any app)](deck/home/quick-sidebar.png)
- **Settings**
  - [Appearance](deck/settings/appearance.png)
  - [Home](deck/settings/home.png)
    - [Hidden apps](deck/settings/hidden-apps.png)
  - [Deck](deck/settings/deck.png)
  - [Integrations](deck/settings/integrations.png)
    - [Add desktop](deck/settings/add-desktop.png)
    - [Add Home Assistant](deck/settings/add-home-assistant.png)
  - [Setup](deck/settings/setup.png)
  - [About](deck/settings/about.png)
- **Deck**
  - [Deck grid](deck/deck/deck.png)
  - [Edit mode](deck/deck/edit-mode.png)
    - [Widget sidebar](deck/deck/widget-sidebar.png)
    - [Add widget panel](deck/deck/add-widget.png)
      - [Recently removed, all](deck/deck/add-widget-removed.png)
    - [Page settings panel](deck/deck/page-settings.png)

## Deck Keyboard (`keyboard/`)

- [Settings](keyboard/settings.png)
  - [Feedback and buttons](keyboard/settings-buttons.png)
- [Keyboard, with suggestions](keyboard/keyboard.png)
  - [Accents (hold A)](keyboard/accents.png)

## Desktop App (`desktop/`)

- **Deck (Editor)**
  - [Editor & Page settings](desktop/editor/editor.png)
  - [Add widget panel](desktop/editor/add-widget.png)
  - [Widget inspector](desktop/editor/widget-inspector.png)
- **Integrations**
  - [Integrations (Home Assistant)](desktop/integrations/integrations.png)
    - [Add server](desktop/integrations/add-server.png)
  - [Add secret](desktop/integrations/add-secret.png)
  - [Add plugin](desktop/integrations/add-plugin.png)
- **Commands**
  - [Commands](desktop/commands/commands.png)
- **Devices**
  - [Devices & Activity](desktop/devices/devices.png)
- **Settings**
  - [Settings](desktop/settings/settings.png)

## Notes & Bugs Observed

1. **Deck — Settings focus after closing sub-screens/modals (`Hidden apps`, `Add desktop`)**: Pressing Back (`B`) to close `Hidden apps` (from Settings → Home) or `Add desktop` (from Settings → Integrations) does not restore controller focus to the row that opened it; focus falls back to the Settings rail / another section instead.
2. **Deck — Page settings duplicate label**: In Deck edit mode → Page settings (`deck/deck/page-settings.png`), both the `Inherit from Home / Override` row and the `Dark / Light / Auto` row are labeled **Theme** (the desktop editor labels the first one **Colors**).
3. **Desktop — Settings page doesn't scroll**: In `desktop/settings/settings.png`, the Settings screen uses a non-scrolling `Column`, so when both OBS and AI usage are enabled, the bottom of the **AI usage** card (e.g. its "Settings from T3 Code" / manual config controls) is clipped below the 860 px window height.
