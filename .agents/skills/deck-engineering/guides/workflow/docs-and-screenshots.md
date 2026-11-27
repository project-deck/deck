# Docs and screenshots

When a change is done, update what it affects:

| Changed | Update |
|---|---|
| A rule the user gave you about design or how to work | The matching guide in `.agents/skills/` |
| How to build, test or debug something, or a trap you hit that the code doesn't show | The matching guide here |
| A new screen or idea people will call by name | One line in `AGENTS.md`'s Terms |
| UI | Reference screenshots in `screenshots/`, with the [screenshots](../../../screenshots/SKILL.md) steps. Add new ones for every new screen or popup |
| Behavior, commands, settings or setup that people use | Nothing in `docs/`: the user writes it. Mention in your reply what it should cover |

Anything else needs no guide change. In particular:

- **Guides and `AGENTS.md` aren't a feature list.** Don't add what a feature contains, its options, its kinds, or which file draws each part. The code and `screenshots/README.md` already say that, and a list goes stale with the next change. A file worth naming is an entry point, not every file.
- **Don't write one-off details** (dates tested, a single bug's history) into a guide or the docs. Write the rule the bug taught instead, and say what wasn't tested in your reply.
- **Don't edit `docs/` or `README.md`.** They're for people, and the user writes them. Guides are for agents: short rules. Don't copy content between them; link to it instead.
- Only commit when asked.
