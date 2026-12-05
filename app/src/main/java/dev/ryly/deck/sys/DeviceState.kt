package dev.ryly.deck.sys

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Battery(val level: Int = 0, val charging: Boolean = false, val plugged: Boolean = false)

data class MediaProgress(val positionMs: Long = 0L, val durationMs: Long = 0L) {
    val fraction: Float get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

enum class NetType { NONE, WIFI, ETHERNET, OTHER }
data class Net(val type: NetType = NetType.NONE, val level: Int = 0, val ssid: String? = null)

/**
 * Live device state (brightness, volume, battery, network, radios) plus setters.
 * Call [start] in onStart and [stop] in onStop.
 */
class DeviceState(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val bt: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val notif = context.getSystemService(NotificationManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private val _brightness = MutableStateFlow(readBrightness())
    val brightness: StateFlow<Float> = _brightness

    private val _volume = MutableStateFlow(readVolume())
    val volume: StateFlow<Float> = _volume

    private val _muted = MutableStateFlow(readMuted())
    val muted: StateFlow<Boolean> = _muted
    private var preMuteStep: Int? = null

    private val _battery = MutableStateFlow(Battery())
    val battery: StateFlow<Battery> = _battery

    private val _net = MutableStateFlow(Net())
    val net: StateFlow<Net> = _net

    private val _wifiOn = MutableStateFlow(false)
    val wifiOn: StateFlow<Boolean> = _wifiOn

    private val _btOn = MutableStateFlow(false)
    val btOn: StateFlow<Boolean> = _btOn

    /** A Bluetooth device (headset, controller...) is connected. */
    private val _btConnected = MutableStateFlow(false)
    val btConnected: StateFlow<Boolean> = _btConnected
    private val aclDevices = HashSet<String>()

    private val _dnd = MutableStateFlow(false)
    val dnd: StateFlow<Boolean> = _dnd

    /** AudioManager.RINGER_MODE_* (notification and ring sound). */
    private val _ringer = MutableStateFlow(AudioManager.RINGER_MODE_NORMAL)
    val ringer: StateFlow<Int> = _ringer

    /** Ring and notification vibration aren't turned down to 0 (Settings.System *_vibration_intensity). */
    private val _vibration = MutableStateFlow(true)
    val vibration: StateFlow<Boolean> = _vibration

    /** Number of connected Bluetooth devices. */
    private val _btCount = MutableStateFlow(0)
    val btCount: StateFlow<Int> = _btCount

    private val io = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing
    private var optimisticPlaying: Boolean? = null
    private var optimisticUntilMs: Long = 0L

    private val _mediaProgress = MutableStateFlow(MediaProgress())
    val mediaProgress: StateFlow<MediaProgress> = _mediaProgress

    private val mediaSessions: MediaSessionManager? = context.getSystemService(MediaSessionManager::class.java)
    private val notifListener = ComponentName(context, NotificationService::class.java)

    private val brightnessObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) { _brightness.value = readBrightness() }
    }

    private val vibrateObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) { _vibration.value = readVibration() }
    }

    // FLAG_INCLUDE_LOCATION_INFO: with location access, Android leaves the Wi-Fi name in.
    private val netCallback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            _net.value = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Net(NetType.ETHERNET, 4)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                    val ssid = cleanSsid((caps.transportInfo as? android.net.wifi.WifiInfo)?.ssid) ?: _net.value.ssid
                    if (ssid == null) fetchSsid()
                    Net(NetType.WIFI, rssiLevel(caps.signalStrength), ssid)
                }
                else -> Net(NetType.OTHER, 4)
            }
        }
        override fun onLost(network: Network) { _net.value = Net() }
    }

    private val receiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
                    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
                    val docked = isDocked()
                    _battery.value = Battery(
                        level = level * 100 / scale,
                        charging = status == BatteryManager.BATTERY_STATUS_CHARGING,
                        plugged = docked || i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
                    )
                }
                VOLUME_CHANGED -> {
                    _volume.value = readVolume()
                    _muted.value = readMuted()
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> _ringer.value = audio.ringerMode
                WifiManager.WIFI_STATE_CHANGED_ACTION -> _wifiOn.value = wifi.isWifiEnabled
                BluetoothAdapter.ACTION_STATE_CHANGED -> { _btOn.value = bt?.isEnabled == true; refreshBt() }
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> _dnd.value = readDnd()
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val dev = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    val addr = runCatching { dev?.address }.getOrNull()
                    if (addr != null) {
                        if (i.action == BluetoothDevice.ACTION_ACL_CONNECTED) aclDevices += addr else aclDevices -= addr
                    }
                    refreshBt()
                }
            }
        }
    }

    private fun resolvePlaying(actual: Boolean): Boolean {
        val now = SystemClock.uptimeMillis()
        val opt = optimisticPlaying
        return if (opt != null && now < optimisticUntilMs) {
            if (actual == opt) {
                optimisticPlaying = null
                actual
            } else {
                opt
            }
        } else {
            optimisticPlaying = null
            actual
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            val ctrl = activeMediaController()
            if (ctrl != null) {
                val ps = ctrl.playbackState
                val isPlaying = ps?.state == PlaybackState.STATE_PLAYING
                _playing.value = resolvePlaying(isPlaying || audio.isMusicActive)
                val dur = ctrl.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
                val pos = if (ps != null && dur > 0L) {
                    val base = ps.position.coerceAtLeast(0L)
                    if (isPlaying && ps.lastPositionUpdateTime > 0L) {
                        val elapsed = (SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime).coerceAtLeast(0L)
                        (base + (elapsed * ps.playbackSpeed).toLong()).coerceIn(0L, dur)
                    } else {
                        base.coerceIn(0L, dur)
                    }
                } else 0L
                _mediaProgress.value = MediaProgress(pos, dur)
            } else {
                _playing.value = resolvePlaying(audio.isMusicActive)
                if (_mediaProgress.value.durationMs != 0L) _mediaProgress.value = MediaProgress()
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun activeMediaController(): MediaController? = runCatching {
        val list = mediaSessions?.getActiveSessions(notifListener).orEmpty()
        list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
    }.getOrNull()

    private var started = false
    private var pollMedia = true

    /** Media playback is checked every second only while something shows it (Deck mode, or a desktop's editor). */
    fun setMediaPolling(on: Boolean) {
        if (on == pollMedia) return
        pollMedia = on
        handler.removeCallbacks(poll)
        if (on && started) handler.post(poll)
    }

    fun start() {
        started = true
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, brightnessObserver,
        )
        context.registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(VOLUME_CHANGED)
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            },
            // Android 13 drops sticky system broadcasts for NOT_EXPORTED receivers.
            Context.RECEIVER_EXPORTED,
        )
        for (k in VIBRATION_KEYS) context.contentResolver.registerContentObserver(Settings.System.getUriFor(k), false, vibrateObserver)
        runCatching { connectivity.registerDefaultNetworkCallback(netCallback) }
        _ringer.value = audio.ringerMode
        _vibration.value = readVibration()
        _brightness.value = readBrightness()
        _volume.value = readVolume()
        _wifiOn.value = wifi.isWifiEnabled
        _btOn.value = bt?.isEnabled == true
        _dnd.value = readDnd()
        refreshBt()
        if (pollMedia) handler.post(poll)
    }

    fun stop() {
        started = false
        context.contentResolver.unregisterContentObserver(brightnessObserver)
        context.contentResolver.unregisterContentObserver(vibrateObserver)
        runCatching { context.unregisterReceiver(receiver) }
        runCatching { connectivity.unregisterNetworkCallback(netCallback) }
        handler.removeCallbacks(poll)
    }

    @SuppressLint("MissingPermission")
    private fun refreshBt() {
        val adapter = bt ?: return
        if (!adapter.isEnabled) { aclDevices.clear(); _btConnected.value = false; _btCount.value = 0; return }
        // Profiles: HEADSET=1, A2DP=2, HID_HOST=4, LE_AUDIO=22. Needs BLUETOOTH_CONNECT.
        val profile = runCatching {
            listOf(1, 2, 4, 22).any { adapter.getProfileConnectionState(it) == BluetoothAdapter.STATE_CONNECTED }
        }.getOrDefault(false)
        // Bonded devices that are connected (hidden isConnected(), best effort) plus ACL broadcasts seen.
        val connected = HashSet(aclDevices)
        runCatching {
            val isConnected = BluetoothDevice::class.java.getMethod("isConnected")
            adapter.bondedDevices.orEmpty().forEach { d -> if (isConnected.invoke(d) == true) connected += d.address }
        }
        _btCount.value = if (connected.isEmpty() && profile) 1 else connected.size
        _btConnected.value = profile || connected.isNotEmpty()
    }

    private fun rssiLevel(rssi: Int) = when {
        rssi == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED -> 3
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -78 -> 2
        else -> 1
    }

    private fun readDnd() = notif.currentInterruptionFilter.let {
        it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    // Brightness: the slider is perceptual (0..1), the setting is linear 1..255.
    private fun readBrightness(): Float {
        val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        return sqrt(raw / 255f).coerceIn(0f, 1f)
    }

    fun setBrightness(value: Float) {
        val v = value.coerceIn(0f, 1f)
        _brightness.value = v
        if (!Settings.System.canWrite(context)) return
        val cr = context.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (v * v * 255).roundToInt().coerceIn(1, 255))
    }

    /** Number of media volume steps (the slider's "absolute" scale). */
    val maxVolume: Int get() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    private fun readVolume(): Float {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
    }

    private fun readMuted(): Boolean =
        audio.isStreamMute(AudioManager.STREAM_MUSIC) || audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0

    fun setVolume(value: Float) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val step = (value.coerceIn(0f, 1f) * max).roundToInt()
        _volume.value = value.coerceIn(0f, 1f)
        _muted.value = step == 0
        if (step > 0) preMuteStep = step
        if (step != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
        }
    }

    /** Mutes media volume (remembering the current step) or restores it when muted. */
    fun toggleMute() {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (_muted.value || cur == 0) {
            val restore = (preMuteStep ?: (max / 2)).coerceIn(1, max)
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, restore, 0)
            _volume.value = restore / max.toFloat()
            _muted.value = false
        } else {
            preMuteStep = cur
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            _volume.value = 0f
            _muted.value = true
        }
    }

    /** Sends a media key to whichever app owns the active media session. */
    fun mediaKey(code: Int) {
        val t = SystemClock.uptimeMillis()
        if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            val target = !_playing.value
            optimisticPlaying = target
            optimisticUntilMs = t + OPTIMISTIC_HOLD_MS
            _playing.value = target
        }
        audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    /** Seeks the active media session to [fraction] (0..1) of its duration. */
    fun seekMedia(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        val ctrl = activeMediaController() ?: return
        val dur = ctrl.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L)
            ?: _mediaProgress.value.durationMs
        if (dur <= 0L) return
        val target = (f * dur).toLong().coerceIn(0L, dur)
        _mediaProgress.value = MediaProgress(target, dur)
        runCatching { ctrl.transportControls.seekTo(target) }
    }

    /*
     * Radio toggles need a shell (root or Shizuku): Android stopped letting apps turn Wi-Fi and
     * Bluetooth on and off. Without one, they open Android's own controls instead. The state
     * flows update from the system broadcasts.
     */
    suspend fun setWifi(on: Boolean) {
        if (Access.now.canToggleRadios) {
            _wifiOn.value = on
            // No broadcast comes when nothing changed, so put the real state back on failure.
            if (!Shell.run("svc wifi ${if (on) "enable" else "disable"}")) _wifiOn.value = wifi.isWifiEnabled
        } else open(Intent(Settings.Panel.ACTION_WIFI))
    }

    suspend fun setBluetooth(on: Boolean) {
        if (Access.now.canToggleRadios) {
            _btOn.value = on
            if (!Shell.run("svc bluetooth ${if (on) "enable" else "disable"}")) _btOn.value = bt?.isEnabled == true
        } else if (on && Access.now.bluetooth) open(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        else open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    /** Do not disturb: Android's API when Deck has DND access (Notification access includes it), else a shell. */
    suspend fun setDnd(on: Boolean) {
        _dnd.value = on
        val ok = Access.dndAccess(context) && runCatching {
            notif.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        }.isSuccess
        if (!ok && !Shell.run("cmd notification set_dnd ${if (on) "on" else "off"}")) _dnd.value = readDnd()
    }

    private fun open(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun readVibration() = VIBRATION_KEYS.any { Settings.System.getInt(context.contentResolver, it, -1) != 0 }

    /**
     * Sound on = normal ringer, off = vibrate mode. Never RINGER_MODE_SILENT: on Android 13 the
     * system turns that into Do not disturb, which is its own toggle here.
     */
    fun setSound(on: Boolean) {
        val mode = if (on) AudioManager.RINGER_MODE_NORMAL else AudioManager.RINGER_MODE_VIBRATE
        _ringer.value = mode
        runCatching { audio.ringerMode = mode }
    }

    /** Ring and notification vibration: off = intensity 0, on = back to the system default. */
    suspend fun setVibration(on: Boolean) {
        if (!Access.now.canSetVibration) return
        _vibration.value = on
        if (!Shell.run(VIBRATION_KEYS.joinToString("; ") { if (on) "settings delete system $it" else "settings put system $it 0" })) {
            _vibration.value = readVibration()
        }
    }

    private fun cleanSsid(s: String?) = s?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }

    private var ssidJob: kotlinx.coroutines.Job? = null

    /**
     * SSID through a shell when the public API hides it (it needs location access otherwise).
     * Capabilities change with every signal update, so only one lookup runs at a time.
     */
    private fun fetchSsid() {
        if (ssidJob?.isActive == true) return
        ssidJob = io.launch { readSsid() }
    }

    private suspend fun readSsid() {
        if (!Access.now.shell) return
        val out = Shell.output("dumpsys wifi | grep -m1 'mWifiInfo SSID'") ?: return
        val ssid = Regex("SSID: \"?([^\",]+)\"?,").find(out)?.groupValues?.get(1)?.let(::cleanSsid) ?: return
        val n = _net.value
        if (n.type == NetType.WIFI) _net.value = n.copy(ssid = ssid)
    }

    companion object {
        private val VIBRATION_KEYS = listOf("ring_vibration_intensity", "notification_vibration_intensity")
        private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val OPTIMISTIC_HOLD_MS = 3000L
        private val USB_PRESENT = File("/sys/class/power_supply/usb/present")

        /**
         * Docked = VBUS present on the USB-C port. The charge limiter suspends USB
         * input when draining, which makes Android report "unplugged", so the
         * power_supply node is the reliable signal. Falls back to Android's view.
         */
        fun isDocked(context: Context? = null): Boolean {
            runCatching { return USB_PRESENT.readText().trim() == "1" }
            val i = context?.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            return (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        }
    }
}
