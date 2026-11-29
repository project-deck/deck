package dev.ryly.deck.tv

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.input.InputManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.InputDevice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/**
 * What the Quick bar shows about the TV: Bluetooth, the sound output and volume, and whether the
 * Home button service is on. Needs no permissions. Watched while DeckTV is started.
 */
class TvDevice(private val context: Context) {
    var bluetoothOn by mutableStateOf(true)
        private set

    /** Sound goes to Bluetooth earbuds, headphones or a speaker. */
    var bluetoothAudio by mutableStateOf(false)
        private set

    /** A gamepad is connected. The TV's remote isn't one. */
    var gamepad by mutableStateOf(false)
        private set

    /** The media volume, 0 to 1; 0 when muted. */
    var volume by mutableFloatStateOf(1f)
        private set

    var homeButtonOn by mutableStateOf(false)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val input = context.getSystemService(InputManager::class.java)
    private val bluetooth: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> readBluetooth()
                else -> readVolume()
            }
        }
    }

    private val audioCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = readAudio()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = readAudio()
    }

    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = readGamepad()
        override fun onInputDeviceRemoved(id: Int) = readGamepad()
        override fun onInputDeviceChanged(id: Int) = readGamepad()
    }

    private val accessibility = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = readHomeButton()
    }

    fun start() {
        ContextCompat.registerReceiver(
            context, receiver,
            IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(VOLUME_CHANGED)
                addAction(MUTE_CHANGED)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        audio.registerAudioDeviceCallback(audioCallback, main)
        input.registerInputDeviceListener(inputListener, main)
        readBluetooth()
        readAudio()
        readGamepad()
        readVolume()
        context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, accessibility)
        readHomeButton()
    }

    fun stop() {
        runCatching { context.unregisterReceiver(receiver) }
        audio.unregisterAudioDeviceCallback(audioCallback)
        input.unregisterInputDeviceListener(inputListener)
        context.contentResolver.unregisterContentObserver(accessibility)
    }

    // --- System panels ----------------------------------------------------------------------

    /** Google TV's Connected Devices panel: pairing and connecting earbuds, gamepads and remotes. */
    fun openBluetooth() { openBluetooth(context) }

    /** Google TV's Audio output panel: the TV, or Bluetooth earbuds or speakers. */
    fun openSoundOutput() { openSoundOutput(context) }

    /** Google TV's Google Home panel (smart home controls), when this TV has it. */
    val googleHome: Intent? by lazy { firstOf(context, GOOGLE_HOME) }

    fun openGoogleHome() { openGoogleHome(context) }

    /** Starts Google TV's own screen saver. False if this TV can't start it from an app. */
    fun startSystemSaver(): Boolean = startSystemSaver(context)

    // --- State -------------------------------------------------------------------------------

    private fun readHomeButton() {
        homeButtonOn = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { it.startsWith("${context.packageName}/") && it.endsWith("HomeService") }
    }

    private fun readBluetooth() {
        bluetoothOn = runCatching { bluetooth?.isEnabled }.getOrNull() ?: false
    }

    private fun readAudio() {
        bluetoothAudio = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in BLUETOOTH_OUTPUTS }
        readVolume()
    }

    private fun readGamepad() {
        // The remote is external too, but a joystick, not a gamepad. The TV's own virtual remotes are gamepads.
        gamepad = InputDevice.getDeviceIds().any { id ->
            val d = InputDevice.getDevice(id) ?: return@any false
            !d.isVirtual && d.isExternal && d.supportsSource(InputDevice.SOURCE_GAMEPAD)
        }
    }

    private fun readVolume() {
        val s = AudioManager.STREAM_MUSIC
        val max = audio.getStreamMaxVolume(s).coerceAtLeast(1)
        volume = when {
            // The TV (over HDMI) sets the volume, not this box.
            audio.isVolumeFixed -> 1f
            audio.isStreamMute(s) -> 0f
            else -> audio.getStreamVolume(s).toFloat() / max
        }
    }

    companion object {
        // Google TV's own panels, found on the Onn 4K Plus (Android 14). Listed in the manifest's <queries>.
        private val CONNECTED_DEVICES = Intent("com.android.tv.settings.CONNECTED_DEVICES")
        private val AUDIO_OUTPUT = Intent("com.android.systemui.TV_MEDIA_OUTPUT_DIALOG")
        private val GOOGLE_HOME = Intent("com.google.android.libraries.tv.smarthome.intent.action.OPEN_SMART_HOME")

        /** TV Settings' "go to sleep" voice action, which starts the screen saver. */
        private val SYSTEM_SAVER = Intent("com.google.android.pano.action.SLEEP")

        private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val MUTE_CHANGED = "android.media.STREAM_MUTE_CHANGED_ACTION"

        private val BLUETOOTH_OUTPUTS = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )

        fun openBluetooth(context: Context) {
            firstOf(context, CONNECTED_DEVICES, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS))
                ?.let { open(context, it) }
        }

        fun openSoundOutput(context: Context) {
            firstOf(context, AUDIO_OUTPUT, Intent(Settings.ACTION_SOUND_SETTINGS))?.let { open(context, it) }
        }

        fun openGoogleHome(context: Context) {
            firstOf(context, GOOGLE_HOME)?.let { open(context, it) }
        }

        fun openWifi(context: Context) {
            open(context, Intent(Settings.ACTION_WIFI_SETTINGS))
        }

        fun openTvSettings(context: Context) {
            open(context, Intent(Settings.ACTION_SETTINGS))
        }

        fun startSystemSaver(context: Context): Boolean = firstOf(context, SYSTEM_SAVER)?.let { open(context, it) } ?: false

        private fun firstOf(context: Context, vararg intents: Intent) =
            intents.firstOrNull { context.packageManager.resolveActivity(it, 0) != null }

        private fun open(context: Context, i: Intent): Boolean =
            runCatching { context.startActivity(Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}
