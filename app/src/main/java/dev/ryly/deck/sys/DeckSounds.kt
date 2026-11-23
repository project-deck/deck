package dev.ryly.deck.sys

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import dev.ryly.deck.R

/** Deck mode's own widget sounds (toggle on, toggle off, button press). */
class DeckSounds(private val context: Context) {
    enum class Kind { ON, OFF, PRESS }

    /** One pool per stream, both loaded up front so switching streams never drops a sound. */
    private inner class Pool(usage: Int) {
        val pool: SoundPool = SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        val ids = mapOf(
            Kind.ON to pool.load(context, R.raw.toggle_on, 1),
            Kind.OFF to pool.load(context, R.raw.toggle_off, 1),
            Kind.PRESS to pool.load(context, R.raw.press, 1),
        )
    }

    // Alarm plays through DND and a muted ringer; system follows the system sound volume.
    private val alarm = Pool(AudioAttributes.USAGE_ALARM)
    private val system = Pool(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)

    fun play(kind: Kind, volume: Float = 1f, asAlarm: Boolean = true) {
        val p = if (asAlarm) alarm else system
        p.ids[kind]?.let { p.pool.play(it, volume, volume, 1, 0, 1f) }
    }

    fun release() {
        alarm.pool.release()
        system.pool.release()
    }
}
