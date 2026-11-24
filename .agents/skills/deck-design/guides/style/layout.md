# Layout

- **Exact spacing.** Gaps are even, dividers are centered between what they divide, and icon parts have room around them. Check spacing on a screenshot, pixel by pixel; it's the thing most often gotten wrong.
- **Align to the content.** Items line up with each other and with the content around them (a header's search field lines up with the list below it).
- **Content fits its box.** Nothing jitters, flickers or crops oddly at any size. Images and icons fill their space the way they're meant to.
- **Menus are simple vertical rows** of options, one row per choice.
- **Don't scale with the system.** Layout follows the app's own UI scale setting (Settings → Appearance), not the system's display size. At 100% the screen fits a 1032 × 581 dp box, the RP5's whole screen (`ui/Scale.kt`).
- **Screen margins don't zoom.** A margin at a screen's edge is the same size on screen at any UI scale; only the content between the margins zooms. Don't cap a screen's content at a width in dp: at a smaller scale that leaves an empty strip that isn't a margin. Use `LocalEdge.current.h()` and `.v()` (`ui/Scale.kt`) for edge margins.
- **Other screen shapes add room, not change the layout.** On a screen that isn't the box's shape, Home, All apps, Gallery, Settings and the wizard add the extra room to their edge margins (`Edge`), so their content stays inside the box. Backgrounds and anything that scrolls (Recents, grids, lists) still run to the screen's edges. Deck mode fills the whole screen and gets more or fewer cells instead.
- **UI scale has a limit per screen:** up to where the screen is still 820 × 460 dp (125% on the RP5), so Home, Settings and the wizard always fit (`UiScale.range`).

## Grids

Grids have the same gap between cells in both directions, and perfectly square cells.
