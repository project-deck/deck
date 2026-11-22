package dev.ryly.deck.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.protocol.ObsOutput
import dev.ryly.deck.protocol.ObsState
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
 * drawing, so meters redraw without recomposing the widget.
 */
@Composable
fun obsLive(w: Widget, obs: ObsState?, levels: (String) -> List<Float>?, online: Boolean, failedAt: Long?): WidgetLive {
    val s = obs ?: ObsState()
    val base = WidgetLive(online = online && s.connected, failedAt = failedAt)
    return when (w.type) {
        WidgetType.OBS_SCENE -> {
            val scene = w.opt("scene")
            base.copy(on = scene != null && s.scene == scene, label = scene)
        }
        WidgetType.OBS_SOURCE -> {
            val name = w.opt("source")
            base.copy(on = s.source(w.opt("scene"), name)?.on == true, label = name)
        }
        WidgetType.OBS_VOLUME -> {
            val name = w.opt("input")
            val input = s.input(name)
            val muted = input?.muted == true
            base.copy(
                level = input?.let { obsDbToFader(it.db) } ?: 0f,
                muted = muted,
                icon = when {
                    input?.mic == true -> if (muted) Res.drawable.ic_g_mic_off else Res.drawable.ic_g_mic
                    else -> if (muted) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up
                },
                format = { formatDb(obsFaderToDb(it)) },
                meter = if (w.opt("meter") == "1" && name != null) { { levels(name) } } else null,
                label = name,
            )
        }
        WidgetType.OBS_STREAM -> {
            val now = rememberTicker(s.stream)
            base.copy(on = s.stream.active, caption = if (s.stream.active) formatDuration(s.stream.elapsed(now)) else null)
        }
        WidgetType.OBS_RECORD -> {
            val now = rememberTicker(s.record)
            base.copy(
                on = s.record.active,
                caption = if (s.record.active) formatDuration(s.record.elapsed(now)) else null,
                icon = if (s.record.paused) Res.drawable.ic_pause else null,
            )
        }
        WidgetType.OBS_VCAM -> base.copy(on = s.vcam)
        WidgetType.OBS_TIMER -> {
            val (out, icon) = when (ObsTimer.of(w.opt("of"))) {
                ObsTimer.STREAM -> s.stream to Res.drawable.ic_g_sensors
                ObsTimer.RECORD -> s.record to Res.drawable.ic_g_radio_button_checked
                // Auto: whichever is running, streaming first.
                ObsTimer.AUTO -> when {
                    s.stream.active -> s.stream to Res.drawable.ic_g_sensors
                    s.record.active -> s.record to Res.drawable.ic_g_radio_button_checked
                    else -> ObsOutput() to Res.drawable.ic_g_timer
                }
            }
            val now = rememberTicker(out)
            base.copy(
                on = out.active,
                label = formatDuration(out.elapsed(now)),
                icon = if (out.paused) Res.drawable.ic_pause else icon,
            )
        }
        else -> base
    }
}

/** What a Scene or Source widget is labeled with when it has no label of its own. */
fun obsName(w: Widget): String? = when (w.type) {
    WidgetType.OBS_SCENE -> w.opt("scene")
    WidgetType.OBS_SOURCE -> w.opt("source")
    else -> null
}

/** The current time, ticking each second (on the output's second boundary) while [out] runs. */
@Composable
private fun rememberTicker(out: ObsOutput): Long {
    val now by produceState(nowMs(), out) {
        value = nowMs()
        while (out.running) {
            delay(1000 - (value - out.origin).mod(1000L) + 5)
            value = nowMs()
        }
    }
    return now
}
