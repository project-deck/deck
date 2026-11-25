package dev.ryly.deck.ui

import android.app.ActivityOptions
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import dev.ryly.deck.data.LaunchFrom
import kotlin.math.roundToInt

/**
 * Tracks where an app tile or widget sits, so an app opened from it grows out of it.
 * Put [modifier] on the element, and pass [get] to the launch.
 */
@Stable
class LaunchSource internal constructor(private val view: View) {
    private var box = Rect.Zero

    val modifier: Modifier = Modifier.onGloballyPositioned { box = it.boundsInRoot() }

    /** The element's current bounds, or null when it's off screen. */
    fun get(): LaunchFrom? {
        val b = box
        if (b.width < 1f || b.height < 1f) return null
        val x = b.left.roundToInt()
        val y = b.top.roundToInt()
        val w = b.width.roundToInt()
        val h = b.height.roundToInt()
        // Clip reveal, not scale up: a square tile scaled up to a wide window would squash the app.
        val opts = runCatching { ActivityOptions.makeClipRevealAnimation(view, x, y, w, h).toBundle() }.getOrNull()
        val at = IntArray(2).also(view::getLocationOnScreen)
        return LaunchFrom(android.graphics.Rect(at[0] + x, at[1] + y, at[0] + x + w, at[1] + y + h), opts)
    }
}

@Composable
fun rememberLaunchSource(): LaunchSource {
    val view = LocalView.current
    return remember(view) { LaunchSource(view) }
}
