package dev.ryly.deck.data

import dev.ryly.deck.data.WidgetType.*

// What Add widget offers, and how: widgets come in groups of related ones (Playback, OBS…) under
// each source (Basics, this deck, Home Assistant, each desktop, Web).

/** Related widgets shown together in Add widget, with one short line saying what they're for. */
data class WidgetGroup(val name: String, val description: String, val types: List<WidgetType>)

object WidgetCatalog {
    /** Self-contained widgets: no integration behind them. */
    val basics = WidgetGroup("Basics", "Need no device or service", listOf(CLOCK, TEXT, ICON, PICTURE))

    val device = listOf(
        WidgetGroup("Quick settings", "Adjust this deck", listOf(BRIGHTNESS, VOLUME, WIFI, BLUETOOTH, DND, TAP_SOUND)),
        WidgetGroup("Playback", "Control playing media", listOf(MEDIA, PLAY_PAUSE, MEDIA_PREV, MEDIA_NEXT, MEDIA_SCRUBBER)),
        WidgetGroup("System", "Apps, power and battery", listOf(LAUNCHER, APP, SCREEN_OFF, POWER, BATTERY)),
    )

    val homeAssistant = listOf(
        WidgetGroup("Controls", "Control your devices", listOf(HA_BUTTON, HA_SLIDER, HA_CONTROL)),
        WidgetGroup("Sensors", "Show sensor readings", listOf(HA_METER, HA_VALUE)),
    )

    /** Web widgets: their URLs are set up in a desktop's editor, so the description sends you there. */
    val web = WidgetGroup("Web", "Set up from a desktop's editor", listOf(WEB_BUTTON, WEB_TOGGLE, WEB_SLIDER, WEB_PROGRESS, WEB_TEXT, WEB_DRAWING))

    val desktop = listOf(
        WidgetGroup("Audio", "Speaker and mic levels", listOf(PC_VOLUME, PC_MUTE, PC_MIC, PC_MIC_MUTE)),
        WidgetGroup("Playback", "Control playing media", listOf(PC_MEDIA, PC_PLAY_PAUSE, PC_PREV, PC_NEXT, PC_SCRUBBER)),
        WidgetGroup("Shortcuts", "Run commands and press keys", listOf(PC_KEYS, PC_COMMAND)),
        WidgetGroup("OBS", "Control OBS Studio", listOf(OBS_SCENE, OBS_SOURCE, OBS_VOLUME, OBS_STREAM, OBS_RECORD, OBS_VCAM, OBS_TIMER)),
        WidgetGroup("AI usage", "Limits from a CLIProxyAPI hub", listOf(AI_USAGE, AI_MULTI)),
    )
}

/** The name on a widget's preview in Add widget: the type's title, shortened where it wouldn't fit. */
val WidgetType.pickerName: String get() = when (this) {
    DND -> "DND"
    PLAY_PAUSE, PC_PLAY_PAUSE -> "Play"
    PC_MIC -> "Mic"
    OBS_VCAM -> "Virtual cam"
    AI_MULTI -> "Overview"
    else -> title
}

/**
 * The size a widget is previewed at in Add widget: its smallest, unless that doesn't show what it
 * is (a 1×1 clock or media widget).
 */
val WidgetType.previewSize: Pair<Int, Int> get() = when (this) {
    CLOCK, MEDIA, PC_MEDIA, TEXT, WEB_TEXT, OBS_TIMER, HA_METER, WEB_PROGRESS, AI_USAGE -> 2 to 1
    PICTURE, AI_MULTI -> 2 to 2
    HA_CONTROL -> 3 to 2
    HA_SLIDER, WEB_SLIDER -> 1 to 2
    else -> minW to minH
}
