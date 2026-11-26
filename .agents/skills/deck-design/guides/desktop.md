# Desktop

- **The editor shows the deck exactly as the deck draws it:** same widgets, page colors and proportions, from the same shared code. When the deck changes how something looks, the desktop must match without extra work. If it doesn't, the drawing isn't shared enough.
- **Same features on both** where they make sense: anything that can be added or set up on the deck can be done from the desktop's editor too.
- **Built for mouse and keyboard.** Drag and drop, hover, the scroll wheel and keyboard shortcuts (Esc cancels a drag, PgUp and PgDn change pages) instead of gamepad focus.
- **The tray icon is monochrome and shows the connection by shape:** the deck glyph's tiles filled with a deck connected, outlined without. The system colors it to match the panel or menu bar (a template image on macOS, a symbolic icon on Linux). Only Linux's AWT tray fallback, which can't be recolored, puts the glyph on green or red.
- **The same style rules apply** ([copy](style/copy.md), [color-and-shape](style/color-and-shape.md), [motion](style/motion.md)): dark surfaces, icons first, minimal text.
- **Onboarding asks only what the whole app needs** (pair, name, start at login). Access the OS has to grant (Accessibility on macOS, /dev/uinput on Linux) or a missing helper tool (media-control) is asked for when a widget needs it: its inspector and Add widget show a `SetupNotice`, on the deck and in the editor, and its Set up opens that setup's popup on the desktop (`ui/SetupDialog.kt`). A new kind of setup goes there too, with its `SetupNeed` in `link/Setup.kt`.
- **A setup popup shows exactly what it will do:** the commands, scrollable, with Copy. It has a button that does it for you (with the system's own password prompt when it needs admin rights), a way to say you did it yourself, a live check, and Skip.
- **Showing the window always brings it to the front** (tray Open, a pairing request, a deck asking for setup), so it's never open behind other windows.
