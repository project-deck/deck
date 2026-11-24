package dev.ryly.deck.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_arrow_back

/** Narrower than this, Settings shows one level at a time. */
val SETTINGS_NARROW_BELOW = 600.dp
/** Held upright and narrower than this, too (the deck upright is exactly 600dp wide). */
val SETTINGS_NARROW_UPRIGHT_BELOW = 840.dp

/** Whether Settings shows one level at a time, and whether that level is a page or the tabs. */
@Stable
class SettingsPanesState {
    /** Narrow only: the selected tab's page shows, instead of the tabs. */
    var pageOpen by mutableStateOf(false)
    /** The screen is too narrow for the tabs and the page side by side. */
    var narrow by mutableStateOf(false)
        internal set

    /** The page fills the screen, so Back should return to the tabs. */
    val showingPage: Boolean get() = narrow && pageOpen

    /** Back: from a page to the tabs. False when there was no page to leave. */
    fun back(): Boolean {
        if (!showingPage) return false
        pageOpen = false
        return true
    }
}

@Composable
fun rememberSettingsPanes() = remember { SettingsPanesState() }

/**
 * Settings tabs and the selected tab's page, laid out for the room they get.
 * - **Wide:** the tabs on the left ([tabsWidth]), the page on their right.
 * - **Narrow** (under [SETTINGS_NARROW_BELOW], or held upright): one level at a time, like a phone's settings. The tabs
 *   fill the screen, picking one opens its page over them ([SettingsPanesState.pageOpen]), and
 *   Back returns to the tabs. The page has a [NarrowPageHeader] at its top.
 *
 * The caller handles Back (with [SettingsPanesState.back]) and focus: in a narrow layout,
 * focusing a tab doesn't open it (gamepad rule 1), A does, and going back focuses that tab again.
 */
@Composable
fun SettingsPanes(
    state: SettingsPanesState,
    tabsWidth: Dp,
    modifier: Modifier = Modifier,
    tabs: @Composable (narrow: Boolean) -> Unit,
    page: @Composable (narrow: Boolean) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val narrow = maxWidth < SETTINGS_NARROW_BELOW || (maxWidth < maxHeight && maxWidth < SETTINGS_NARROW_UPRIGHT_BELOW)
        SideEffect { state.narrow = narrow }
        if (!narrow) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(tabsWidth).fillMaxHeight()) { tabs(false) }
                Box(Modifier.weight(1f).fillMaxHeight()) { page(false) }
            }
        } else {
            val slide = MaterialTheme.motionScheme.defaultEffectsSpec<IntOffset>()
            val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            AnimatedContent(
                state.pageOpen,
                transitionSpec = {
                    // The page comes in from the right and leaves the same way.
                    if (targetState) (slideInHorizontally(slide) { it / 6 } + fadeIn(fade)) togetherWith fadeOut(fade)
                    else fadeIn(fade) togetherWith (slideOutHorizontally(slide) { it / 6 } + fadeOut(fade))
                },
                modifier = Modifier.fillMaxSize(),
                label = "settings level",
            ) { open ->
                Box(Modifier.fillMaxSize()) { if (open) page(true) else tabs(true) }
            }
        }
    }
}

/** The top of a page in a narrow [SettingsPanes]: back (touch only; the gamepad uses B) and the page's name. */
@Composable
fun NarrowPageHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack, Modifier.focusProperties { canFocus = false }) { Ico(Res.drawable.ic_arrow_back) }
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall)
    }
}
