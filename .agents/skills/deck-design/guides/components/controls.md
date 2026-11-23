# Controls

Wherever they appear: Settings, the inspector, popups. On the gamepad, adjustable controls are entered with A ([gamepad](../input/gamepad.md) rule 7).

| Need | Use |
|---|---|
| On or off | A switch (`SwitchRow`) |
| One of a few (usually fixed number) options | A connected button group (`Choice`, `ChoiceRow`) |
| One of many (potentially variable number) of options (icons, apps, entities, limits) | A button that opens a picker (`PickerButton`, [popups](popups.md)). Never a long inline list |
| A number in a range | A slider (`SliderRow`, or `BigSlider` in popups) |
| A small whole number | A stepper (`StepperRow`) |
| A color | Swatches (`Swatch`) |

- **Reuse these components** from `SettingsScreen.kt` and `Pickers.kt`. The desktop uses the same kinds of control, with the same look.
- **Live preview:** when a control changes something visible (brightness, colors), show the change while it's being adjusted, not after.
