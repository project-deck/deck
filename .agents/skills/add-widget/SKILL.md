---
name: add-widget
description: Steps for adding a new widget type to Deck mode, on the deck and in the desktop editor. Use when adding a widget type, or a new kind of control or display to Add widget.
---

# Add a widget type

Do every step in order. Each one ends with a check; don't move on until it passes. Read [widgets](../deck-design/guides/widgets/widgets.md) first, and [live-state](../deck-design/guides/widgets/live-state.md) if the widget controls or shows something outside the deck.

## 1. Decide what it is

Pick the widget's **kind** (`Kind`: button, toggle, slider, display, label, media, progress, picture, drawing) and its **source**: this device, a desktop (`remote = true`), an integration (Home Assistant: `ha = true`; OBS and AI usage are remote), or the web (`web = true`). Reuse an existing kind's look before inventing one.

Done when you can say the kind, the source, its smallest, largest and default size, and what a tap or drag does.

## 2. Add it to the catalogue

Add an entry to `WidgetType` in `shared/core/.../data/Model.kt`, next to the others from the same source: icon, a short plain title ([copy](../deck-design/guides/style/copy.md)), kind, min/max/default size, and flags. If it needs a capability the computed properties don't give it (`hasShape`, `hasLabel`, `hasGraph`, ...), extend them there.

Add widget lists types by their flags (`app/.../ui/Panels.kt`, `desktop/.../ui/Panels.kt`). Done when the new type falls into the right group in both.

## 3. Draw it

In `shared/ui/.../ui/common/Widgets.kt`: its default icon (`defaultGlyph`, or `toggleIcons` for a toggle's on and off icons) and its branch in `WidgetContent` if the kind's standard drawing isn't enough. An integration's widget builds a `ViewState` in that integration's file (`ObsWidgets.kt`, `AiWidgets.kt`) and draws through `viewLive`. If it shows something no field covers yet, add the field to `ViewState` and map it in `viewLive`, so web widgets and plugins get it too ([architecture](../deck-engineering/guides/code/architecture.md)).

Done when it draws correctly at its smallest and largest size, with and without a label, in a bright, a dim and a flat tone.

## 4. Make it work on the deck

In `app/.../ui/Widgets.kt` (`DeckWidgetEnv`): `live()` returns its state and `act()` handles taps and drags.

- **Remote:** add an action id to `Actions` in `shared/core/.../protocol/Protocol.kt`, send it with `vm.link.invoke(...)`, and handle it in the desktop's dispatch in `desktop/.../link/Hub.kt`.
- Follow [live-state](../deck-design/guides/widgets/live-state.md): optimistic, dimmed while offline.

Done when every action the widget sends has a handler, and it dims while its source is offline.

## 5. Show it in the desktop editor

In `desktop/.../ui/Editor.kt` (`PreviewEnv.live()`), return the same state the deck shows. If the value only exists on the deck, add an optional field to `DeckLive` in `Protocol.kt` ([protocol](../deck-engineering/guides/code/protocol.md)) and fill it where the deck builds `DeckLive` in `MainViewModel`.

Done when the editor preview looks like the deck.

## 6. Add its options

Options live in the widget's `opts`. Add them to both inspectors with the same rows: the deck's in `app/.../ui/WidgetSidebar.kt` and the desktop's in `desktop/.../ui/Panels.kt`. Follow [settings](../deck-design/guides/components/settings.md).

Done when both inspectors offer the same options, and every option changes what the widget shows or does.

## 7. Build, document, screenshot

- Build both apps: `./gradlew :app:assembleDev :desktop:compileKotlin`.
- Add or update screenshots ([screenshots](../screenshots/SKILL.md)) if Add widget or an inspector looks different.

Done when both builds pass. Don't edit `docs/` ([docs-and-screenshots](../deck-engineering/guides/workflow/docs-and-screenshots.md)). Testing beyond that follows [process](../deck-engineering/guides/workflow/process.md#testing).
