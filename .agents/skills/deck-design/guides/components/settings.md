# Settings

<!-- How settings are organized: settings tabs, rows, grouping, defaults, options that only show when they apply, live preview. -->


There are two types of settings that are somewhat similar: full screen Settings Pages and narrow popups or inspectors.

## Organization & Layout

Settings should always be a simple vertical list of uniform rows.

Settings pages should be sectioned into titled groups.

Order settings in a sensible way, common or shared items at the top. Put advanced and rare settings towards the bottom.

Put settings that may affect other settings above those settings.

Only show settings that actually have an effect. For example if the "Show icon" toggle is off then don't show the icon picker button. Unavailable settings should still be grayed out.

## Control structure

On the left side show setting name, on the right side inline show the selected setting value. Never show all possible settings this makes the UI too dense and scary.

For example a theme setting that has three values "Light", "Dark", "Auto":
- In settings list: "Theme: Dark"
- When editing show an popup list with the options. If options are unclear then put a [description](descriptions) under each one.


## Descriptions

Only give descriptions for settings that absolutely need them such as when they are complex or. Most settings should not have description. Keep descriptions short (never more than 2 sentences, ideally 1).
