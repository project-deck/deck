package dev.ryly.deck.data

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.core.content.edit
import dev.ryly.deck.R
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

enum class Kind { SLIDER, BUTTON, TOGGLE, DISPLAY, MEDIA, LABEL }

private const val ANY = 99

enum class WidgetType(
    @param:DrawableRes val icon: Int,
    val title: String,
    val kind: Kind,
    val minW: Int, val minH: Int,
    val maxW: Int, val maxH: Int,
    val defW: Int, val defH: Int,
) {
    BRIGHTNESS(R.drawable.ic_brightness_high, "Brightness", Kind.SLIDER, 1, 2, 2, ANY, 1, 3),
    VOLUME(R.drawable.ic_volume_up, "Volume", Kind.SLIDER, 1, 2, 2, ANY, 1, 3),
    SCREEN_OFF(R.drawable.ic_bedtime, "Screen off", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    LAUNCHER(R.drawable.ic_home, "Home", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    POWER(R.drawable.ic_power_settings_new, "Power", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    APP(R.drawable.ic_apps, "App", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    MEDIA(R.drawable.ic_play_arrow, "Media", Kind.MEDIA, 1, 1, ANY, ANY, 2, 1),
    CLOCK(R.drawable.ic_schedule, "Clock", Kind.DISPLAY, 1, 1, ANY, ANY, 2, 1),
    BATTERY(R.drawable.ic_battery_full, "Battery", Kind.DISPLAY, 1, 1, ANY, ANY, 1, 1),
    WIFI(R.drawable.ic_wifi, "Wi-Fi", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    BLUETOOTH(R.drawable.ic_bluetooth, "Bluetooth", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    DND(R.drawable.ic_do_not_disturb_on, "Do not disturb", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    /** The deck's own tap sounds (Settings.tapSounds), e.g. off while streaming. */
    TAP_SOUND(R.drawable.ic_touch_app, "Tap sounds", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    /** Icon (optional) and text in one line, e.g. a page title. */
    TEXT(R.drawable.ic_g_title, "Text", Kind.LABEL, 1, 1, ANY, ANY, 3, 1),
    /** A big icon with optional text underneath. */
    ICON(R.drawable.ic_g_emoji_symbols, "Icon", Kind.LABEL, 1, 1, ANY, ANY, 1, 1),
    ;

    val isSlider get() = kind == Kind.SLIDER
    val hasShape get() = kind == Kind.BUTTON || kind == Kind.TOGGLE
    val hasLabel get() = kind == Kind.BUTTON || kind == Kind.TOGGLE || this == BATTERY || this == ICON

    /** Widgets with an icon that can be hidden or swapped for another glyph. */
    val hasIcon get() = kind == Kind.BUTTON || kind == Kind.TOGGLE || kind == Kind.SLIDER || kind == Kind.LABEL || this == BATTERY

    /**
     * Single-color widgets offer a bright (dark on light), dim (light on dark) or flat (colored
     * content, no background) variant of each color.
     */
    val toned get() = kind == Kind.BUTTON || kind == Kind.LABEL || this == CLOCK

    /** Which device the widget acts on. Only this one for now; remote PCs come later. */
    val source: String get() = LOCAL_SOURCE
}

const val LOCAL_SOURCE = "This device"

/** Shapes offered for button widgets (index into ui.widgetShape). */
const val SHAPE_COUNT = 6

/** Material You roles a widget can use, plus plain white; anything else is a "#RRGGBB" preset seed. */
val ROLE_COLORS = listOf("primary", "secondary", "tertiary", "neutral", "white", "error")

/** Toned widgets' variants, stored in opts["tone"] (dim is the default, stored as no value). */
enum class Tone(val key: String?) {
    BRIGHT("bright"), DIM(null), FLAT("flat");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DIM
    }
}

/** Recently removed widgets are forgotten after this long. */
const val PARKED_TTL_MS = 24L * 60 * 60 * 1000

data class Widget(
    val id: Long,
    val type: WidgetType,
    val page: Int,
    val x: Int, val y: Int,
    val w: Int, val h: Int,
    val label: String = "",
    val color: String = "primary",
    val shape: Int = 0,
    val showLabel: Boolean = false,
    val opts: Map<String, String> = emptyMap(),
) {
    fun overlaps(o: Widget) =
        page == o.page && x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h

    val displayLabel: String get() = label.ifBlank { type.title }

    /** Toned widgets only: bright fill with dark content, dim container with light content, or flat. */
    val tone: Tone get() = Tone.of(opts["tone"])

    /** Toggles only: shape while on (defaults to the off [shape]). */
    val shapeOn: Int get() = opts["shapeOn"]?.toIntOrNull()?.coerceIn(0, SHAPE_COUNT - 1) ?: shape

    private val iconOptIn get() = type == WidgetType.BATTERY || type == WidgetType.TEXT

    /** Icon visibility. Battery's and Text's icons are opt-in ("icon" = "1"); everyone else's is opt-out ("icon" = "0"). */
    val showIcon: Boolean get() = if (iconOptIn) opts["icon"] == "1" else opts["icon"] != "0"
    fun withShowIcon(on: Boolean) = withOpt(
        "icon",
        when {
            iconOptIn -> if (on) "1" else null
            on -> null
            else -> "0"
        },
    )

    /** Custom glyph replacing the default icon, or null. */
    val glyph: Int? get() = opts["glyph"]?.let { GLYPHS[it] }

    /** The custom glyph if one is set, otherwise [default]. */
    fun iconOr(default: Int): Int = glyph ?: default

    /** Sliders: show the value all the time, not just while touched. */
    val alwaysShowValue: Boolean get() = opts["value"] == "1"

    /** Sliders: show the raw value (backlight level, volume step) instead of a percentage. */
    val absoluteValue: Boolean get() = opts["fmt"] == "abs"

    fun opt(key: String) = opts[key]
    fun withOpt(key: String, value: String?) = copy(opts = if (value == null) opts - key else opts + (key to value))
}

/** Per-page settings. [id] keeps a page's identity when pages move; [look] null = inherit the Home colors. */
data class PageInfo(val id: Long = newPageId(), val look: Look? = null)

private var lastPageId = 0L

/** Unique, increasing page ids (time based, so they stay unique across restarts). */
fun newPageId(): Long {
    lastPageId = maxOf(lastPageId + 1, System.currentTimeMillis())
    return lastPageId
}

/** The result of dropping a widget somewhere: the new layout and any widgets it had to set aside. */
data class Plan(val layout: DeckLayout, val parked: List<Widget>)

/**
 * The deck: its pages, grid size and widgets. [parked] holds widgets that were removed or set
 * aside to make room for another ("Recently removed"); they wait at the top of the Add widget
 * panel with their settings intact. [parkedAt] is when each was parked, so they can expire.
 */
data class DeckLayout(
    val pageInfo: List<PageInfo>,
    val cols: Int,
    val rows: Int,
    val widgets: List<Widget>,
    val parked: List<Widget> = emptyList(),
    val parkedAt: Map<Long, Long> = emptyMap(),
) {
    val pages: Int get() = pageInfo.size

    fun maxW(t: WidgetType) = min(t.maxW, cols)
    fun maxH(t: WidgetType) = min(t.maxH, rows)

    fun onPage(page: Int) = widgets.filter { it.page == page }

    /** True if [c] is inside the grid, respects its type limits, and overlaps nothing else. */
    fun fits(c: Widget): Boolean =
        c.inGrid() && c.sizeOk() && widgets.none { it.id != c.id && it.overlaps(c) }

    fun firstFree(page: Int, w: Int, h: Int, probe: Widget): Pair<Int, Int>? {
        for (y in 0..rows - h) for (x in 0..cols - w) {
            if (fits(probe.copy(page = page, x = x, y = y, w = w, h = h))) return x to y
        }
        return null
    }

    fun replace(w: Widget) = copy(widgets = widgets.map { if (it.id == w.id) w else it })

    /** Takes [list] off the deck and puts them first in Recently removed. */
    fun park(list: List<Widget>, now: Long = System.currentTimeMillis()): DeckLayout {
        if (list.isEmpty()) return this
        val ids = list.map { it.id }.toSet()
        return copy(
            widgets = widgets.filter { it.id !in ids },
            parked = list + parked.filter { it.id !in ids },
            parkedAt = parkedAt + list.associate { it.id to now },
        )
    }

    /** Takes [id] off the Recently removed list. */
    fun unpark(id: Long) = copy(parked = parked.filter { it.id != id }, parkedAt = parkedAt - id)

    /** Drops Recently removed widgets older than [PARKED_TTL_MS]. */
    fun pruned(now: Long = System.currentTimeMillis()): DeckLayout {
        val keep = parked.filter { now - (parkedAt[it.id] ?: now) < PARKED_TTL_MS }
        return if (keep.size == parked.size) this else copy(parked = keep, parkedAt = parkedAt.filterKeys { id -> keep.any { it.id == id } })
    }

    private fun Widget.inGrid() = page in 0 until pages && x >= 0 && y >= 0 && x + this.w <= cols && y + h <= rows
    private fun Widget.sizeOk() = this.w in type.minW..maxW(type) && h in type.minH..maxH(type)

    /** [placed] in the original order (new ones last), with [moved] taken off the parked list. */
    private fun rebuilt(placed: List<Widget>, moved: Widget, newlyParked: List<Widget> = emptyList()): DeckLayout {
        val byId = placed.associateBy { it.id }
        return copy(widgets = widgets.map { byId[it.id] ?: it } + placed.filter { p -> widgets.none { it.id == p.id } })
            .unpark(moved.id)
            .park(newlyParked)
    }

    /**
     * Puts [moved] at its new geometry (or adds it, if it's new or parked) and makes room for it,
     * trying in order: push the widgets it covers to the nearest free cells, swap them into the
     * spot [moved] came from, shrink widgets, and finally park whatever still doesn't fit.
     * Null only if [moved] itself can't be on the grid there.
     */
    fun place(moved: Widget): Plan? {
        if (!moved.inGrid() || !moved.sizeOk()) return null
        push(moved)?.let { return Plan(it, emptyList()) }
        swap(moved)?.let { return Plan(it, emptyList()) }
        return squeeze(moved)
    }

    /** Pushes covered widgets to the nearest free cells on their page, at full size. */
    private fun push(moved: Widget): DeckLayout? {
        val others = widgets.filter { it.id != moved.id }
        val (hit, keep) = others.partition { it.overlaps(moved) }
        val placed = (keep + moved).toMutableList()
        // Closest to where the moved widget came from first, so swaps feel natural.
        val ref = widgets.find { it.id == moved.id } ?: moved
        for (o in hit.sortedBy { dist2(it.x - ref.x, it.y - ref.y) }) {
            placed += spot(o, placed, shrink = false) ?: return null
        }
        return rebuilt(placed, moved)
    }

    /** Moves the covered widgets, as a group, into the spot [moved] left. */
    private fun swap(moved: Widget): DeckLayout? {
        val origin = widgets.find { it.id == moved.id } ?: return null
        val (hit, keep) = widgets.filter { it.id != moved.id }.partition { it.overlaps(moved) }
        if (hit.isEmpty()) return null
        val dx = origin.x - moved.x
        val dy = origin.y - moved.y
        val candidates = buildList {
            // Same relative arrangement, shifted into the old spot.
            add(hit.map { it.copy(page = origin.page, x = it.x + dx, y = it.y + dy) })
            // A single bigger widget: anchor it at the old spot's corner instead.
            if (hit.size == 1) {
                val o = hit[0]
                add(listOf(o.copy(page = origin.page, x = origin.x.coerceAtMost(cols - o.w), y = origin.y.coerceAtMost(rows - o.h))))
            }
        }
        for (moves in candidates) {
            val placed = keep + moved + moves
            val ok = moves.all { it.inGrid() } &&
                placed.indices.all { i -> (i + 1 until placed.size).none { j -> placed[i].overlaps(placed[j]) } }
            if (ok) return rebuilt(placed, moved)
        }
        return null
    }

    /** Shrinks the covered widgets, then the rest of the page, and parks what still doesn't fit. */
    private fun squeeze(moved: Widget): Plan {
        val (hit, keep) = widgets.filter { it.id != moved.id }.partition { it.overlaps(moved) }
        val order = hit.sortedByDescending { it.w * it.h }

        // Pass 1: only the covered widgets give way (smaller if they must).
        run {
            val placed = (keep + moved).toMutableList()
            for (o in order) placed += spot(o, placed, shrink = true) ?: return@run
            return Plan(rebuilt(placed, moved), emptyList())
        }

        // Pass 2: everything else on the page shrinks to its minimum, the covered widgets go in,
        // then the shrunk ones grow back as far as the space allows.
        val page = moved.page
        val shrunk = keep.map { if (it.page == page) it.copy(w = it.type.minW, h = it.type.minH) else it }
        val placed = (shrunk + moved).toMutableList()
        val parkedNow = mutableListOf<Widget>()
        for (o in order) {
            val s = spot(o, placed, shrink = true)
            if (s != null) placed += s else parkedNow += o
        }
        val original = keep.associateBy { it.id }
        for (i in placed.indices) {
            val p = placed[i]
            val o = original[p.id] ?: continue
            if (p.page != page || (p.w == o.w && p.h == o.h)) continue
            placed[i] = regrow(p, o, placed) ?: p
        }
        return Plan(rebuilt(placed, moved, parkedNow), parkedNow)
    }

    /** Largest size up to [full]'s, anchored at [p]'s corner, that overlaps nothing in [placed]. */
    private fun regrow(p: Widget, full: Widget, placed: List<Widget>): Widget? {
        var best: Widget? = null
        for (h in p.h..full.h) for (w in p.w..full.w) {
            val c = p.copy(w = w, h = h)
            if (!c.inGrid() || placed.any { it.id != c.id && it.overlaps(c) }) continue
            if (best == null || w * h > best.w * best.h) best = c
        }
        return best
    }

    /**
     * Nearest free spot for [o] on its page among [placed]. With [shrink], smaller sizes down to
     * the type's minimum are allowed; the biggest size that fits wins, then the closest spot.
     */
    private fun spot(o: Widget, placed: List<Widget>, shrink: Boolean): Widget? {
        var best: Widget? = null
        var bestArea = -1
        var bestD = Int.MAX_VALUE
        val hs = if (shrink) (o.h.coerceAtMost(maxH(o.type)) downTo o.type.minH) else listOf(o.h)
        for (h in hs) {
            val ws = if (shrink) (o.w.coerceAtMost(maxW(o.type)) downTo o.type.minW) else listOf(o.w)
            for (w in ws) {
                val area = w * h
                if (area < bestArea) continue
                for (y in 0..rows - h) for (x in 0..cols - w) {
                    val c = o.copy(x = x, y = y, w = w, h = h)
                    if (placed.any { it.overlaps(c) }) continue
                    val d = dist2(x - o.x, y - o.y)
                    if (area > bestArea || d < bestD) { best = c; bestArea = area; bestD = d }
                }
            }
        }
        return best
    }

    private fun dist2(dx: Int, dy: Int) = dx * dx + dy * dy

    /** Re-lays every widget onto a new grid size, keeping positions where possible and adding pages if needed. */
    fun withGrid(c: Int, r: Int): DeckLayout {
        var out = copy(cols = c, rows = r, widgets = emptyList())
        for (w in widgets.sortedWith(compareBy({ it.page }, { it.y }, { it.x }))) {
            val sized = w.copy(
                w = w.w.coerceIn(w.type.minW, out.maxW(w.type)),
                h = w.h.coerceIn(w.type.minH, out.maxH(w.type)),
            )
            var placed = sized.takeIf { out.fits(it) }
            var page = 0
            while (placed == null) {
                if (page >= out.pages) out = out.copy(pageInfo = out.pageInfo + PageInfo())
                out.firstFree(page, sized.w, sized.h, sized)?.let { (x, y) -> placed = sized.copy(page = page, x = x, y = y) }
                page++
            }
            out = out.copy(widgets = out.widgets + placed!!)
        }
        return out.copy(parked = parked.map { it.copy(w = it.w.coerceIn(it.type.minW, out.maxW(it.type)), h = it.h.coerceIn(it.type.minH, out.maxH(it.type))) })
    }

    companion object {
        val DEFAULT = DeckLayout(
            // Pure black monochrome: the deck sits on all day, on an OLED.
            pageInfo = listOf(PageInfo(look = Look(seed = SEED_WHITE, theme = ThemeMode.DARK, pureBlack = true))), cols = 6, rows = 3,
            widgets = listOf(
                Widget(1, WidgetType.BRIGHTNESS, 0, 0, 0, 1, 3),
                Widget(2, WidgetType.VOLUME, 0, 1, 0, 1, 3, color = "secondary"),
                Widget(3, WidgetType.SCREEN_OFF, 0, 2, 0, 2, 2, color = "tertiary", shape = 2),
                Widget(4, WidgetType.LAUNCHER, 0, 2, 2, 2, 1, color = "neutral"),
                Widget(5, WidgetType.CLOCK, 0, 4, 0, 2, 1, color = "neutral"),
                Widget(6, WidgetType.MEDIA, 0, 4, 1, 2, 1, color = "primary"),
                Widget(7, WidgetType.BATTERY, 0, 4, 2, 1, 1, color = "neutral"),
                Widget(8, WidgetType.POWER, 0, 5, 2, 1, 1, color = "error", shape = 1),
            ),
        )
    }
}

class DeckStore(context: Context) {
    private val prefs = context.getSharedPreferences("deck", Context.MODE_PRIVATE)

    /** False for layouts saved before pages had their own settings (or no saved layout). */
    fun hasPageInfo(): Boolean = runCatching { JSONObject(prefs.getString("layout", null)!!).has("pageInfo") }.getOrDefault(false)

    fun loadLayout(): DeckLayout = runCatching {
        val o = JSONObject(prefs.getString("layout", null) ?: return DeckLayout.DEFAULT)
        val info = o.optJSONArray("pageInfo")
        val pageInfo = if (info != null) {
            (0 until info.length()).map { i ->
                val p = info.getJSONObject(i)
                PageInfo(id = p.optLong("id").takeIf { it != 0L } ?: newPageId(), look = p.optJSONObject("look")?.let { Look.fromJson(it) })
            }
        } else {
            List(o.getInt("pages").coerceAtLeast(1)) { PageInfo() }
        }
        val parkedArr = o.optJSONArray("parked")
        val now = System.currentTimeMillis()
        DeckLayout(
            pageInfo = pageInfo,
            cols = o.optInt("cols", 6),
            rows = o.optInt("rows", 3),
            widgets = widgets(o.getJSONArray("widgets")),
            parked = parkedArr?.let { widgets(it) }.orEmpty(),
            parkedAt = parkedArr?.let { a ->
                (0 until a.length()).associate { i -> a.getJSONObject(i).let { it.getLong("id") to it.optLong("removedAt", now) } }
            }.orEmpty(),
        ).pruned(now)
    }.getOrDefault(DeckLayout.DEFAULT)

    private fun widgets(arr: JSONArray) = (0 until arr.length()).mapNotNull { i ->
        val w = arr.getJSONObject(i)
        val type = runCatching { WidgetType.valueOf(w.getString("type")) }.getOrNull() ?: return@mapNotNull null
        val opts = w.optJSONObject("opts")
        val widget = Widget(
            id = w.getLong("id"),
            type = type,
            page = w.getInt("page"),
            x = w.getInt("x"), y = w.getInt("y"),
            w = w.getInt("w"), h = w.getInt("h"),
            label = w.optString("label"),
            // "accent" is the pre-presets field name.
            color = w.optString("color").ifBlank { w.optString("accent", "primary").lowercase() },
            shape = w.optInt("shape").coerceIn(0, SHAPE_COUNT - 1),
            showLabel = w.optBoolean("showLabel"),
            opts = opts?.keys()?.asSequence()?.associateWith { opts.getString(it) }.orEmpty(),
        )
        // "clear" was a color; it's now the flat tone.
        if (widget.color == "clear") {
            widget.copy(color = "white").let { if (type.toned) it.withOpt("tone", Tone.FLAT.key) else it }
        } else {
            widget
        }
    }

    private fun json(list: List<Widget>, removedAt: Map<Long, Long> = emptyMap()) = JSONArray().apply {
        list.forEach { w ->
            put(
                JSONObject()
                    .apply { removedAt[w.id]?.let { put("removedAt", it) } }
                    .put("id", w.id).put("type", w.type.name).put("page", w.page)
                    .put("x", w.x).put("y", w.y).put("w", w.w).put("h", w.h)
                    .put("label", w.label).put("color", w.color)
                    .put("shape", w.shape).put("showLabel", w.showLabel)
                    .put("opts", JSONObject(w.opts)),
            )
        }
    }

    fun saveLayout(l: DeckLayout) {
        val info = JSONArray().apply {
            l.pageInfo.forEach { p -> put(JSONObject().put("id", p.id).apply { p.look?.let { put("look", it.toJson()) } }) }
        }
        prefs.edit {
            putString(
                "layout",
                JSONObject()
                    .put("pages", l.pages).put("pageInfo", info)
                    .put("cols", l.cols).put("rows", l.rows)
                    .put("widgets", json(l.widgets)).put("parked", json(l.parked, l.parkedAt))
                    .toString(),
            )
        }
    }
}
