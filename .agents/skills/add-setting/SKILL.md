---
name: add-setting
description: Steps for adding a new setting to Deck's Settings. Use when adding, renaming or moving a setting on the deck.
---

# Add a setting

Do every step in order; each ends with a check. Read [settings](../deck-design/guides/components/settings.md) and [copy](../deck-design/guides/style/copy.md) first.

## 1. Decide where it goes

Pick its settings tab (the screen it affects), its group, and its place in the order: common first, and above anything it affects. Pick its row type from the table in [settings](../deck-design/guides/components/settings.md#rows) and its default (extras default to off).

Done when you can name the tab, the group, the row type, the default, and which other settings it hides or grays out.

## 2. Store it

In `app/.../data/Settings.kt`:

1. Add the field, with its default, to `Settings`.
2. Read it in `SettingsStore.load`, using `d.<field>` as the default so existing installs keep working.
3. Write it in `SettingsStore.save`.

Done when the field appears in all three places. Missing one silently loses the value.

## 3. Wire it up

Add a setter in `MainViewModel` that calls `updateSettings(settings.copy(...))`, next to the others, and use the value where it takes effect. If a desktop editor needs it to draw the deck correctly, add an optional field to `DeckInfo` or `DeckLive` ([protocol](../deck-engineering/guides/code/protocol.md)).

Done when changing the value changes the behavior, and it survives an app restart.

## 4. Add the row

Add the row to the tab's section in `app/.../ui/SettingsScreen.kt`, using the shared row components (`SwitchRow`, `SettingRow` and those built on it, in `shared/ui/.../common/Settings.kt`). DeckTV's settings are in `tv/.../SettingsScreen.kt` and `TvSettings.kt`. Hide it or gray it out per the rules in [settings](../deck-design/guides/components/settings.md#organization). Show the effect live if it's visible.

Done when the row is in its group in the planned order, it's one focus stop, and A or a tap edits it.

## 5. Build, document, screenshot

- Build: `./deck build`.
- Update that tab's screenshot ([screenshots](../screenshots/SKILL.md)).

Done when the build passes. Don't edit `docs/` ([docs-and-screenshots](../deck-engineering/guides/workflow/docs-and-screenshots.md)).
