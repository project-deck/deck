---
name: add-integration
description: Steps for adding a new integration (a service with its own widgets, like Home Assistant or OBS) to Deck. Use when connecting Deck to a new app, service or device.
---

# Add an integration

This is a big feature: ask questions and agree on a plan before building ([process](../deck-engineering/guides/workflow/process.md)). Read [integrations](../deck-design/guides/widgets/integrations.md) and [live-state](../deck-design/guides/widgets/live-state.md) first. Do every step in order; each ends with a check.

## 1. Decide where it runs

- **On the deck** when the deck can talk to the service directly over the network (Home Assistant). Client code goes in `app/.../web/` (see `HaClient.kt`). Its widgets are `web = true` plus a flag of their own (like `ha`).
- **Through a desktop** when it needs something on the PC (a local app, local files, a hub). Client code goes in `desktop/.../link/` (see `Obs.kt`, `AiUsage.kt`). Its widgets are `remote = true`, and state reaches the deck as a new protocol message (like `obs`, `ai`).

Done when you know where it runs, how it connects and signs in, and how it learns about changes (push or polling).

## 2. Model its state

Put the state the widgets need in `shared/core/.../protocol/` (like `Obs.kt`, `Ai.kt`), so both apps share it. Anything sent between the deck and a desktop is a new message type or optional field ([protocol](../deck-engineering/guides/code/protocol.md)).

Done when the state type exists in shared code, and older builds would simply ignore the new messages.

## 3. Connect

Write the client. It reconnects on its own, retries with backoff, marks its widgets offline when it can't reach the service, and never blocks the UI. Credentials go in the deck's secret store, or the desktop's `config.json`, and are never sent to the other side ([safety](../deck-engineering/guides/workflow/safety.md)).

Done when the client survives the service restarting, and its widgets dim while it's gone.

## 4. Add its widget types

Follow [add-widget](../add-widget/SKILL.md) for each type: a few basic types, then a picker for the specific thing (an entity, a scene, a limit). Give it its own section in both apps' Add widget (`app/.../ui/Panels.kt`, `desktop/.../ui/Panels.kt`).

Done when every type works through add-widget's checks.

## 5. Set it up

Add it to Settings → Integrations on the deck (`IntegrationsSection` in `SettingsScreen.kt`) and to the desktop's settings if it runs there. Setup is a short wizard (`WizardSteps`) that finds what it can by itself. Also link to it from its section in Add widget. Support more than one instance where that makes sense.

Done when someone can go from nothing to a working widget without typing anything that could have been found automatically.

## 6. Build, document, screenshot

- Build both apps: `./gradlew :app:assembleDev :desktop:compileKotlin`.
- Add a section to `docs/integrations.md`: what it needs, how to set it up, its widgets.
- Add screenshots of its setup and its Add widget section ([screenshots](../screenshots/SKILL.md)).
- Add testing notes to [integrations testing](../deck-engineering/guides/testing/integrations.md) if it touches real devices or accounts.

Done when both builds pass, and the docs cover setup and every widget type.
