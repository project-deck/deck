# Gamepad

Home, Settings and every menu are gamepad first: everything must work with only a gamepad. Deck mode is the exception: it takes no gamepad input except B and Home, so it never shows gamepad focus or button hints. Menus opened over it still take the gamepad, except Add widget, which is touch only like Deck mode (B still goes back).

## Rules

#### 1. D-pad moves, face buttons act

Moving with the d-pad never changes a setting or an option. Only face buttons change state.

Focusing a control never opens anything: no menu, screen or keyboard opens just because something got focus. Tabs and page controls are the only exception.

#### 2. Navigation is one-dimensional

Lay out each screen so navigation runs along one axis. Move between controls along one axis, and between sections along the other: for example, the vertical settings tabs, then a vertical page of settings to their right. Only grids use 2D navigation. This keeps it predictable where a press will lead.

#### 3. Navigation is predictable and reversible

Doing the opposite undoes a move: Right then Left always returns to the same item.

This also applies to menus and apps. Going back, with B or Android Back, focuses the control that opened the menu.

#### 4. Never lose focus

Something is always focused while using the d-pad. When a menu opens, focus a sensible first item. Lost focus usually happens as a bug, when a keyboard or a menu is dismissed.

#### 5. Focus the first item, not the nearest

When moving into another area, for example from the settings tabs into a page, focus its first item (the top of the page), not whatever happens to be closest.

#### 6. Show what's ahead

Scroll the focused item fully into view, plus some padding. A focused item never touches the screen edge, and related content (its description, its label) is never cut off. Ideally at least half of the next item is visible too.

Every scrolling screen can be scrolled from top to bottom with gamepad focus alone, with no need for touch.

#### 7. A enters, B leaves one level

Sliders, steppers and nested actions are entered with A. Then Left/Right adjusts the value, and A or B leaves. Choices and pickers open a popup with A instead ([settings](../components/settings.md)). Never let Left/Right change a focused row directly. B always goes back exactly one level: from a text field to its row, from a sub-editor to the menu that opened it, never out of the whole popup at once.

#### 8. Start on the sensible item

When a list opens from a single choice (Sort, a picker), focus the current choice, not the first item. After touch, nothing is focused, so the first d-pad press focuses the item that would have been focused on open.

#### 9. Bindings stay on their screen

A button or d-pad binding only works on the screen it belongs to. The d-pad never switches tabs or pages unless that is its whole job there (use L1/R1 or a tap for tabs).

#### 10. Touch-only controls never take focus

Back and close (X) buttons are for touch only. The gamepad uses B, so they never take focus, and focus never reaches them by moving past the edge of a screen. The same goes for horizontal tabs that L1/R1 switch (All apps' Games and Software). Use `Modifier.noFocus()` from `Focus.kt`.

## Focus ring

- **Always show the focus ring** while using the d-pad. Never show focus only through a change in background color or scale.
- **Use the shared ring:** `Modifier.focusRing` (outside the control) or `innerFocusRing` (inside it, for stacked rows and grid pickers), from `shared/ui/.../Visuals.kt`. Its animation is part of the look. Don't draw your own.
- **Fit the shape.** For rounded shapes, the ring's radius is the control's radius plus the gap (`focusRing` does this for corner-based shapes). For complex shapes, follow the outline with a gap.
- **Ring the main control only,** not floating extras. An app tile rings its icon, not its name label.
- **Never clipped.** Leave room around focusable items so a parent's bounds or a scroll edge never cuts the ring off.
- **Visible on accent fills.** The ring is drawn in the primary and tertiary colors, so an inner ring disappears on a control filled with an accent color (`primary`, `secondary`), such as a submit button or an active toggle. Draw a line of the surrounding surface color just inside the ring, or use the outer ring. Deck Keyboard's OK and active Shift keys do this (`ringGap` in `KeyboardUi.kt`). Check every filled state of a control, not just its default one.
