# Motion

- **Bouncy springs only where overshoot is deliberate:** page dots, press feedback, a dropped widget settling. Everything else uses smooth, direct transitions. In code: `MaterialTheme.motionScheme.*SpatialSpec()` springs only for those, and `*EffectsSpec()` or `tween` for the rest.
- **No idle animation in Deck mode** outside edit mode. It's on screen all day on an OLED. Transitions in response to input or a state change are fine.
- **Fast and parallel.** Parts of one transition run together, never one after another (not a background fade, then the content sliding in). Motion ends smoothly, with no jump or snap at the end.
- **Slow and smooth on big screens.** On a TV (DeckTV), anything that moves most of the screen (a scroll, a page or screen transition, a large panel) moves slowly and eases in and out: fast full-screen motion is jarring and disorienting on a 65-inch screen. A new move that starts mid-animation picks up from the current speed, never from a standstill, so holding a d-pad key glides instead of stuttering. Small things (a focus ring, a tile's focus scale, a button press) keep the normal speed.
- **Continuous during gestures.** Anything a gesture changes (position, color, opacity) changes along with the finger, not in steps ([touch](../input/touch.md) rule 3).
- **Always at normal speed.** In-app motion ignores the system's animation scale.
- **Expected by default.** Changes animate. If you leave an animation out, say why.
