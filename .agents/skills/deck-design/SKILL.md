---
name: deck-design
description: |
  Design rules for Deck's UI on the deck and the desktop app. Read FIRST before adding or changing any screen, setting, popup, widget, icon, animation, text, or gamepad/touch behavior.
  Skip for build scripts, protocol-only changes, and device or firmware work.
---

# Deck design

Small guides, one topic each. Read the ones that match the task before writing code, and check the result against them before you call it done. When they disagree with the code, they win. When the user gives a new design rule, add it to the matching guide.

## Foundations

| Guide | Read when |
|---|---|
| [principles](guides/foundations/principles.md) | Any UI change |
| [copy](guides/foundations/copy.md) | Adding or changing any text |
| [color-and-shape](guides/foundations/color-and-shape.md) | Picking colors, surfaces, shapes, states |
| [spacing-and-layout](guides/foundations/spacing-and-layout.md) | Positioning, sizing, alignment, hit areas |
| [icons](guides/foundations/icons.md) | Adding or choosing icons |
| [motion](guides/foundations/motion.md) | Any animation or transition |

## Input

| Guide | Read when |
|---|---|
| [gamepad-focus](guides/input/gamepad-focus.md) | Anything focusable, any overlay, anything that hides or swaps content |
| [touch-and-gestures](guides/input/touch-and-gestures.md) | Taps, long press, drag, resize, swipe |

## Components

| Guide | Read when |
|---|---|
| [settings](guides/components/settings.md) | Adding or changing a setting |
| [menus-and-tabs](guides/components/menus-and-tabs.md) | Menus, tabs, lists of actions |
| [pickers](guides/components/pickers.md) | Choosing from more than a few options |
| [popups](guides/components/popups.md) | Dialogs, sheets, confirmations |
| [text-entry](guides/components/text-entry.md) | Names, URLs, any typing |
| [sliders](guides/components/sliders.md) | Sliders and continuous values |
| [empty-and-offline](guides/components/empty-and-offline.md) | Empty screens, disconnected PCs or services |

## Widgets

| Guide | Read when |
|---|---|
| [widget-design](guides/widgets/widget-design.md) | Adding a widget kind or changing how one looks |
| [live-controls](guides/widgets/live-controls.md) | Widgets that control something and show its state |
| [integrations](guides/widgets/integrations.md) | Adding an integration (Home Assistant, OBS, ...) or its setup |

## Desktop

| Guide | Read when |
|---|---|
| [desktop-app](guides/desktop/desktop-app.md) | Desktop-only screens, tray, the remote editor |
