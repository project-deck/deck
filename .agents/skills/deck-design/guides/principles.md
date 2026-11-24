# Principles

Any rule in these guides can be broken in special circumstances, or when the user explicitly asks.

- **Standard Material 3 Expressive.** Look like a modern Android app, not a copy of a game console's UI: no Switch-style underlined tabs or flat back buttons.
- **Minimal and clean.** Icons first, very little text ([copy](style/copy.md)), near-black surfaces.
- **Consistent.** Reuse the existing components and patterns. When the same thing appears in two places, make it one shared component (like the app grid), so the two can't drift apart. The desktop draws the deck exactly as the deck does.
- **Gamepad and touch are equal.** Every feature works with both ([gamepad](input/gamepad.md), [touch](input/touch.md)), except Deck mode, which is touch only.
- **Nothing destructive without a way back:** a confirmation, or somewhere to recover it (Recently removed). Small removals that are quick to redo, like unpinning a shortcut or deleting a command, need neither.
- **Ask where it's needed.** The first-start wizard only asks what shapes the whole app (size, what Deck is for, how it opens, access, the grid). Setup that belongs to one screen, like Gallery's albums and photo access, is asked the first time that screen opens.
