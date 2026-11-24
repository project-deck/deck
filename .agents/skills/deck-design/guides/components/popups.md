# Popups

## Closing

- Small popups have no close (X) button: the user taps the backdrop, or presses B.
- Only show an X when the popup fills most of the screen and leaves little backdrop to tap. Put it at the top right of the popup.
- A popup that needs most of the screen (Add widget) is a bottom sheet (`Overlay(sheet = true)`): it slides up, and dragging it down or the X closes it.

## Header

- Use vertical space efficiently. Don't stack two rows, such as a row with the close button above a row with the title or search field.
- Align the items in the header with each other and with the rest of the popup.

## Content

- **No redundant rows.** Don't add a row that does what tapping the item already does (an "Open" row in an app's options).
- **Only as wide as needed.** Wide popups are harder to read.

## Pickers

A picker is a popup for choosing from a long list: icons, apps, Home Assistant entities, AI usage limits. Build it with `PickerFrame` (`Pickers.kt`).

- **Grouped** by what makes sense for the list (provider, area, category), with headers.
- **Icons** on every item where the items have one.
- **Searchable** when the list is long.
- **The current choice is marked** and focused when the picker opens, and a default choice says it's the default.

A short, fixed list of options (a setting's values) uses the same popup without groups or search ([settings](settings.md)).

## Header dropdowns

A screen's filter or sort control (All apps' Filter and Sort, Gallery's album) is a pill that opens a small menu under it, never a picker or a centered popup. Build it with `DropdownHost` (`Dropdown.kt`), so every one looks and moves the same.
