# Live state

For widgets that show or change something outside the deck: desktop audio and shortcuts, OBS, Home Assistant, web widgets, media.

## Changing something

- **Optimistic.** A press or drag shows its result immediately. Don't wait for the other side to confirm.
- **Only revert if nothing confirms.** If no confirmation arrives within about 3 s, go back to the reported state. Don't flip back and forth while waiting (a play/pause icon that changes, changes back, then changes again).
- **Never fight the user.** While a slider is held, and briefly after release, the value shown is the one the user set. Ignore stale values reported in between: some devices (Cync lights) keep reporting the values they passed through for seconds.
- **Don't flood slow devices.** Send one command at a time, with the latest value winning. If a target can't keep up with a live drag, send only on release (a media scrubber seeks only on release).
- **A failed action flashes the widget once,** in the theme's error color. A successful action must never flash as an error, so wait for a real failure (an error answer or a timeout), not just a slow reply.

## Offline and unavailable

- When its source is offline (desktop not connected, OBS not running, Home Assistant unreachable, endpoint down, entity unavailable), the widget **dims** and ignores taps.
- **It keeps its identity:** its icon and its real name ("Claude 5h"), not zeros, blanks or a generic error.
- **Old values stay, dimmed,** rather than disappearing. A value that's too old to trust (AI usage after 10 minutes) dims too.
- **It recovers on its own** when the source comes back, with no tap needed.

## Time

- Durations and timers tick on the deck's own clock from a start or end time, so nothing has to be sent every second.
- Nothing animates on its own in Deck mode ([motion](../style/motion.md)): a timer's text changing once a second is fine, but a spinner or pulse while waiting is not.
