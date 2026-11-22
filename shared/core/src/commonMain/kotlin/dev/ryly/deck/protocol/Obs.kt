package dev.ryly.deck.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

// OBS Studio, as a desktop sees it through obs-websocket (desktop/.../link/Obs.kt). The desktop
// sends the whole state ([PcMsg.Obs]) on change; OBS widgets on the deck draw from it and act with
// the Actions.OBS_* actions. See docs/desktop.md.

@Serializable
data class ObsState(
    /** Connected to OBS. Widgets dim while it isn't. */
    val connected: Boolean = false,
    /** The program scene. */
    val scene: String? = null,
    /** In OBS's order (top first), with their sources. */
    val scenes: List<ObsScene> = emptyList(),
    /** Inputs with audio, as in OBS's mixer. */
    val inputs: List<ObsInput> = emptyList(),
    val stream: ObsOutput = ObsOutput(),
    val record: ObsOutput = ObsOutput(),
    val vcam: Boolean = false,
) {
    fun input(name: String?) = inputs.find { it.name == name }
    fun source(scene: String?, name: String?) = scenes.find { it.name == scene }?.sources?.find { it.name == name }

    /** Before sending: durations as of [now]. */
    fun sent(now: Long) = copy(stream = stream.sent(now), record = record.sent(now))

    /** After receiving: running durations tick on from [now] (this side's clock). */
    fun received(now: Long) = copy(stream = stream.received(now), record = record.received(now))
}

@Serializable
data class ObsScene(val name: String, val sources: List<ObsSource> = emptyList())

/** A scene item, by its source's name (the first one, if a scene has it twice). */
@Serializable
data class ObsSource(val name: String, val on: Boolean)

/** [db] is the input's volume; [mic] for capture devices (picks the icon). */
@Serializable
data class ObsInput(val name: String, val db: Float, val muted: Boolean, val mic: Boolean = false)

/** Streaming or recording. [ms] is how long it's been running (paused time excluded). */
@Serializable
data class ObsOutput(
    val active: Boolean = false,
    val paused: Boolean = false,
    val ms: Long = 0L,
    /** Local clock time at which [ms] was 0, for ticking between updates. Not sent. */
    @Transient val origin: Long = 0L,
) {
    val running get() = active && !paused

    fun elapsed(now: Long): Long = if (running) (now - origin).coerceAtLeast(0L) else if (active) ms else 0L

    fun sent(now: Long) = copy(ms = elapsed(now))
    fun received(now: Long) = copy(origin = now - ms)
}

/** Duration readout: which output it follows ("of" option). */
enum class ObsTimer(val key: String?, val title: String) {
    AUTO(null, "Auto"), RECORD("record", "Recording"), STREAM("stream", "Streaming");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

// OBS's mixer fader (libobs obs_fader, OBS_FADER_LOG): slider position 0..1 <-> dB, so the deck's
// sliders sit where OBS's do. 1 = 0 dB, 0 = -inf.

private const val LOG_OFFSET_DB = 6f
private const val LOG_RANGE_DB = 96f
private val LOG_OFFSET_VAL = -log10(LOG_OFFSET_DB)
private val LOG_RANGE_VAL = -log10(LOG_RANGE_DB + LOG_OFFSET_DB)

fun obsDbToFader(db: Float): Float = when {
    db.isNaN() -> 0f
    db >= 0f -> 1f
    db <= -LOG_RANGE_DB -> 0f
    else -> ((-log10(-db + LOG_OFFSET_DB) - LOG_RANGE_VAL) / (LOG_OFFSET_VAL - LOG_RANGE_VAL)).coerceIn(0f, 1f)
}

fun obsFaderToDb(f: Float): Float = when {
    f >= 1f -> 0f
    f <= 0f -> Float.NEGATIVE_INFINITY
    else -> -(LOG_RANGE_DB + LOG_OFFSET_DB) * ((LOG_RANGE_DB + LOG_OFFSET_DB) / LOG_OFFSET_DB).pow(-f) + LOG_OFFSET_DB
}

/** Linear amplitude (OBS's meter values) as a fader position. */
fun obsMulToFader(mul: Float): Float = if (mul <= 0f) 0f else obsDbToFader(20f * log10(mul))

/** "-6.2 dB", "-18 dB", "-inf dB". */
fun formatDb(db: Float): String = when {
    db.isInfinite() || db <= -LOG_RANGE_DB -> "-∞ dB"
    db > -10f -> {
        val t = (db * 10f).roundToInt()
        val sign = if (t < 0) "-" else ""
        val a = kotlin.math.abs(t)
        "$sign${a / 10}.${a % 10} dB"
    }
    else -> "${db.roundToInt()} dB"
}
