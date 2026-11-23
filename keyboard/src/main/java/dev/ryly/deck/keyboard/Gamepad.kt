package dev.ryly.deck.keyboard

import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Whether a gamepad is connected (a handheld's built-in controls count). Button hints show while one is. */
@Composable
fun rememberGamepadConnected(): Boolean {
    val context = LocalContext.current
    val input = remember { context.getSystemService(InputManager::class.java) }
    var connected by remember { mutableStateOf(hasGamepad(input)) }
    DisposableEffect(input) {
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) { connected = hasGamepad(input) }
            override fun onInputDeviceRemoved(id: Int) { connected = hasGamepad(input) }
            override fun onInputDeviceChanged(id: Int) { connected = hasGamepad(input) }
        }
        input?.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        onDispose { input?.unregisterInputDeviceListener(listener) }
    }
    return connected
}

private fun hasGamepad(input: InputManager?): Boolean =
    (input?.inputDeviceIds ?: IntArray(0)).any { id ->
        val d = input?.getInputDevice(id)
        d != null && !d.isVirtual && d.supportsSource(InputDevice.SOURCE_GAMEPAD)
    }
