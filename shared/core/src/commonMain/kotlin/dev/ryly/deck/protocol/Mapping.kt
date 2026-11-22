package dev.ryly.deck.protocol

import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.PALETTE_STYLES
import dev.ryly.deck.data.PageInfo
import dev.ryly.deck.data.SHAPE_COUNT
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType

/** Conversions between the deck's model and the wire protocol. */

fun Widget.toDto() = WidgetDto(id, type.name, page, x, y, w, h, label, color, shape, showLabel, opts)

/** Null if the type isn't known on this deck (a newer desktop). */
fun WidgetDto.toWidget(): Widget? {
    val t = runCatching { WidgetType.valueOf(type) }.getOrNull() ?: return null
    return Widget(id, t, page, x, y, w, h, label, color, shape.coerceIn(0, SHAPE_COUNT - 1), showLabel, opts)
}

fun Look.toDto() = LookDto(seed, style, theme.name, pureBlack)

fun LookDto.toLook() = Look(
    seed = seed,
    style = style.takeIf { it in PALETTE_STYLES } ?: "TonalSpot",
    theme = ThemeMode.entries.firstOrNull { it.name == theme } ?: ThemeMode.DARK,
    pureBlack = pureBlack,
)

fun DeckLayout.toDto() = LayoutDto(
    pages = pageInfo.map { PageDto(it.id, it.look?.toDto()) },
    cols = cols, rows = rows,
    widgets = widgets.map { it.toDto() },
    parked = parked.map { it.toDto() },
)

/** [uiScale] (Settings → Appearance) shrinks the deck's dp screen, so editors must know it. */

/** The deck's layout from a snapshot. Widgets of types this side doesn't know are left out. */
fun LayoutDto.toLayout() = DeckLayout(
    pageInfo = pages.map { PageInfo(it.id, it.look?.toLook()) },
    cols = cols, rows = rows,
    widgets = widgets.mapNotNull { it.toWidget() },
    parked = parked.mapNotNull { it.toWidget() },
)
