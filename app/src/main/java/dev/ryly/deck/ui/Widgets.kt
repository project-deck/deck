package dev.ryly.deck.ui

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import dev.ryly.deck.Idle
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.data.ScreenOffMethod
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.src
import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.protocol.Actions
import dev.ryly.deck.protocol.Event
import dev.ryly.deck.protocol.StateKeys
import dev.ryly.deck.sys.DeckSounds
import dev.ryly.deck.sys.Access
import dev.ryly.deck.sys.SystemActions
import dev.ryly.deck.ui.common.MediaKey
import dev.ryly.deck.ui.common.WidgetAction
import dev.ryly.deck.ui.common.WidgetEnv
import dev.ryly.deck.ui.common.WidgetLive
import dev.ryly.deck.ui.common.viewLive
import dev.ryly.deck.web.withPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Widget drawing is shared with the desktop editor (shared/ui, ui/common/Widgets.kt). This file
// plugs the deck's live state and actions into it.

@Composable
fun WidgetContent(vm: MainViewModel, w: Widget, enabled: Boolean) =
    dev.ryly.deck.ui.common.WidgetContent(rememberDeckEnv(vm), w, enabled)

/** The deck's live state and actions, for the shared widget drawing. */
@Composable
fun rememberDeckEnv(vm: MainViewModel): WidgetEnv {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(vm, scope, context) { DeckWidgetEnv(vm, scope, context) }
}

private class DeckWidgetEnv(private val vm: MainViewModel, private val scope: CoroutineScope, private val context: android.content.Context) : WidgetEnv {
    override val editing get() = vm.editing

    override val clock24 get() = when (vm.settings.clock) {
        dev.ryly.deck.data.ClockFormat.AUTO -> android.text.format.DateFormat.is24HourFormat(context)
        dev.ryly.deck.data.ClockFormat.H12 -> false
        dev.ryly.deck.data.ClockFormat.H24 -> true
    }

    override fun resolve(w: Widget): Widget = w.withPlugin(vm.plugins.all)

    @Composable
    override fun live(w: Widget): WidgetLive = liveOf(w).also { shownOn[w.id] = it.on; shownMuted[w.id] = it.muted }

    @Composable
    private fun liveOf(w: Widget): WidgetLive = when {
        w.type.web -> viewLive(
            w, vm.web.views[w.id], online = vm.web.offline[w.id] != true, failedAt = vm.web.failed[w.id],
            problem = !vm.web.problems[w.id].isNullOrEmpty(),
        )
        w.type == WidgetType.PICTURE -> WidgetLive(image = vm.web.pictures[w.id], problem = !vm.web.problems[w.id].isNullOrEmpty())
        w.type.obs -> {
            val conn = vm.link.pc(w.src)
            dev.ryly.deck.ui.common.obsLive(
                w, conn?.obs, { name -> conn?.obsLevels?.get(name) },
                online = conn?.status == LinkStatus.ONLINE, failedAt = vm.link.failed[w.id],
            )
        }
        w.type.ai -> {
            val conn = vm.link.pc(w.src)
            if (w.type == WidgetType.AI_MULTI) {
                dev.ryly.deck.ui.common.aiMultiLive(w, conn?.ai, online = conn?.status == LinkStatus.ONLINE)
            } else {
                dev.ryly.deck.ui.common.aiLive(w, conn?.ai, online = conn?.status == LinkStatus.ONLINE)
            }
        }
        else -> deviceLive(w)
    }

    @Composable
    private fun deviceLive(w: Widget): WidgetLive = when (w.type) {
        WidgetType.BRIGHTNESS -> {
            val system by vm.device.brightness.collectAsState()
            WidgetLive(
                level = if (vm.settings.deckBrightnessOn) vm.settings.deckBrightness else system,
                // Backlight level 1..255, the same curve DeviceState writes.
                absolute = { x -> (x * x * 255).roundToInt().coerceIn(1, 255) },
            )
        }
        WidgetType.VOLUME -> {
            val v by vm.device.volume.collectAsState()
            val m by vm.device.muted.collectAsState()
            val max = vm.device.maxVolume
            WidgetLive(level = v, muted = m, absolute = { x -> (x * max).roundToInt() })
        }
        WidgetType.WIFI -> WidgetLive(on = vm.device.wifiOn.collectAsState().value)
        WidgetType.BLUETOOTH -> WidgetLive(on = vm.device.btOn.collectAsState().value)
        WidgetType.DND -> WidgetLive(on = vm.device.dnd.collectAsState().value)
        WidgetType.TAP_SOUND -> WidgetLive(on = vm.settings.tapSounds)
        WidgetType.MEDIA, WidgetType.PLAY_PAUSE -> WidgetLive(on = vm.device.playing.collectAsState().value)
        WidgetType.MEDIA_SCRUBBER -> {
            val playing by vm.device.playing.collectAsState()
            val prog by vm.device.mediaProgress.collectAsState()
            WidgetLive(
                level = prog.fraction,
                on = playing,
                format = if (prog.durationMs > 0L) { f -> dev.ryly.deck.ui.common.formatDuration((f * prog.durationMs).toLong()) } else null,
            )
        }
        WidgetType.BATTERY -> {
            val b by vm.device.battery.collectAsState()
            WidgetLive(level = b.level / 100f, battery = b.level, plugged = b.plugged)
        }
        WidgetType.CLOCK -> {
            val (time, ampm) = clockText(vm.settings.clock)
            val now by produceState(System.currentTimeMillis(), time) { value = System.currentTimeMillis() }
            WidgetLive(time = time, ampm = ampm, date = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(now)))
        }
        WidgetType.LAUNCHER -> WidgetLive(disabled = !vm.settings.useHome)
        WidgetType.APP -> WidgetLive(label = app(w)?.label)
        WidgetType.PC_VOLUME, WidgetType.PC_MIC, WidgetType.PC_MUTE, WidgetType.PC_MIC_MUTE, WidgetType.PC_COMMAND, WidgetType.PC_KEYS,
        WidgetType.PC_MEDIA, WidgetType.PC_PLAY_PAUSE, WidgetType.PC_NEXT, WidgetType.PC_PREV, WidgetType.PC_SCRUBBER -> {
            val conn = vm.link.pc(w.src)
            val isMedia = w.type == WidgetType.PC_MEDIA || w.type == WidgetType.PC_PLAY_PAUSE || w.type == WidgetType.PC_NEXT || w.type == WidgetType.PC_PREV || w.type == WidgetType.PC_SCRUBBER
            val mic = w.type == WidgetType.PC_MIC || w.type == WidgetType.PC_MIC_MUTE
            val key = when {
                isMedia -> StateKeys.MEDIA
                mic -> StateKeys.SOURCE
                else -> StateKeys.SINK
            }
            val st = conn?.values?.get(key)
            val durMs = if (w.type == WidgetType.PC_SCRUBBER) conn?.extras?.get(StateKeys.MEDIA) ?: 0L else 0L
            WidgetLive(
                level = st?.first ?: 0f,
                on = if (w.type == WidgetType.PC_MIC_MUTE) st?.second == false else st?.second == true, // mic mute: on = mic live
                muted = !isMedia && st?.second == true,
                format = if (durMs > 0L) { f -> dev.ryly.deck.ui.common.formatDuration((f * durMs).toLong()) } else null,
                label = if (w.type == WidgetType.PC_COMMAND) conn?.commands?.find { it.id == w.opt("cmd") }?.name else null,
                online = conn?.status == LinkStatus.ONLINE,
                failedAt = vm.link.failed[w.id],
            )
        }
        else -> WidgetLive()
    }

    @Composable
    override fun appIcon(w: Widget): (@Composable (Modifier) -> Unit)? {
        val app = app(w) ?: return null
        return { m -> Box(m) { AppIcon(app.icon, Modifier.fillMaxSize()) } }
    }

    private fun app(w: Widget) = widgetApp(vm, w)

    /** Each toggle's last drawn state, so a tap knows which way it turns. */
    private val shownOn = mutableMapOf<Long, Boolean>()
    private val shownMuted = mutableMapOf<Long, Boolean>()

    private fun sound(w: Widget, a: WidgetAction) {
        val s = vm.settings
        if (!s.tapSounds || !s.deckSounds || vm.editing) return
        val kind = when (a) {
            WidgetAction.Toggle -> if (shownOn[w.id] == true) DeckSounds.Kind.OFF else DeckSounds.Kind.ON
            // The slider's mute tap: muting turns it on.
            WidgetAction.IconTap -> if (shownMuted[w.id] == true) DeckSounds.Kind.OFF else DeckSounds.Kind.ON
            WidgetAction.Press, is WidgetAction.Media, is WidgetAction.Chip -> DeckSounds.Kind.PRESS
            is WidgetAction.Touch -> if (a.phase == WidgetAction.Touch.Phase.UP) return else DeckSounds.Kind.PRESS
            else -> return
        }
        vm.sounds.play(kind, s.deckSoundVolume, s.deckSoundsAsAlarm)
    }

    override fun act(w: Widget, a: WidgetAction) {
        if (w.type == WidgetType.LAUNCHER && !vm.settings.useHome && a == WidgetAction.Press) {
            vm.notifyHomeDisabled()
            return
        }
        sound(w, a)
        if (vm.settings.haptics && !vm.editing && (a == WidgetAction.Press || a == WidgetAction.Toggle || a == WidgetAction.IconTap || a is WidgetAction.Media || a is WidgetAction.Chip ||
                (a is WidgetAction.Touch && a.phase != WidgetAction.Touch.Phase.UP))) {
            vm.haptic()
        }
        when (a) {
            WidgetAction.Edit -> vm.requestEdit()
            WidgetAction.ClearFailed -> { vm.link.failed.remove(w.id); vm.web.failed.remove(w.id) }
            // A tap on a widget with nothing to do yet (no endpoint or entity) opens its settings.
            else -> if (w.type.obs) obsAct(w, a) else if (w.type.web) { if (!vm.web.act(w, a) && (a == WidgetAction.Press || (a == WidgetAction.Toggle && w.type.ha))) editWidget(w) } else deviceAct(w, a)
        }
    }

    private fun deviceAct(w: Widget, a: WidgetAction) {
        when (a) {
            WidgetAction.Edit, WidgetAction.ClearFailed, is WidgetAction.Touch, is WidgetAction.Chip -> {}
            WidgetAction.IconTap -> when (w.type) {
                WidgetType.VOLUME -> vm.device.toggleMute()
                WidgetType.PC_VOLUME -> vm.link.invoke(w.src, w.id, Actions.MUTE, mapOf("dev" to "sink"))
                WidgetType.PC_MIC -> vm.link.invoke(w.src, w.id, Actions.MUTE, mapOf("dev" to "source"))
                WidgetType.MEDIA_SCRUBBER -> vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                WidgetType.PC_SCRUBBER -> vm.link.invoke(w.src, w.id, Actions.MEDIA_PLAY_PAUSE)
                else -> {}
            }
            is WidgetAction.Level -> when (w.type) {
                WidgetType.BRIGHTNESS -> vm.setDeckBrightness(a.value)
                WidgetType.VOLUME -> vm.device.setVolume(a.value)
                WidgetType.MEDIA_SCRUBBER -> vm.device.seekMedia(a.value)
                WidgetType.PC_VOLUME -> vm.link.value(w.src, w.id, Actions.VOLUME, "sink", a.value, StateKeys.SINK)
                WidgetType.PC_MIC -> vm.link.value(w.src, w.id, Actions.VOLUME, "source", a.value, StateKeys.SOURCE)
                WidgetType.PC_SCRUBBER -> vm.link.value(w.src, w.id, Actions.MEDIA_SEEK, "", a.value, StateKeys.MEDIA)
                else -> {}
            }
            WidgetAction.Toggle -> when (w.type) {
                WidgetType.WIFI -> scope.launch { vm.device.setWifi(!vm.device.wifiOn.value) }
                WidgetType.BLUETOOTH -> scope.launch { vm.device.setBluetooth(!vm.device.btOn.value) }
                WidgetType.DND -> scope.launch { vm.device.setDnd(!vm.device.dnd.value) }
                WidgetType.TAP_SOUND -> vm.setTapSounds(!vm.settings.tapSounds)
                WidgetType.PLAY_PAUSE -> vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                WidgetType.PC_MUTE -> vm.link.invoke(w.src, w.id, Actions.MUTE, mapOf("dev" to "sink"))
                WidgetType.PC_MIC_MUTE -> vm.link.invoke(w.src, w.id, Actions.MUTE, mapOf("dev" to "source"))
                WidgetType.PC_PLAY_PAUSE -> vm.link.invoke(w.src, w.id, Actions.MEDIA_PLAY_PAUSE)
                else -> {}
            }
            is WidgetAction.Media -> if (w.type == WidgetType.PC_MEDIA) {
                vm.link.invoke(
                    w.src, w.id,
                    when (a.key) {
                        MediaKey.PREVIOUS -> Actions.MEDIA_PREVIOUS
                        MediaKey.PLAY_PAUSE -> Actions.MEDIA_PLAY_PAUSE
                        MediaKey.NEXT -> Actions.MEDIA_NEXT
                    },
                )
            } else {
                vm.device.mediaKey(
                    when (a.key) {
                        MediaKey.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        MediaKey.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                        MediaKey.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
                    },
                )
            }
            is WidgetAction.Hold -> w.opt("keys")?.let { keys ->
                vm.link.invoke(w.src, w.id, Actions.KEYS, mapOf("keys" to keys, "hold" to "1"), if (a.down) Event.PRESS else Event.RELEASE)
            }
            WidgetAction.Press -> press(w)
        }
    }

    private fun press(w: Widget) {
        when (w.type) {
            WidgetType.SCREEN_OFF ->
                if (vm.settings.screenOffMethod == ScreenOffMethod.LOCK && Access.now.canLock) scope.launch { if (!SystemActions.lock()) vm.idle = Idle.OFF }
                else vm.idle = Idle.OFF
            WidgetType.LAUNCHER -> if (vm.settings.useHome) vm.goHome() else vm.notifyHomeDisabled()
            WidgetType.POWER -> scope.launch {
                when (w.opt("action")) {
                    "sleep" -> if (!SystemActions.lock()) vm.idle = Idle.OFF
                    // Nothing can restart or power off this device yet: Setup says what would.
                    "restart" -> if (!SystemActions.reboot()) vm.openSettings(dev.ryly.deck.SettingsSection.SETUP)
                    else -> if (!SystemActions.shutdown()) vm.openSettings(dev.ryly.deck.SettingsSection.SETUP)
                }
            }
            WidgetType.APP -> app(w)?.let { vm.launch(it.component) } ?: editWidget(w)
            WidgetType.MEDIA_NEXT -> vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            WidgetType.MEDIA_PREV -> vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            WidgetType.PC_NEXT -> vm.link.invoke(w.src, w.id, Actions.MEDIA_NEXT)
            WidgetType.PC_PREV -> vm.link.invoke(w.src, w.id, Actions.MEDIA_PREVIOUS)
            WidgetType.PC_COMMAND -> {
                val cmd = vm.link.pc(w.src)?.commands?.find { it.id == w.opt("cmd") }
                if (cmd != null) vm.link.invoke(w.src, w.id, Actions.COMMAND, mapOf("id" to cmd.id)) else editWidget(w)
            }
            WidgetType.PC_KEYS -> {
                val keys = w.opt("keys")
                when {
                    w.opt("mode") == "text" -> w.opt("text")?.let { vm.link.invoke(w.src, w.id, Actions.TEXT, mapOf("text" to it)) } ?: editWidget(w)
                    keys != null -> vm.link.invoke(w.src, w.id, Actions.KEYS, mapOf("keys" to keys))
                    else -> editWidget(w)
                }
            }
            else -> {}
        }
    }

    private fun obsAct(w: Widget, a: WidgetAction) {
        fun inv(action: String, vararg params: Pair<String, String?>) {
            if (params.any { it.second == null }) return editWidget(w) // not set up yet
            vm.link.invoke(w.src, w.id, action, params.associate { it.first to it.second!! })
        }
        when (w.type) {
            WidgetType.OBS_SCENE -> if (a == WidgetAction.Toggle) inv(Actions.OBS_SCENE, "scene" to w.opt("scene"))
            WidgetType.OBS_SOURCE -> if (a == WidgetAction.Toggle) inv(Actions.OBS_SOURCE, "scene" to w.opt("scene"), "source" to w.opt("source"))
            WidgetType.OBS_STREAM -> if (a == WidgetAction.Toggle) inv(Actions.OBS_STREAM)
            WidgetType.OBS_RECORD -> if (a == WidgetAction.Toggle) inv(Actions.OBS_RECORD)
            WidgetType.OBS_VCAM -> if (a == WidgetAction.Toggle) inv(Actions.OBS_VCAM)
            WidgetType.OBS_VOLUME -> {
                val input = w.opt("input") ?: return editWidget(w)
                when (a) {
                    is WidgetAction.Level -> vm.link.obsVolume(w.src, w.id, input, a.value)
                    WidgetAction.IconTap -> inv(Actions.OBS_MUTE, "input" to input)
                    else -> {}
                }
            }
            else -> {}
        }
    }

    /** Not set up yet (no app, no command): open its editor instead. */
    private fun editWidget(w: Widget) {
        if (vm.requestEdit()) vm.editingWidget = w.id
    }
}
