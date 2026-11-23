# Process

## Planning

- **Big features:** ask questions first, look at how similar products handle it (Stream Deck, other launchers), workshop and agree on a plan, then build it in phases. Don't build everything at once.
- **When asked to investigate or list things, don't change anything.**
- **Fix the cause, not the symptom.** If a fix needs padding, delays or special cases, find out why first.
- **If you leave something out** (an animation, an edge case), say what and why.
- **Check `git status` before you start and before you finish.** Other agents often work in the same tree. Don't revert or overwrite changes you didn't make.

## Testing

- **Try things while you develop.** Running, installing and experimenting on the deck to see how something behaves, or to reproduce a bug, is part of the work.
- **No final test pass unless asked.** Only test the finished change end to end when the user asks for it, or asks you to take over or work autonomously. Never for small changes. Otherwise, stop once it builds.
- **When you do test,** reproduce the exact condition described (for example "only in edit mode"), and make sure the installed build is the new one.
- **Say what you tested.** Something that only compiled is "built, not tested", never "works".
