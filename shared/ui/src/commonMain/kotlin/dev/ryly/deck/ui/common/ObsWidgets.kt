package dev.ryly.deck.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.protocol.ObsOutput
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.web.ViewState
import dev.ryly.deck.protocol.ObsTimer
import dev.ryly.deck.protocol.formatDb
import dev.ryly.deck.protocol.obsDbToFader
import dev.ryly.deck.protocol.obsFaderToDb
import dev.ryly.deck.res.*
import kotlinx.coroutines.delay

// What OBS widgets show, from a desktop's OBS state. Shared by the deck and the desktop editor;
// each side supplies the state it has (the deck: what the desktop sent; the desktop: its own).

/**
 * [levels] reads an input's meter ([level, peak, hold] fader positions); it's only called while
 * drawing, so meters redraw without recomposing the widget. Everything else goes through the
 * same state as web widgets ([obsView]).
 */
@Composable
fun obsLive(w: Widget, obs: ObsState?, levels: (String) -> List<Float>?, online: Boolean, failedAt: Long?): WidgetLive {
    val s = obs ?: ObsState()
    val live = viewLive(w, obsView(w, s), online = online && s.connected, failedAt = failedAt)
    if (w.type != WidgetType.OBS_VOLUME) return live
    val name = w.opt("input")
    return live.copy(
        format = { formatDb(obsFaderToDb(it)) },
        meter = if (w.opt("meter") == "1" && name != null) { { levels(name) } } else null,
    )
}

/** What an OBS widget shows, as a state like a web widget's. Running timers count up on the deck. */
fun obsView(w: Widget, s: ObsState): ViewState = when (w.type) {
    WidgetType.OBS_SCENE -> {
        val scene = w.opt("scene")
        ViewState(on = scene != null && s.scene == scene, label = scene)
    }
    WidgetType.OBS_SOURCE -> {
        val name = w.opt("source")
        ViewState(on = s.source(w.opt("scene"), name)?.on == true, label = name)
    }
    WidgetType.OBS_VOLUME -> {
        val name = w.opt("input")
        val input = s.input(name)
        val muted = input?.muted == true
        ViewState(
            value = (input?.let { obsDbToFader(it.db) } ?: 0f).toDouble(), min = 0.0, max = 1.0,
            muted = muted,
            icon = if (input?.mic == true) (if (muted) "mic_off" else "mic") else if (muted) "volume_off" else "volume_up",
            label = name,
        )
    }
    WidgetType.OBS_STREAM -> ViewState(on = s.stream.active, caption = elapsedText(s.stream), since = since(s.stream))
    WidgetType.OBS_RECORD -> ViewState(
        on = s.record.active, caption = elapsedText(s.record), since = since(s.record),
        icon = if (s.record.paused) "pause" else null,
    )
    WidgetType.OBS_VCAM -> ViewState(on = s.vcam)
    WidgetType.OBS_TIMER -> {
        val (out, icon) = when (ObsTimer.of(w.opt("of"))) {
            ObsTimer.STREAM -> s.stream to "sensors"
            ObsTimer.RECORD -> s.record to "radio_button_checked"
            // Auto: whichever is running, streaming first.
            ObsTimer.AUTO -> when {
                s.stream.active -> s.stream to "sensors"
                s.record.active -> s.record to "radio_button_checked"
                else -> ObsOutput() to "timer"
            }
        }
        ViewState(on = out.active, label = elapsedText(out) ?: formatDuration(0), since = since(out), icon = if (out.paused) "pause" else icon)
    }
    else -> ViewState()
}

/** A running output counts up from its start; a paused one shows where it stopped. */
private fun since(out: ObsOutput): Long? = if (out.running) out.origin else null
private fun elapsedText(out: ObsOutput): String? = when {
    out.running -> "{since}"
    out.active -> formatDuration(out.ms)
    else -> null
}

/** What a Scene or Source widget is labeled with when it has no label of its own. */
fun obsName(w: Widget): String? = when (w.type) {
    WidgetType.OBS_SCENE -> w.opt("scene")
    WidgetType.OBS_SOURCE -> w.opt("source")
    else -> null
}
