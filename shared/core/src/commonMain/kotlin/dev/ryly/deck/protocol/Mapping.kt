package dev.ryly.deck.protocol

import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.LOOK_STYLES
import dev.ryly.deck.data.PageInfo
import dev.ryly.deck.data.ThemeMode

/** Conversions between the deck's v2 model and the wire protocol. */

fun Look.toDto() = LookDto(seed, style, theme.name, pureBlack)

fun LookDto.toLook() = Look(
    seed = seed,
    style = style.takeIf { it in LOOK_STYLES } ?: "TonalSpot",
    theme = ThemeMode.entries.firstOrNull { it.name == theme } ?: ThemeMode.DARK,
    pureBlack = pureBlack,
)

fun DeckLayout.toDto() = LayoutDto(
    version = PROTOCOL_VERSION,
    pages = pageInfo.map { PageDto(it.id, it.look?.toDto()) },
    cols = cols,
    rows = rows,
    widgets = widgets,
    parked = parked,
)

fun LayoutDto.toLayout() = DeckLayout(
    pageInfo = pages.map { PageInfo(it.id, it.look?.toLook()) },
    cols = cols,
    rows = rows,
    widgets = widgets,
    parked = parked,
)
