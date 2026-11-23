# Text fields

## With a gamepad

- **Show the on-screen keyboard only when the user presses A** on the field, never on focus ([gamepad](../input/gamepad.md) rule 1). Then put the cursor at the end, or select the whole text so typing replaces it.
- **B or the keyboard's Enter, Done or Send button closes the keyboard, and only the keyboard.** A common bug is B closing the whole popup instead.
- **Closing the keyboard returns focus to the field** (or the button that started editing).

In code, use `InlineKeyboard` from `app/.../ui/Focus.kt`.
