package dev.ryly.deck.keyboard

import android.content.Context
import android.media.AudioManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Key press vibration and click, at the levels in [KbSettings]. */
class Feedback(context: Context) {
    private val vibrator: Vibrator? = context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
    private val audio: AudioManager? = context.getSystemService(AudioManager::class.java)

    /**
     * Whether vibration strength can be set, so Settings shows a slider instead of a switch.
     * Only motors that play haptic primitives (modern LRAs) do strengths reliably. Others can
     * claim amplitude control and still feel nothing on a short, weak pulse: the Retroid
     * Pocket 5's ERM motor does (see the deck-device guide, Vibration).
     */
    val hasLevels: Boolean = vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) == true

    fun vibrate(level: Int) {
        val v = vibrator ?: return
        if (level <= 0) return
        val effect = if (hasLevels) {
            val scale = floatArrayOf(0.35f, 0.65f, 1f)[level.coerceIn(1, 3) - 1]
            VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale).compose()
        } else {
            // The device's own click, tuned for its motor (with a fallback where it has none).
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        }
        runCatching { v.vibrate(effect) }
    }

    fun click(level: Int, fn: Fn = Fn.CHAR) {
        if (level <= 0) return
        val effect = when (fn) {
            Fn.BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
            Fn.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
            Fn.RETURN, Fn.OK -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        // The volume is a raw scale, so square it to make the slider's steps feel even.
        val x = level.coerceIn(0, 10) / 10f
        audio?.playSoundEffect(effect, x * x)
    }

    fun press(s: KbSettings, fn: Fn) {
        vibrate(s.vibration)
        click(s.sound, fn)
    }
}
