---
name: deck-design
description: |
  Design rules for Deck's UI on the deck and the desktop app. Read FIRST before adding or changing any screen, setting, popup, widget, icon, animation, text, or gamepad/touch behavior.
  Skip for build scripts, protocol-only changes, and device or firmware work.
---

# Deck design

Small guides. Before writing UI code, read `principles` and every guide that matches the task, and check the result against them before you call it done. When a guide disagrees with the code, the guide wins.

## Where a rule lives

Each rule lives in exactly one guide, so guides never repeat each other:

- **`input/` and `style/`** hold rules that apply across the app: how gamepad and touch work, and how text, color, layout, icons and motion look.
- **`components/` and `widgets/`** hold only what's specific to that thing. They link to the general rules instead of restating them.

When the user gives a new design rule, add it to the most specific guide it fits. If it applies to two or more components, it goes in `input/` or `style/`.

## Guides

| Guide | Read when |
|---|---|
| [principles](guides/principles.md) | Always |
| **Input** | |
| [gamepad](guides/input/gamepad.md) | Anything focusable or navigable, any new screen or popup, anything that hides or swaps content |
| [touch](guides/input/touch.md) | Taps, long press, drag, swipe |
| **Style** | |
| [copy](guides/style/copy.md) | Adding or changing any text |
| [color-and-shape](guides/style/color-and-shape.md) | Colors, surfaces, shapes, selected and disabled states |
| [layout](guides/style/layout.md) | Spacing, sizing, alignment, grids, hit areas |
| [icons](guides/style/icons.md) | Adding or choosing icons |
| [motion](guides/style/motion.md) | Any animation or transition |
| **Components** | |
| [controls](guides/components/controls.md) | Buttons, switches, choices, sliders, steppers |
| [text-fields](guides/components/text-fields.md) | Any typing |
| [popups](guides/components/popups.md) | Popups, pickers, confirmations |
| [settings](guides/components/settings.md) | Adding, moving or grouping a setting |
| **Widgets** | |
| [widgets](guides/widgets/widgets.md) | Adding a widget type, changing how one looks, edit mode |
| [live-state](guides/widgets/live-state.md) | Widgets that show or change something outside the deck |
| [integrations](guides/widgets/integrations.md) | Adding an integration or its setup |
| **Desktop** | |
| [desktop](guides/desktop.md) | Desktop-only screens, the tray, the editor |
