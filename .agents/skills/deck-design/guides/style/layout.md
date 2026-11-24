# Layout

- **Exact spacing.** Gaps are even, dividers are centered between what they divide, and icon parts have room around them. Check spacing on a screenshot, pixel by pixel; it's the thing most often gotten wrong.
- **Align to the content.** Items line up with each other and with the content around them (a header's search field lines up with the list below it).
- **Content fits its box.** Nothing jitters, flickers or crops oddly at any size. Images and icons fill their space the way they're meant to.
- **Menus are simple vertical rows** of options, one row per choice.
- **Don't scale with the system.** Layout follows the app's own UI scale setting (Settings → Appearance), not the system's display size. At 100% the screen fits a 1032 × 581 dp box, the RP5's whole screen (`ui/Scale.kt`).
- **Other screen shapes add room, not change the layout.** Home, All apps, Gallery, Settings and the onboarding wizard keep to the box's shape, centered, with the background filling the rest (`Letterbox`). Deck mode fills the whole screen and gets more or fewer cells instead.

## Grids

Grids have the same gap between cells in both directions, and perfectly square cells.
