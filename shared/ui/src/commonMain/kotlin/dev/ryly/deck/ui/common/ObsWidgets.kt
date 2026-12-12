package dev.ryly.deck.ui.common

import dev.ryly.deck.data.LevelCurve
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.formatDurationMs
import dev.ryly.deck.protocol.ObsOutput
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.protocol.ObsTimer
import dev.ryly.deck.protocol.obsDbToFader

// Live state mapping for Source.Obs, shared by the deck and the desktop editor.
// Audio VU meters stay outside LiveState via WidgetEnv.meter(source).

fun obsLiveFor(source: Source.Obs, obs: ObsState?, online: Boolean): LiveState {
    val s = obs ?: ObsState()
    val liveOnline = online && s.connected
    return when (source.what) {
        ObsControl.SCENE -> LiveState(
            online = liveOnline,
            on = !source.scene.isNullOrBlank() && s.scene == source.scene,
            label = source.scene?.takeIf { it.isNotBlank() } ?: "Scene",
        )
        ObsControl.SOURCE -> LiveState(
            online = liveOnline,
            on = s.source(source.scene, source.name)?.on == true,
            label = source.name?.takeIf { it.isNotBlank() } ?: "Source",
        )
        ObsControl.INPUT -> {
            val input = s.input(source.name)
            val muted = input?.muted == true
            val fader = input?.let { obsDbToFader(it.db) } ?: 0f
            LiveState(
                online = liveOnline,
                level = fader,
                value = fader.toDouble(),
                min = 0.0,
                max = 1.0,
                on = !muted,
                muted = muted,
                levelCurve = LevelCurve.OBS_DB,
                icon = if (input?.mic == true) (if (muted) "mic_off" else "mic") else if (muted) "volume_off" else "volume_up",
                label = source.name?.takeIf { it.isNotBlank() } ?: "Mixer",
            )
        }
        ObsControl.STREAM -> LiveState(
            online = liveOnline,
            on = s.stream.active,
            caption = elapsedText(s.stream),
            since = since(s.stream),
        )
        ObsControl.RECORD -> LiveState(
            online = liveOnline,
            on = s.record.active,
            caption = elapsedText(s.record),
            since = since(s.record),
            icon = if (s.record.paused) "pause" else null,
        )
        ObsControl.VCAM -> LiveState(
            online = liveOnline,
            on = s.vcam,
        )
        ObsControl.TIMER -> {
            val (out, icon) = when (ObsTimer.of(source.of)) {
                ObsTimer.STREAM -> s.stream to "sensors"
                ObsTimer.RECORD -> s.record to "radio_button_checked"
                ObsTimer.AUTO -> when {
                    s.stream.active -> s.stream to "sensors"
                    s.record.active -> s.record to "radio_button_checked"
                    else -> ObsOutput() to "timer"
                }
            }
            LiveState(
                online = liveOnline,
                on = out.active,
                label = elapsedText(out) ?: formatDurationMs(0),
                valueText = elapsedText(out) ?: formatDurationMs(0),
                since = since(out),
                icon = if (out.paused) "pause" else icon,
            )
        }
    }
}

private fun since(out: ObsOutput): Long? = if (out.running) out.origin else null
private fun elapsedText(out: ObsOutput): String? = when {
    out.running -> "{since}"
    out.active -> formatDurationMs(out.ms)
    else -> null
}
