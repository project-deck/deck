# Color and shape

## Color

- **Theme colors only.** Take every color from `MaterialTheme.colorScheme` or `widgetColors()`. Never hardcode one: no red for warnings or confirmations, no colored edge glows. A confirmation uses the theme's colors.
- **Dark and pure black.** Surfaces are near-black for the OLED, and a fresh install starts pure black.
- **Every color has a bright and a dim version** (`AccentColors`: `fill`/`onFill` and `container`/`onContainer`). A color must look like what it is in both: a dim yellow still reads as yellow, not white.
- **Show state with brightness.** On, current or active is bright; off or inactive is dim. For example, an OBS scene widget is bright while it's the current scene.
- **Selected states are unmistakable,** and different options look different from each other.
- **Faint overlays** use `color.copy(alpha = …)`, not `lerp` from black, which stays black ([compose-pitfalls](../../../deck-engineering/guides/code/compose-pitfalls.md)).
- **Pages have their own colors.** Anything drawn over Deck mode (toolbars, page dots, the inspector) follows the current page's colors, and blends between pages while swiping.

## Widget colors

A widget's color is a Material You role (`primary`, `secondary`, `tertiary`, `neutral`, `error`), white, or a preset seed color. Its **tone** decides how it's drawn:

| Tone | Looks |
|---|---|
| Dim (default) | Colored content on a dim container |
| Bright | Dark content on a bright fill |
| Flat | Colored content with no background |

Use the same colors for the same meaning everywhere: if two widgets show related values, they use the same color, and a graph's fill is as vivid as a slider's.

## Shape

- **Reuse the existing shapes.** Widgets choose from `widgetShape()`: two rounded rectangles plus four Material expressive polygons. Everything else (tiles, cards, buttons, badges) uses rounded squares, pills, or those same expressive polygons (a cookie behind an icon is fine). Don't make up new shapes.
- **A focus ring takes the shape it surrounds.** A cookie gets a cookie-shaped ring, not a rounded square drawn around it.
- **Corners match what they contain:** an inner element's radius is the outer radius minus the padding between them. Focus rings follow the same rule outwards ([gamepad](../input/gamepad.md)).
