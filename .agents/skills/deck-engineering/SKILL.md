---
name: deck-engineering
description: |
  How to work on Deck: planning, safety on the user's live devices, testing on the deck, the TV and desktop, architecture, protocol, and Compose pitfalls. Read FIRST before planning a feature, touching the device or desktop session, testing, or changing shared code, the protocol, or settings storage.
---

# Deck engineering

Small guides, one topic each. Read the ones that match the task. When the user gives a new rule about how to work, add it to the matching guide.

## Workflow

| Guide | Read when |
|---|---|
| [safety](guides/workflow/safety.md) | Before touching the deck, the desktop session, OBS, Home Assistant, root or charging. Always |
| [process](guides/workflow/process.md) | Starting a task, and deciding whether to test |
| [docs-and-screenshots](guides/workflow/docs-and-screenshots.md) | Finishing a change to behavior, commands or UI |

## Testing

| Guide | Read when |
|---|---|
| [deck-device](guides/testing/deck-device.md) | Installing or testing on the deck |
| [tv-device](guides/testing/tv-device.md) | Installing or testing DeckTV on the TV |
| [desktop](guides/testing/desktop.md) | Testing the desktop app |
| [integrations](guides/testing/integrations.md) | Testing web widgets, plugins, Home Assistant, OBS |
| [performance](guides/testing/performance.md) | Animation smoothness, frame drops, slow screens |

## Code

| Guide | Read when |
|---|---|
| [architecture](guides/code/architecture.md) | Deciding where code goes |
| [protocol](guides/code/protocol.md) | Changing deck and desktop messages |
| [state-and-settings](guides/code/state-and-settings.md) | Adding state or a persisted setting |
| [compose-pitfalls](guides/code/compose-pitfalls.md) | Gestures, previews, view model state, colors |
