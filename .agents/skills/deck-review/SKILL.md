---
name: deck-review
description: Review a change against Deck's design and engineering guides, citing the rule each problem breaks. Use when the user asks to review a diff, commit, branch or files in this repo.
---

# Deck review

Check a change against the guides, rule by rule, and report what breaks them. Don't edit anything unless the user asks you to fix the findings.

## 1. Find the change

Use what the user named: a commit, a range, a branch, or files. Otherwise review uncommitted work: `git diff HEAD` plus new files from `git status`. Review only what the change adds or alters. Mention an old problem only if the change makes it worse.

Done when you have the full list of changed files and hunks.

## 2. Pick the guides

Read each matching guide in full, along with `AGENTS.md`'s Terms:

| Changed | Guides |
|---|---|
| Any UI (`ui/` in any module, `shared/ui/`) | deck-design `principles`, both `input/` guides, all `style/` guides, plus the matching `components/` and `widgets/` guides |
| UI text | `style/copy` and the Terms |
| Widgets (`Model.kt` `WidgetType`, `Widgets.kt`, the inspectors) | `widgets/` guides and the [add-widget](../add-widget/SKILL.md) steps |
| Settings (`Settings.kt`, `SettingsScreen.kt`) | `components/settings` and the [add-setting](../add-setting/SKILL.md) steps |
| Desktop UI | deck-design `desktop` |
| Protocol, `Mapping.kt`, link code | deck-engineering `protocol` and `safety` |
| State, stores, view models | deck-engineering `state-and-settings` and `compose-pitfalls` |
| Root, pairing, secrets, scripts that touch the device | deck-engineering `safety` |

Done when every changed file is covered by at least one guide you've read.

## 3. Check every rule

Go through each hunk against every rule in the guides you picked. Then always check these, the problems that keep coming back:

- **Focus:** anything that closes, hides or swaps content moves focus somewhere first. New overlays have a `FocusLayer`. B goes back one level.
- **Colors:** no hardcoded colors (`Color(0x...)`, red for warnings).
- **Text:** no new subtitles, flavor text or needless descriptions. Terms match `AGENTS.md`.
- **Motion:** no idle animation in Deck mode. Springs only where overshoot is deliberate.
- **Shared code:** nothing both apps draw or compute is written twice. A deck-side widget change has matching changes in the desktop's preview, Add widget and inspector.
- **Storage and protocol:** a new setting is in both `SettingsStore.load` and `save`. Protocol changes are compatible.
- **Docs and screenshots** are updated as [docs-and-screenshots](../deck-engineering/guides/workflow/docs-and-screenshots.md) asks.

Before reporting a finding, read the code around it to confirm it. Drop anything you can't point to in the code, and anything only a matter of taste that no guide covers.

Done when every rule in every picked guide has been checked against every hunk.

## 4. Report

List findings with the most serious first. For each:

```
path/to/File.kt:123 — guide › rule
What's wrong, in one or two sentences, and the fix.
```

Cite the rule by its guide and its name: the numbered heading (`gamepad › 4. Never lose focus`) or the bold lead-in (`color-and-shape › Theme colors only`). End with the guides you checked that turned up nothing. If there are no findings, say so in one line.
