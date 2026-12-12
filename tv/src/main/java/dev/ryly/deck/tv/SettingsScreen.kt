package dev.ryly.deck.tv

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_check_circle
import dev.ryly.deck.res.ic_g_landscape
import dev.ryly.deck.res.ic_g_movie
import dev.ryly.deck.res.ic_home
import dev.ryly.deck.res.ic_home_app_logo
import dev.ryly.deck.res.ic_info
import dev.ryly.deck.res.ic_palette
import dev.ryly.deck.res.ic_settings
import dev.ryly.deck.res.ic_sort
import dev.ryly.deck.res.ic_touch_app
import dev.ryly.deck.ui.common.ChoiceRow
import dev.ryly.deck.ui.common.Edge
import dev.ryly.deck.ui.common.Group
import dev.ryly.deck.ui.common.HueRows
import dev.ryly.deck.ui.common.InfoRow
import dev.ryly.deck.ui.common.LocalEdge
import dev.ryly.deck.ui.common.MenuItem
import dev.ryly.deck.ui.common.PureBlackRow
import dev.ryly.deck.ui.common.SettingsLink
import dev.ryly.deck.ui.common.SettingsShell
import dev.ryly.deck.ui.common.SettingsTab
import dev.ryly.deck.ui.common.SettingRow
import dev.ryly.deck.ui.common.SliderRow
import dev.ryly.deck.ui.common.SetupRow
import dev.ryly.deck.ui.common.SwitchRow
import dev.ryly.deck.ui.common.UpdatesGroup
import dev.ryly.deck.ui.common.autoFocus
import dev.ryly.deck.ui.common.openChoice

/** DeckTV's settings tabs. */
enum class Tab { APPEARANCE, HOME, SCREEN_SAVER, BUTTONS, SETUP, ABOUT }

private val TABS = listOf(
    SettingsTab(Tab.APPEARANCE, Res.drawable.ic_palette, "Appearance"),
    SettingsTab(Tab.HOME, Res.drawable.ic_home, "Home"),
    SettingsTab(Tab.SCREEN_SAVER, Res.drawable.ic_g_landscape, "Screen saver"),
    SettingsTab(Tab.BUTTONS, Res.drawable.ic_touch_app, "Buttons"),
    SettingsTab(Tab.SETUP, Res.drawable.ic_g_check_circle, "Setup"),
    SettingsTab(Tab.ABOUT, Res.drawable.ic_info, "About"),
)

/** DeckTV's Settings, opened from the Quick bar: Deck's settings tabs and pages ([SettingsShell]). */
@Composable
fun SettingsScreen(state: TvState) {
    BackHandler { state.layer = Layer.HOME }
    // The tabs and page keep to the TV's safe margins.
    CompositionLocalProvider(LocalEdge provides Edge(x = SIDE - 28.dp)) {
        SettingsShell(
            TABS,
            selected = { state.settingsTab },
            onSelect = { state.settingsTab = it },
            onClose = { state.layer = Layer.HOME },
            links = listOf(SettingsLink(Res.drawable.ic_settings, "TV settings") { state.apps.open(Intent(Settings.ACTION_SETTINGS)) }),
            blocked = state.saversOpen,
            covered = openChoice != null || state.homeButtonHelp || state.saversOpen || state.capturingButton || state.editingButton != null ||
                state.updatePopup || state.whatsNew != null,
        ) { t ->
            when (t) {
                Tab.APPEARANCE -> AppearancePage(state.settings)
                Tab.HOME -> HomePage(state)
                Tab.SCREEN_SAVER -> ScreenSaverPage(state)
                Tab.BUTTONS -> ButtonsPage(state)
                Tab.SETUP -> SetupPage(state)
                Tab.ABOUT -> AboutPage(state)
            }
        }
    }
}

/** Deck's color rows, without Theme: DeckTV is always dark. */
@Composable
private fun AppearancePage(s: TvSettings) {
    Group("Colors") {
        HueRows(s.look) { s.updateLook(it) }
        PureBlackRow(s.look) { s.updateLook(it) }
    }
}

@Composable
private fun HomePage(state: TvState) {
    val s = state.settings
    val access = state.usage.hasAccess
    Group("Apps") {
        // Grayed out without Usage access, showing the order Home uses meanwhile.
        ChoiceRow(
            "Order", AppOrder.entries.map { it to it.label }, state.order,
            description = if (access) null else "Recently opened and Most used need Usage access, in Setup.",
            enabled = access,
        ) { s.updateOrder(it) }
    }
    Group("Recommendations") {
        // Grayed out without TV listings access, like Order without Usage access.
        val listings = state.recs.hasAccess
        SettingRow(
            "Show on Home",
            description = if (listings) null else "Needs TV listings access, in Setup.",
            enabled = listings,
            onClick = { s.updateRecs(!s.recs) },
        ) { Switch(s.recs && listings, null, enabled = listings) }
        // Which kinds, hidden while the row is off.
        if (s.recs && listings) RecKind.entries.forEach { k -> SwitchRow(k.label, s.shows(k)) { s.setShown(k, it) } }
    }
    Group("Quick bar") {
        QuickButton.entries.forEach { b -> SwitchRow(b.label, s.shows(b)) { s.setShown(b, it) } }
    }
}

/** Screen saver opens the Screen savers screen, to pick them and set their options; untitled, as the page's main row. */
@Composable
private fun ScreenSaverPage(state: TvState) {
    val s = state.settings
    DisposableEffect(Unit) { onDispose { state.dimPreview = null } }
    Group("") {
        SettingRow("Screen saver", onClick = { state.saversOpen = true }) {
            // Over four, the first two and how many more ("Ribbons, Fireplace, +3"). Narrower than the
            // row by the title's room, so the title never wraps; the ellipsis is for long names.
            val picked = Saver.entries.filter { it in s.savers }.map { it.label }
            Text(
                if (picked.size > 4) picked.take(2).joinToString(", ") + ", +${picked.size - 2}" else picked.joinToString(", "),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 340.dp),
            )
        }
        ChoiceRow("Start after", TvSettings.SAVER_AFTER_CHOICES.map { it to minutes(it) }, s.saverAfter) { s.updateSaverAfter(it) }
        SliderRow("Brightness", s.saverBrightness, 0.1f..1f) { s.updateSaverBrightness(it) }
        SliderRow(
            "Dim background",
            s.saverDim,
            0f..1f,
            description = "Darken Home behind transparent screen savers.",
            onEditingChange = { editing -> state.dimPreview = if (editing) s.saverDim else null },
            onChangeFinished = { state.dimPreview = null },
        ) {
            state.dimPreview = it
            s.updateSaverDim(it)
        }
        if (s.shows(QuickButton.SCREEN_SAVER)) {
            ChoiceRow(
                "Quick bar button",
                SaverButton.entries.map { it to it.label },
                s.saverButton,
                description = "Hold OK to pick any screen saver.",
            ) { s.updateSaverButton(it) }
        }
    }
}

@Composable
private fun SetupPage(state: TvState) {
    Group("Access") {
        SetupRow(
            Res.drawable.ic_home_app_logo, "Home button", state.device.homeButtonOn,
            "Opens DeckTV on Home, and remaps remote buttons.",
        ) { state.homeButtonHelp = true }
        SetupRow(
            Res.drawable.ic_sort, "Usage access", state.usage.hasAccess,
            "Order Home by recently opened or most used.",
        ) { state.apps.open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        SetupRow(
            Res.drawable.ic_g_movie, "TV listings", state.recs.hasAccess,
            "Show what your apps recommend, on Home.",
        ) { state.recs.onRequestAccess() }
    }
}

/**
 * Says where the Home button service is before opening Accessibility: Google TV lists services
 * last, and apps can't open one directly.
 */
@Composable
fun HomeButtonHelp(state: TvState) {
    Column(Modifier.width(440.dp)) {
        Text(
            "In Accessibility, scroll down to Services and turn on DeckTV Home button.",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
        )
        MenuItem(Res.drawable.ic_settings, "Open Accessibility", Modifier.focusRequester(autoFocus())) {
            state.homeButtonHelp = false
            state.apps.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }
}

@Composable
private fun AboutPage(state: TvState) {
    if (BuildConfig.UPDATES) {
        val context = LocalContext.current
        val updater = TvUpdates.get(context)
        val st by updater.state.collectAsState()
        val notes = remember(st.checkedAt) { updater.currentNotes() }
        UpdatesGroup(
            st, notes, state.settings.updateChecks,
            onCheck = updater::checkNow,
            onOpenUpdate = { state.updatePopup = true },
            onWhatsNew = { state.whatsNew = listOf(it) },
            onAutoChecks = state.settings::updateUpdateChecks,
        )
    }
    Group("DeckTV") {
        InfoRow("Version", BuildConfig.VERSION_NAME)
    }
    Group("Device") {
        InfoRow("Model", Build.MODEL)
        InfoRow("Android", Build.VERSION.RELEASE)
    }
}

private fun minutes(m: Int) = if (m == 0) "Never" else "$m min"
