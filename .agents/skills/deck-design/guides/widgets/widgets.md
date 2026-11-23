# Widgets

- **Drawn once, in `shared/ui`.** Every widget's drawing lives in `shared/ui/.../Widgets.kt`, so the deck and the desktop editor show the same thing. Build new widgets from the existing primitives (buttons, toggles, sliders, progress, text) before inventing a new look.
- **Every widget has the same basic options:** a label (shown or hidden), an icon (default, another glyph, or none), a color, a tone and a shape where it applies. Don't leave a widget type without them.
- **Works at every size it allows.** Check the smallest and largest. Content scales and rearranges to fit (Media shows previous and next only when it's wide); nothing crops, overlaps or jitters while resizing.
- **Controls don't look like displays.** A slider must not be mistaken for a progress bar.
- **The user's styling wins** over what an endpoint or integration sends. Data (values, on/off, timers) comes from the source; looks (label, icon, color, tone) come from the user once they set them.
- **Deck mode is calm** ([motion](../style/motion.md)): no idle animation, and state changes only in response to something real.

## Edit mode

- **Moving does the obvious thing:** widgets in the way swap with the moved one, or the row nudges over, like a normal Android launcher. Never a seemingly random shuffle. The preview shows the result before the drop.
- **The inspector sits opposite the selected widget,** and hides while a widget is moved or resized, or the page changes.
- **Nothing is lost:** removed widgets, and widgets that no longer fit, go to Recently removed.
