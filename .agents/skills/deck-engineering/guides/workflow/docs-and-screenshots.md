# Docs and screenshots

When a change is done, update what it affects:

| Changed | Update |
|---|---|
| A rule the user gave you about design or how to work | The matching guide in `.agents/skills/` |
| Behavior, commands, settings or setup that people use | The page in `docs/` |
| How to build, test or debug something | The matching guide here |
| UI | Reference screenshots in `screenshots/` (see `screenshots/README.md`). Add new ones, with a list entry, for every new screen or popup |

- Guides are for agents: short rules. `docs/` is for people. Don't copy content between them; link to it instead.
- `README.md` stays short and for people.
- Don't write one-off details (dates tested, a single bug's history) into either. Say what wasn't tested in your reply instead.
- Only commit when asked.
