# Motion

- **Bouncy springs only where overshoot is deliberate:** page dots, press feedback, a dropped widget settling. Everything else uses smooth, direct transitions. In code: `MaterialTheme.motionScheme.*SpatialSpec()` springs only for those, and `*EffectsSpec()` or `tween` for the rest.
- **No idle animation in Deck mode** outside edit mode. It's on screen all day on an OLED. Transitions in response to input or a state change are fine.
- **Fast and parallel.** Parts of one transition run together, never one after another (not a background fade, then the content sliding in). Motion ends smoothly, with no jump or snap at the end.
- **Continuous during gestures.** Anything a gesture changes (position, color, opacity) changes along with the finger, not in steps ([touch](../input/touch.md) rule 3).
- **Always at normal speed.** In-app motion ignores the system's animation scale.
- **Expected by default.** Changes animate. If you leave an animation out, say why.
