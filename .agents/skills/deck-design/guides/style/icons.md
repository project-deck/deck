# Icons

- **Material Symbols, rounded and filled,** from the generated glyph set. To add one, add its name to `scripts/glyphs.txt` and run `./deck glyphs path/to/icons.json` (from the `@iconify-json/material-symbols` package). Use them with `Ico(Res.drawable.ic_x)`. Don't add other icon styles.
- **Icons show state** when they can: Wi-Fi shows signal strength, volume shows muted, low or high, a muted input shows a muted icon.
- **Default to an icon that fits the source** (the provider's logo for AI usage, the app's icon for an app). When a widget uses its default icon, make that obvious (the inspector's icon row shows "Default").
