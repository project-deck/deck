package dev.ryly.deck.data

// What Add widget offers: templates grouped under each source (Basics, this deck, Home Assistant,
// each desktop, Web). Each template builds a concrete v2 Widget.

/** One addable widget entry shown in Add widget. */
data class WidgetTemplate(
    val id: String,
    /** Short title shown on the preview tile. */
    val name: String,
    /** Preview size (cells) in Add widget. */
    val previewW: Int,
    val previewH: Int,
    /** If true, adding this template opens an HA entity picker immediately (optionally auto-picking visual or creating a light panel). */
    val pickHaEntity: Boolean = false,
    /** Restricts the initial HA entity picker to a specific domain ("light", etc.), or null for any. */
    val haDomainFilter: String? = null,
    /** If true, picking an HA entity auto-picks the best Visual (slider/toggle/meter/value) for that entity. */
    val autoPickVisual: Boolean = false,
    /** Builds the concrete v2 [Widget] (bound to [desk] when remote). */
    val build: (id: Long, page: Int, desk: String?) -> Widget,
)

/** Related widget templates shown together in Add widget, with one short line saying what they're for. */
data class TemplateGroup(
    val name: String,
    val description: String,
    val templates: List<WidgetTemplate>,
)

private fun tpl(
    id: String,
    name: String,
    visual: Visual,
    previewW: Int? = null,
    previewH: Int? = null,
    color: String? = null,
    showLabel: Boolean? = null,
    pickHaEntity: Boolean = false,
    haDomainFilter: String? = null,
    autoPickVisual: Boolean = false,
) = WidgetTemplate(
    id = id,
    name = name,
    previewW = previewW ?: visual.defW.coerceAtMost(2),
    previewH = previewH ?: visual.defH.coerceAtMost(2),
    pickHaEntity = pickHaEntity,
    haDomainFilter = haDomainFilter,
    autoPickVisual = autoPickVisual,
    build = { wid, page, desk ->
        newWidget(
            visual = if (desk != null) visual.withDesktop(desk) else visual,
            id = wid,
            page = page,
            color = color,
            showLabel = showLabel,
        )
    },
)

object WidgetCatalog {
    /** Self-contained widgets and empty composite cards. */
    val basics = TemplateGroup(
        "Basics",
        "Need no device or service",
        listOf(
            tpl("clock", "Clock", Visual.Clock(), 2, 1),
            tpl("text", "Text", Visual.Text(), 2, 1),
            tpl("icon", "Icon", Visual.Icon, 1, 1),
            tpl("picture", "Picture", Visual.Picture(Source.Picture()), 2, 2),
            tpl("stack", "Stack", Visual.Stack(StackAxis.ROW), 3, 2, color = "primary"),
            tpl("stack.buttons", "Button pad", Visual.Stack(StackAxis.GRID), 2, 2, color = "primary"),
            tpl("stack.mixer", "Mixer", Visual.Stack(StackAxis.ROW), 3, 2, color = "primary"),
        ),
    )

    val device = listOf(
        TemplateGroup(
            "Quick settings",
            "Adjust this deck",
            listOf(
                tpl("deck.brightness", "Brightness", Visual.Slider(Source.Deck(DeckControl.BRIGHTNESS), style = SliderLook.TRACK), 1, 2),
                tpl("deck.volume", "Volume", Visual.Slider(Source.Deck(DeckControl.VOLUME), style = SliderLook.TRACK), 1, 2),
                tpl("deck.wifi", "Wi-Fi", Visual.Toggle(Source.Deck(DeckControl.WIFI)), 1, 1),
                tpl("deck.bluetooth", "Bluetooth", Visual.Toggle(Source.Deck(DeckControl.BLUETOOTH)), 1, 1),
                tpl("deck.dnd", "DND", Visual.Toggle(Source.Deck(DeckControl.DND)), 1, 1),
                tpl("deck.tap_sound", "Tap sounds", Visual.Toggle(Source.Deck(DeckControl.TAP_SOUND)), 1, 1),
            ),
        ),
        TemplateGroup(
            "Playback",
            "Control playing media",
            listOf(
                tpl("deck.media", "Media", Visual.Media(Source.Deck(DeckControl.MEDIA)), 2, 1),
                tpl("deck.play", "Play", Visual.Toggle(Source.Deck(DeckControl.MEDIA)), 1, 1),
                tpl("deck.prev", "Previous", Visual.Button(Source.Deck(DeckControl.MEDIA_PREV)), 1, 1),
                tpl("deck.next", "Skip", Visual.Button(Source.Deck(DeckControl.MEDIA_NEXT)), 1, 1),
                tpl("deck.scrubber", "Playback", Visual.Slider(Source.Deck(DeckControl.MEDIA), style = SliderLook.TRACK), 2, 1),
            ),
        ),
        TemplateGroup(
            "System",
            "Apps, power and battery",
            listOf(
                tpl("deck.home", "Home", Visual.Button(Source.Deck(DeckControl.LAUNCHER)), 1, 1),
                tpl("deck.app", "App", Visual.Button(Source.App()), 1, 1),
                tpl("deck.screen_off", "Screen off", Visual.Button(Source.Deck(DeckControl.SCREEN_OFF)), 1, 1),
                tpl("deck.power", "Power", Visual.Button(Source.Deck(DeckControl.POWER)), 1, 1),
                tpl("deck.battery", "Battery", Visual.Meter(Source.Deck(DeckControl.BATTERY), fillDir = FillDir.UP), 1, 1),
            ),
        ),
    )

    /**
     * Home Assistant: 3 crisp, entity-first entries (no redundant Slider/Button/Meter/Value
     * choices upfront because Entity auto-picks the best Visual and Display as switches anytime).
     */
    val homeAssistant = listOf(
        TemplateGroup(
            "Home Assistant",
            "Pick an entity, or start a panel or sensor card",
            listOf(
                tpl(
                    "ha.entity",
                    "Entity",
                    Visual.Toggle(Source.Ha()),
                    1,
                    1,
                    pickHaEntity = true,
                    autoPickVisual = true,
                ),
                tpl(
                    "ha.light_card",
                    "Light card",
                    Visual.Stack(StackAxis.ROW, listOf(StackItem.Slider("s:main", Source.Ha()))),
                    3,
                    2,
                    pickHaEntity = true,
                    haDomainFilter = "light",
                ),
                tpl(
                    "ha.sensors",
                    "Sensors",
                    Visual.Stack(StackAxis.COLUMN),
                    2,
                    2,
                    color = AUTO_COLOR,
                ),
            ),
        ),
    )

    val web = TemplateGroup(
        "Web",
        "Set up from a desktop's editor",
        listOf(
            tpl("web.button", "Button", Visual.Button(Source.Web()), 1, 1),
            tpl("web.toggle", "Toggle", Visual.Toggle(Source.Web()), 1, 1),
            tpl("web.slider", "Slider", Visual.Slider(Source.Web(), style = SliderLook.TRACK), 1, 2),
            tpl("web.meter", "Progress", Visual.Meter(Source.Web()), 2, 1),
            tpl("web.value", "Text", Visual.Value(Source.Web()), 2, 1),
            tpl("web.drawing", "Drawing", Visual.Drawing(Source.Web()), 2, 2),
        ),
    )

    val desktop = listOf(
        TemplateGroup(
            "Audio",
            "Speaker and mic levels",
            listOf(
                tpl("pc.volume", "Volume", Visual.Slider(Source.Desktop(what = DesktopControl.VOLUME), style = SliderLook.TRACK), 1, 2),
                tpl("pc.mute", "Mute", Visual.Toggle(Source.Desktop(what = DesktopControl.VOLUME)), 1, 1),
                tpl("pc.mic", "Mic", Visual.Slider(Source.Desktop(what = DesktopControl.MIC), style = SliderLook.TRACK), 1, 2),
                tpl("pc.mic_mute", "Mic mute", Visual.Toggle(Source.Desktop(what = DesktopControl.MIC)), 1, 1),
                tpl(
                    "pc.mixer",
                    "Mixer",
                    Visual.Stack(
                        axis = StackAxis.ROW,
                        items = listOf(
                            StackItem.Slider("s:vol", Source.Desktop(what = DesktopControl.VOLUME), style = SliderLook.TRACK, label = "Master"),
                            StackItem.Slider("s:mic", Source.Desktop(what = DesktopControl.MIC), style = SliderLook.TRACK, label = "Mic"),
                        ),
                    ),
                    2,
                    2,
                ),
            ),
        ),
        TemplateGroup(
            "Playback",
            "Control playing media",
            listOf(
                tpl("pc.media", "Media", Visual.Media(Source.Desktop(what = DesktopControl.MEDIA)), 2, 1),
                tpl("pc.play", "Play", Visual.Toggle(Source.Desktop(what = DesktopControl.MEDIA)), 1, 1),
                tpl("pc.prev", "Previous", Visual.Button(Source.Desktop(what = DesktopControl.MEDIA_PREV)), 1, 1),
                tpl("pc.next", "Skip", Visual.Button(Source.Desktop(what = DesktopControl.MEDIA_NEXT)), 1, 1),
                tpl("pc.scrubber", "Playback", Visual.Slider(Source.Desktop(what = DesktopControl.MEDIA), style = SliderLook.TRACK), 2, 1),
            ),
        ),
        TemplateGroup(
            "Shortcuts",
            "Run commands and press keys",
            listOf(
                tpl("pc.keys", "Keystroke", Visual.Button(Source.Desktop(what = DesktopControl.KEYS)), 1, 1),
                tpl("pc.command", "Command", Visual.Button(Source.Desktop(what = DesktopControl.COMMAND)), 1, 1),
            ),
        ),
        TemplateGroup(
            "OBS",
            "Control OBS Studio",
            listOf(
                tpl("obs.scene", "Scene", Visual.Toggle(Source.Obs(what = ObsControl.SCENE)), 1, 1),
                tpl("obs.source", "Source", Visual.Toggle(Source.Obs(what = ObsControl.SOURCE)), 1, 1),
                tpl("obs.mixer", "Mixer", Visual.Slider(Source.Obs(what = ObsControl.INPUT), style = SliderLook.TRACK), 1, 2),
                tpl("obs.stream", "Stream", Visual.Toggle(Source.Obs(what = ObsControl.STREAM)), 1, 1),
                tpl("obs.record", "Record", Visual.Toggle(Source.Obs(what = ObsControl.RECORD)), 1, 1),
                tpl("obs.vcam", "Virtual cam", Visual.Toggle(Source.Obs(what = ObsControl.VCAM)), 1, 1),
                tpl("obs.timer", "Duration", Visual.Value(Source.Obs(what = ObsControl.TIMER)), 2, 1),
            ),
        ),
        TemplateGroup(
            "AI usage",
            "Limits from a CLIProxyAPI hub",
            listOf(
                tpl("ai.limit", "Usage limit", Visual.Meter(Source.Ai()), 2, 1),
                tpl("ai.overview", "All limits", Visual.Stack(StackAxis.COLUMN), 2, 2, color = "primary"),
            ),
        ),
    )

    val allTemplates: List<WidgetTemplate> by lazy {
        basics.templates +
            device.flatMap { it.templates } +
            homeAssistant.flatMap { it.templates } +
            web.templates +
            desktop.flatMap { it.templates }
    }

    fun find(id: String): WidgetTemplate? = allTemplates.find { it.id == id }
}
