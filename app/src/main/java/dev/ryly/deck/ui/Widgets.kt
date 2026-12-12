package dev.ryly.deck.ui

import android.content.ComponentName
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
import androidx.compose.ui.graphics.ImageBitmap
import dev.ryly.deck.Idle
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.LevelCurve
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.MediaKey
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.ScreenOffMethod
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.stateKey
import dev.ryly.deck.data.toLiveState
import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.protocol.Actions
import dev.ryly.deck.protocol.Event
import dev.ryly.deck.protocol.StateKeys
import dev.ryly.deck.sys.Access
import dev.ryly.deck.sys.DeckSounds
import dev.ryly.deck.sys.SystemActions
import dev.ryly.deck.ui.common.WidgetEnv
import dev.ryly.deck.ui.common.aiLiveFor
import dev.ryly.deck.ui.common.obsLiveFor
import dev.ryly.deck.web.withPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Plugs the deck's live state and actions into shared/ui's v2 WidgetContent.

@Composable
fun WidgetContent(vm: MainViewModel, w: Widget, enabled: Boolean) =
    dev.ryly.deck.ui.common.WidgetContent(rememberDeckEnv(vm), w, enabled)

@Composable
fun rememberDeckEnv(vm: MainViewModel): WidgetEnv {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(vm, scope, context) { DeckWidgetEnv(vm, scope, context) }
}

private class DeckWidgetEnv(
    private val vm: MainViewModel,
    private val scope: CoroutineScope,
    private val context: android.content.Context,
) : WidgetEnv {
    override val editing get() = vm.editing

    override val clock24
        get() = when (vm.settings.clock) {
            dev.ryly.deck.data.ClockFormat.AUTO -> android.text.format.DateFormat.is24HourFormat(context)
            dev.ryly.deck.data.ClockFormat.H12 -> false
            dev.ryly.deck.data.ClockFormat.H24 -> true
        }

    override fun resolve(w: Widget): Widget = w.withPlugin(vm.plugins.all)

    private val shownOn = mutableMapOf<String, Boolean>()
    private val shownMuted = mutableMapOf<String, Boolean>()

    @Composable
    override fun clockLive(): LiveState {
        val (time, ampm) = clockText(vm.settings.clock)
        val now by produceState(System.currentTimeMillis(), time) { value = System.currentTimeMillis() }
        return LiveState(
            time = time,
            ampm = ampm,
            date = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(now)),
        )
    }

    @Composable
    override fun live(source: Source): LiveState = liveOf(source).also {
        val k = source.stateKey()
        shownOn[k] = it.on
        shownMuted[k] = it.muted
    }

    @Composable
    private fun liveOf(source: Source): LiveState = when (source) {
        is Source.Deck -> when (source.what) {
            DeckControl.BRIGHTNESS -> {
                val sys by vm.device.brightness.collectAsState()
                val lv = if (vm.settings.deckBrightnessOn) vm.settings.deckBrightness else sys
                LiveState(level = lv, levelCurve = LevelCurve.BACKLIGHT_255)
            }
            DeckControl.VOLUME -> {
                val v by vm.device.volume.collectAsState()
                val m by vm.device.muted.collectAsState()
                LiveState(level = v, muted = m, on = !m, levelCurve = LevelCurve.VOLUME_STEPS, curveScale = vm.device.maxVolume.toLong())
            }
            DeckControl.WIFI -> LiveState(on = vm.device.wifiOn.collectAsState().value)
            DeckControl.BLUETOOTH -> LiveState(on = vm.device.btOn.collectAsState().value)
            DeckControl.DND -> LiveState(on = vm.device.dnd.collectAsState().value)
            DeckControl.TAP_SOUND -> LiveState(on = vm.settings.tapSounds)
            DeckControl.MEDIA -> {
                val playing by vm.device.playing.collectAsState()
                val prog by vm.device.mediaProgress.collectAsState()
                LiveState(
                    level = prog.fraction,
                    on = playing,
                    levelCurve = LevelCurve.DURATION_MS,
                    curveScale = prog.durationMs,
                )
            }
            DeckControl.BATTERY -> {
                val b by vm.device.battery.collectAsState()
                LiveState(level = b.level / 100f, value = b.level.toDouble(), battery = b.level, plugged = b.plugged, unit = "%")
            }
            DeckControl.LAUNCHER -> LiveState(disabled = !vm.settings.useHome)
            else -> LiveState()
        }

        is Source.App -> LiveState(label = findApp(source)?.label)

        is Source.Desktop -> {
            val conn = vm.link.pc(source.desk)
            val isMedia = source.what == DesktopControl.MEDIA || source.what == DesktopControl.MEDIA_NEXT || source.what == DesktopControl.MEDIA_PREV
            val isMic = source.what == DesktopControl.MIC
            val key = when {
                isMedia -> StateKeys.MEDIA
                isMic -> StateKeys.SOURCE
                else -> StateKeys.SINK
            }
            val st = conn?.values?.get(key)
            val durMs = if (source.what == DesktopControl.MEDIA) conn?.extras?.get(StateKeys.MEDIA) ?: 0L else 0L
            LiveState(
                level = st?.first ?: 0f,
                on = when (source.what) {
                    DesktopControl.MIC -> st?.second == false // mic live = on
                    else -> st?.second == true
                },
                muted = !isMedia && st?.second == true,
                levelCurve = if (durMs > 0L) LevelCurve.DURATION_MS else LevelCurve.LINEAR,
                curveScale = durMs,
                label = if (source.what == DesktopControl.COMMAND) conn?.commands?.find { it.id == source.arg }?.name else null,
                online = conn?.status == LinkStatus.ONLINE,
            )
        }

        is Source.Obs -> {
            val conn = vm.link.pc(source.desk)
            obsLiveFor(source, conn?.obs, online = conn?.status == LinkStatus.ONLINE)
        }

        is Source.Ai -> {
            val conn = vm.link.pc(source.desk)
            aiLiveFor(source, conn?.ai, online = conn?.status == LinkStatus.ONLINE)
        }

        is Source.Ha -> {
            val key = source.stateKey()
            val v = vm.web.views[key]
            v.toLiveState(
                source = source,
                online = vm.web.offline[key] != true,
                problem = !vm.web.problems[key].isNullOrEmpty(),
            ).copy(caps = vm.web.ha.capsOf(source))
        }

        is Source.Web -> {
            val key = source.stateKey()
            val v = vm.web.views[key]
            v.toLiveState(
                source = source,
                online = vm.web.offline[key] != true,
                problem = !vm.web.problems[key].isNullOrEmpty(),
            )
        }

        is Source.Picture -> {
            val key = source.stateKey()
            LiveState(problem = !vm.web.problems[key].isNullOrEmpty())
        }
    }

    override fun meter(source: Source): (() -> List<Float>?)? = when (source) {
        is Source.Obs -> if (source.what == ObsControl.INPUT && !source.name.isNullOrBlank()) {
            val conn = vm.link.pc(source.desk)
            val name = source.name
            { conn?.obsLevels?.get(name) }
        } else null
        is Source.Web -> {
            val key = source.stateKey()
            val m = vm.web.views[key]?.meter?.takeIf { it.isNotEmpty() }?.map { it.toFloat() }
            if (m != null) { { m } } else null
        }
        else -> null
    }

    @Composable
    override fun image(source: Source.Picture): ImageBitmap? = vm.web.pictures[source.stateKey()]

    @Composable
    override fun appIcon(source: Source.App): (@Composable (Modifier) -> Unit)? {
        val app = findApp(source) ?: return null
        return { m -> Box(m) { AppIcon(app.icon, Modifier.fillMaxSize()) } }
    }

    @Composable
    override fun failedAt(widgetId: Long): Long? = vm.link.failed[widgetId] ?: vm.web.failed[widgetId]

    private fun findApp(source: Source.App) = source.component.takeIf { it.isNotBlank() }
        ?.let(ComponentName::unflattenFromString)
        ?.let { cn -> vm.appList.find { it.component == cn && !it.isShortcut } }

    private fun sound(source: Source?, a: SourceAction) {
        val s = vm.settings
        if (!s.tapSounds || !s.deckSounds || vm.editing) return
        val k = source?.stateKey()
        val kind = when (a) {
            SourceAction.Toggle -> if (shownOn[k] == true) DeckSounds.Kind.OFF else DeckSounds.Kind.ON
            is SourceAction.SetOn -> if (a.on) DeckSounds.Kind.ON else DeckSounds.Kind.OFF
            SourceAction.IconTap -> if (shownMuted[k] == true) DeckSounds.Kind.OFF else DeckSounds.Kind.ON
            SourceAction.Press, is SourceAction.Media, is SourceAction.SetPreset, is SourceAction.WebChip -> DeckSounds.Kind.PRESS
            is SourceAction.Touch -> if (a.phase == SourceAction.Touch.Phase.UP) return else DeckSounds.Kind.PRESS
            else -> return
        }
        vm.sounds.play(kind, s.deckSoundVolume, s.deckSoundsAsAlarm)
    }

    override fun act(widgetId: Long, source: Source?, action: SourceAction) {
        if (source is Source.Deck && source.what == DeckControl.LAUNCHER && !vm.settings.useHome && action == SourceAction.Press) {
            vm.notifyHomeDisabled()
            return
        }
        sound(source, action)
        if (vm.settings.haptics && !vm.editing && (
                action == SourceAction.Press || action == SourceAction.Toggle || action == SourceAction.IconTap ||
                    action is SourceAction.SetOn || action is SourceAction.Media || action is SourceAction.SetPreset ||
                    action is SourceAction.WebChip || (action is SourceAction.Touch && action.phase != SourceAction.Touch.Phase.UP)
                )
        ) {
            vm.haptic()
        }
        when (action) {
            SourceAction.Edit -> vm.requestEdit()
            SourceAction.ClearFailed -> { vm.link.failed.remove(widgetId); vm.web.failed.remove(widgetId) }
            else -> {
                val src = source ?: return
                when (src) {
                    is Source.Deck -> actDeck(src, action)
                    is Source.App -> if (action == SourceAction.Press) findApp(src)?.let { vm.launch(it.component) } ?: editWidget(widgetId)
                    is Source.Desktop -> actDesktop(widgetId, src, action)
                    is Source.Obs -> actObs(widgetId, src, action)
                    is Source.Ha, is Source.Web -> {
                        if (!vm.web.act(widgetId, src, action) && (action == SourceAction.Press || (action == SourceAction.Toggle && src is Source.Ha))) {
                            editWidget(widgetId)
                        }
                    }
                    is Source.Ai, is Source.Picture -> {}
                }
            }
        }
    }

    private fun actDeck(src: Source.Deck, a: SourceAction) {
        when (src.what) {
            DeckControl.BRIGHTNESS -> when (a) {
                is SourceAction.SetLevel -> vm.setDeckBrightness(a.fraction)
                is SourceAction.SetPreset -> a.preset.level?.let { vm.setDeckBrightness(it) }
                else -> {}
            }
            DeckControl.VOLUME -> when (a) {
                is SourceAction.SetLevel -> vm.device.setVolume(a.fraction)
                SourceAction.IconTap, SourceAction.Toggle -> vm.device.toggleMute()
                is SourceAction.SetPreset -> if (a.preset.off) vm.device.toggleMute() else a.preset.level?.let { vm.device.setVolume(it) }
                else -> {}
            }
            DeckControl.WIFI -> when (a) {
                SourceAction.Toggle, SourceAction.Press -> scope.launch { vm.device.setWifi(!vm.device.wifiOn.value) }
                is SourceAction.SetOn -> scope.launch { vm.device.setWifi(a.on) }
                else -> {}
            }
            DeckControl.BLUETOOTH -> when (a) {
                SourceAction.Toggle, SourceAction.Press -> scope.launch { vm.device.setBluetooth(!vm.device.btOn.value) }
                is SourceAction.SetOn -> scope.launch { vm.device.setBluetooth(a.on) }
                else -> {}
            }
            DeckControl.DND -> when (a) {
                SourceAction.Toggle, SourceAction.Press -> scope.launch { vm.device.setDnd(!vm.device.dnd.value) }
                is SourceAction.SetOn -> scope.launch { vm.device.setDnd(a.on) }
                else -> {}
            }
            DeckControl.TAP_SOUND -> when (a) {
                SourceAction.Toggle, SourceAction.Press -> vm.setTapSounds(!vm.settings.tapSounds)
                is SourceAction.SetOn -> vm.setTapSounds(a.on)
                else -> {}
            }
            DeckControl.SCREEN_OFF -> if (a == SourceAction.Press) {
                if (vm.settings.screenOffMethod == ScreenOffMethod.LOCK && Access.now.canLock) {
                    scope.launch { if (!SystemActions.lock()) vm.idle = Idle.OFF }
                } else vm.idle = Idle.OFF
            }
            DeckControl.LAUNCHER -> if (a == SourceAction.Press) {
                if (vm.settings.useHome) vm.goHome() else vm.notifyHomeDisabled()
            }
            DeckControl.POWER -> if (a == SourceAction.Press) {
                scope.launch {
                    when (src.arg) {
                        "sleep" -> if (!SystemActions.lock()) vm.idle = Idle.OFF
                        "restart" -> if (!SystemActions.reboot()) vm.openSettings(dev.ryly.deck.SettingsSection.SETUP)
                        else -> if (!SystemActions.shutdown()) vm.openSettings(dev.ryly.deck.SettingsSection.SETUP)
                    }
                }
            }
            DeckControl.MEDIA -> when (a) {
                SourceAction.Toggle, SourceAction.IconTap, SourceAction.Press -> vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                is SourceAction.SetLevel -> vm.device.seekMedia(a.fraction)
                is SourceAction.Media -> vm.device.mediaKey(
                    when (a.key) {
                        MediaKey.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        MediaKey.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                        MediaKey.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
                    },
                )
                else -> {}
            }
            DeckControl.MEDIA_NEXT -> if (a == SourceAction.Press) vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            DeckControl.MEDIA_PREV -> if (a == SourceAction.Press) vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            DeckControl.BATTERY -> {}
        }
    }

    private fun actDesktop(widgetId: Long, src: Source.Desktop, a: SourceAction) {
        when (src.what) {
            DesktopControl.VOLUME -> when (a) {
                is SourceAction.SetLevel -> vm.link.value(src.desk, widgetId, Actions.VOLUME, "sink", a.fraction, StateKeys.SINK)
                SourceAction.IconTap, SourceAction.Toggle, SourceAction.Press -> vm.link.invoke(src.desk, widgetId, Actions.MUTE, mapOf("dev" to "sink"))
                is SourceAction.SetPreset -> if (a.preset.off) vm.link.invoke(src.desk, widgetId, Actions.MUTE, mapOf("dev" to "sink"))
                    else a.preset.level?.let { vm.link.value(src.desk, widgetId, Actions.VOLUME, "sink", it, StateKeys.SINK) }
                else -> {}
            }
            DesktopControl.MIC -> when (a) {
                is SourceAction.SetLevel -> vm.link.value(src.desk, widgetId, Actions.VOLUME, "source", a.fraction, StateKeys.SOURCE)
                SourceAction.IconTap, SourceAction.Toggle, SourceAction.Press -> vm.link.invoke(src.desk, widgetId, Actions.MUTE, mapOf("dev" to "source"))
                is SourceAction.SetPreset -> if (a.preset.off) vm.link.invoke(src.desk, widgetId, Actions.MUTE, mapOf("dev" to "source"))
                    else a.preset.level?.let { vm.link.value(src.desk, widgetId, Actions.VOLUME, "source", it, StateKeys.SOURCE) }
                else -> {}
            }
            DesktopControl.MEDIA -> when (a) {
                SourceAction.Toggle, SourceAction.IconTap, SourceAction.Press -> vm.link.invoke(src.desk, widgetId, Actions.MEDIA_PLAY_PAUSE)
                is SourceAction.SetLevel -> vm.link.value(src.desk, widgetId, Actions.MEDIA_SEEK, "", a.fraction, StateKeys.MEDIA)
                is SourceAction.Media -> vm.link.invoke(
                    src.desk, widgetId,
                    when (a.key) {
                        MediaKey.PREVIOUS -> Actions.MEDIA_PREVIOUS
                        MediaKey.PLAY_PAUSE -> Actions.MEDIA_PLAY_PAUSE
                        MediaKey.NEXT -> Actions.MEDIA_NEXT
                    },
                )
                else -> {}
            }
            DesktopControl.MEDIA_NEXT -> if (a == SourceAction.Press) vm.link.invoke(src.desk, widgetId, Actions.MEDIA_NEXT)
            DesktopControl.MEDIA_PREV -> if (a == SourceAction.Press) vm.link.invoke(src.desk, widgetId, Actions.MEDIA_PREVIOUS)
            DesktopControl.COMMAND -> if (a == SourceAction.Press) {
                val cmd = vm.link.pc(src.desk)?.commands?.find { it.id == src.arg }
                if (cmd != null) vm.link.invoke(src.desk, widgetId, Actions.COMMAND, mapOf("id" to cmd.id)) else editWidget(widgetId)
            }
            DesktopControl.KEYS -> when (a) {
                is SourceAction.Hold -> src.arg?.takeIf { it.isNotBlank() }?.let { keys ->
                    vm.link.invoke(src.desk, widgetId, Actions.KEYS, mapOf("keys" to keys, "hold" to "1"), if (a.down) Event.PRESS else Event.RELEASE)
                }
                SourceAction.Press -> {
                    val arg = src.arg?.takeIf { it.isNotBlank() }
                    when {
                        src.mode == "text" -> arg?.let { vm.link.invoke(src.desk, widgetId, Actions.TEXT, mapOf("text" to it)) } ?: editWidget(widgetId)
                        arg != null -> vm.link.invoke(src.desk, widgetId, Actions.KEYS, mapOf("keys" to arg))
                        else -> editWidget(widgetId)
                    }
                }
                else -> {}
            }
        }
    }

    private fun actObs(widgetId: Long, src: Source.Obs, a: SourceAction) {
        fun inv(action: String, vararg params: Pair<String, String?>) {
            if (params.any { it.second.isNullOrBlank() }) return editWidget(widgetId)
            vm.link.invoke(src.desk, widgetId, action, params.associate { it.first to it.second!! })
        }
        when (src.what) {
            ObsControl.SCENE -> if (a == SourceAction.Toggle || a == SourceAction.Press) inv(Actions.OBS_SCENE, "scene" to src.scene)
            ObsControl.SOURCE -> if (a == SourceAction.Toggle || a == SourceAction.Press) inv(Actions.OBS_SOURCE, "scene" to src.scene, "source" to src.name)
            ObsControl.STREAM -> if (a == SourceAction.Toggle || a == SourceAction.Press) inv(Actions.OBS_STREAM)
            ObsControl.RECORD -> if (a == SourceAction.Toggle || a == SourceAction.Press) inv(Actions.OBS_RECORD)
            ObsControl.VCAM -> if (a == SourceAction.Toggle || a == SourceAction.Press) inv(Actions.OBS_VCAM)
            ObsControl.INPUT -> {
                val input = src.name?.takeIf { it.isNotBlank() } ?: return editWidget(widgetId)
                when (a) {
                    is SourceAction.SetLevel -> vm.link.obsVolume(src.desk, widgetId, input, a.fraction)
                    SourceAction.IconTap, SourceAction.Toggle, SourceAction.Press -> inv(Actions.OBS_MUTE, "input" to input)
                    is SourceAction.SetPreset -> if (a.preset.off) inv(Actions.OBS_MUTE, "input" to input)
                        else a.preset.level?.let { vm.link.obsVolume(src.desk, widgetId, input, it) }
                    else -> {}
                }
            }
            ObsControl.TIMER -> {}
        }
    }

    private fun editWidget(widgetId: Long) {
        if (vm.requestEdit()) vm.editingWidget = widgetId
    }
}
