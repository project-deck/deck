# Docs and screenshots

When a change is done, update what it affects:

| Changed | Update |
|---|---|
| A rule the user gave you about design or how to work | The matching guide in `.agents/skills/` |
| Behavior, commands, settings or setup that people use | Nothing in `docs/`: the user writes it. Mention in your reply what it should cover |
| How to build, test or debug something | The matching guide here |
| UI | Reference screenshots in `screenshots/`, with the [screenshots](../../../screenshots/SKILL.md) steps. Add new ones for every new screen or popup |

- **Don't edit `docs/` or `README.md`.** They're for people, and the user writes them.
- Guides are for agents: short rules. `docs/` is for people. Don't copy content between them; link to it instead.
- `README.md` stays short and for people. Write `docs/` and the README in plain prose; the [unslop](../../../unslop/SKILL.md) patterns are a good check.
- Don't write one-off details (dates tested, a single bug's history) into either. Say what wasn't tested in your reply instead.
- Only commit when asked.
