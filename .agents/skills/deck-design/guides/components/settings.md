# Settings

Settings appear in two places: full-screen Settings pages (with the settings tabs), and narrow popups and inspectors. The same rules apply to both, and to every control in them.

## Organization

- **A vertical list of uniform rows.** Settings pages are split into titled groups.
- **Order by use:** common and shared settings at the top, advanced and rare ones at the bottom. A setting that affects others goes above them.
- **Group links.** A settings tab lists its page's groups under it (`RailEntry` in `shared/ui/.../common/Rail.kt`), so keep group titles short and unique within the tab. Moving between tabs with the gamepad keeps the links closed; A or Right goes into the page and opens them. Left goes back to the tab until focus moves Up or Down in the page; after that it goes to the highlighted link.
- **Settings live with their screen.** A screen's settings go in that screen's tab (Home settings in Home, Deck mode settings in Deck).
- **Hide what has no effect, gray out what's unavailable.** Hide a setting when another setting makes it pointless (with "Show icon" off, there's no icon picker). Gray it out when it's unavailable for an outside reason (no root, the desktop is offline, a permission is missing).
- **Sensible defaults.** New options default to what most people want, and extras default to off. New things copy the current ones (a new page copies the current page's colors).

## Rows

Each setting is one row and one focus stop: its name on the left, its current value on the right. Never show every possible value inline; it makes the screen dense and intimidating.

| Setting | Row shows | Editing |
|---|---|---|
| On or off | A switch (`SwitchRow`) | A or tap toggles it |
| One of several options | The current value ("Theme: Dark") | A or tap opens a popup listing the options. Add a description under an option only if its name isn't clear |
| One of many, or a list that can grow (icons, apps, entities, limits) | The current choice (`PickerButton`) | A or tap opens a [picker](popups.md#pickers) |
| A number in a range | A slider (`SliderRow`, or `BigSlider` in popups) | A enters it, Left/Right adjusts it, A or B leaves |
| A small whole number | A stepper (`StepperRow`): minus, the value and plus as one joined group (`JoinedStepper`) | The same as a slider. While editing, the focus ring goes around the whole group |
| A color | The current swatch | A or tap opens the swatches |
| Text | The current text | See [Text](#text) |

- **Icons mark links, never settings.** Only links and shortcuts get an icon on the left: rows that take you out of Settings, to another app or Android settings (Set Deck as home app). A row that changes something here is a setting and has no icon, even when it opens a popup, a picker or its own screen (Hidden apps). The icon is how people tell the two apart.
- **Reuse the components** in `shared/ui/.../common/Settings.kt` (`SettingsShell` for the tabs and pages, `Group`, `SettingRow` and the rows built on it) and `Pickers.kt`. Deck and DeckTV both build their Settings from them. The desktop uses the same kinds of row, with the same look.
- **`ChoiceRow`** shows the value and opens the options popup (`ChoicePopup.kt` in `shared/ui`; the screen needs a `ChoicePopupHost`); a color row opens the same popup as swatches. The inspector's inline color swatches still predate these rules; switch them when you work on them.
- **Inline choice groups (inspectors and popups):** tab-like options (such as Tone, Align, or Auto/Own) fill the full width as a connected group (`Choice`). Simple multi-option picks (such as Display as or Style) fit their content width as pills (`OptionChips`). Wrapped option chips and color swatch grids balance their rows (`BalancedFlowRow`, `BalancedSwatchGrid`) so a single orphan never sits alone on the last row.
- **Turning a switch on adds; turning it off removes.** Never reveal settings by turning a switch off. Off is the simple default (auto-detect, built-in), and on is the more involved option ("Custom hub" on shows the address fields). The more switches are on, the more the app does and the more settings show.
- **Live preview:** when a setting changes something visible (brightness, colors), show the change while it's being adjusted, not after.
- **Descriptions:** most settings have none ([copy](../style/copy.md)).

## Text

- **A text setting is a row like any other.** A or tap starts editing. Focusing the row never opens the keyboard ([gamepad](../input/gamepad.md) rule 1).
- When editing starts, put the cursor at the end, or select the whole text so typing replaces it.
- **B, or the keyboard's Enter, Done or Send button, closes the keyboard and only the keyboard.** A common bug is B closing the whole popup instead.
- **Closing the keyboard returns focus to the row.**
- In code, use `InlineKeyboard` from `app/.../ui/Focus.kt`.

### Text fields

An empty field must look empty. Text inside a field reads as a value someone already typed.

- **The label goes above the field, never inside it.** Use `Field` (`shared/ui/.../common/Field.kt`), or let the group's title name it when the group holds only that field. Never use Material's floating `label`, or a placeholder that repeats the name.
- **No examples inside the field.** If it isn't clear what to type, first try a clearer label ("Refresh every" instead of "Refresh"). If that isn't enough, put a short note under the field (`Field`'s `note`, or `FieldNote`): "Like 30s or 5m", "Usually homeassistant.local:8123".
- **A placeholder only says what an empty field means,** when leaving it empty is a real choice: a widget's default label, "Default" for a service call. Search fields are the other exception: "Search" next to the search icon.
- **A field inside a labeled group** (Range: Min, Max, Step) gets a small label: `Field(small = true)`.
- **Deck Keyboard's hint** (`KeyboardField`'s `hint`) follows the same rule: the field's name or what empty means, never an example.
