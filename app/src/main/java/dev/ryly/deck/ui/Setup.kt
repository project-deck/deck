package dev.ryly.deck.ui

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.data.RunMode
import dev.ryly.deck.res.*
import dev.ryly.deck.sys.Access
import dev.ryly.deck.sys.AccessLevel
import dev.ryly.deck.sys.DeckAccessibility
import dev.ryly.deck.sys.NotificationService
import dev.ryly.deck.sys.Root
import dev.ryly.deck.sys.Shell
import dev.ryly.deck.sys.ShizukuShell
import dev.ryly.deck.sys.ShizukuStatus
import dev.ryly.deck.ui.common.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource

/** A permission Setup lists. Onboarding shows only the ones that matter for what Deck is used for. */
enum class Grant { NOTIFICATIONS, ACCESSIBILITY, WRITE_SETTINGS, USAGE, PHOTOS, MANAGE_MEDIA, BLUETOOTH, LOCATION }

/**
 * Settings → Setup: each kind of access Deck can use, what it turns on, and whether this device
 * has it. Each row opens the Android screen that grants it; [Access] re-reads everything when
 * Deck comes back to the front, so the status updates on return.
 */
@Composable
fun SetupSection(vm: MainViewModel) {
    AccessLevelGroup(vm)
    Group("Mode") { RunModeRows(vm) }
    PermissionsGroup(vm)
    Group("Keyboard") { KeyboardRow() }
}

internal const val KEYBOARD_PACKAGE = "dev.ryly.deck.keyboard"

internal fun installed(context: Context, pkg: String) =
    runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

/** A link to Deck Keyboard's own settings, when it's installed. */
@Composable
private fun KeyboardRow() {
    val context = LocalContext.current
    // Read each time Setup opens.
    val open = remember { context.packageManager.getLaunchIntentForPackage(KEYBOARD_PACKAGE) }
    val has = remember { installed(context, KEYBOARD_PACKAGE) }
    SettingRow(
        "Deck Keyboard",
        icon = Res.drawable.ic_g_keyboard,
        description = "A keyboard made for the gamepad.",
        enabled = has && open != null,
        onClick = { open?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } },
    ) {
        if (!has) Text("Not installed", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The access level, and the rows that raise it (Shizuku, root). */
@Composable
fun AccessLevelGroup(vm: MainViewModel) {
    val context = LocalContext.current
    val a = vm.access
    val scope = rememberCoroutineScope()
    Group("Access level", header = { LevelBar(a.level) }) {
        // Root already covers everything Shizuku would.
        if (!a.root) ShizukuRow(vm)
        // Asks su only on a tap, which shows the root manager's prompt; it's never asked unprompted.
        val su = remember { Root.installed() }
        SetupRow(
            null, "Root access", a.root,
            "All features.",
            missing = if (su) "Grant" else "Not found",
            missingMuted = !su,
        ) {
            scope.launch { Access.probeRoot(context) }
        }
    }
}

/**
 * Asks Android to make Deck the home app (Home app mode), or opens Android's home app settings when it
 * can't ask, or to pick another home app (App mode while Deck is still the home app).
 */
@Composable
fun rememberHomeRole(vm: MainViewModel): (RunMode) -> Unit {
    val context = LocalContext.current
    val askHome = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { Access.refresh(context) }
    return remember(vm) {
        { mode ->
            val roles = context.getSystemService(RoleManager::class.java)
            val held = roles.isRoleHeld(RoleManager.ROLE_HOME)
            when {
                mode == RunMode.HOME_APP && !held && roles.isRoleAvailable(RoleManager.ROLE_HOME) ->
                    runCatching { askHome.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME)) }
                mode == RunMode.HOME_APP && !held || mode == RunMode.APP && held ->
                    runCatching { context.startActivity(AppRepository.HOME_SETTINGS.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}

/** App or Home app, and as a home app whether Android has made Deck the default yet. */
@Composable
fun ColumnScope.RunModeRows(vm: MainViewModel) {
    val s = vm.settings
    val homeRole = rememberHomeRole(vm)
    ChoiceRow(
        "Open as",
        listOf(RunMode.APP to "App", RunMode.HOME_APP to "Home app"),
        s.runMode,
        description = when (s.runMode) {
            RunMode.APP -> "Open Deck from your app list, like any other app."
            RunMode.HOME_APP -> "Deck replaces your home screen and opens with the home button."
        },
    ) {
        vm.updateSettings(vm.settings.copy(runMode = it))
        homeRole(it)
    }
    if (s.runMode == RunMode.HOME_APP) SetupRow(
        Res.drawable.ic_home_app_logo, "Default home app", vm.access.isHome,
        "The home button opens Deck.",
    ) { homeRole(RunMode.HOME_APP) }
}

/** Android permissions: all of them, or just [only]. */
@Composable
fun PermissionsGroup(vm: MainViewModel, only: Set<Grant>? = null) {
    val context = LocalContext.current
    val a = vm.access
    val scope = rememberCoroutineScope()
    fun refresh() = Access.refresh(context)
    fun open(intent: Intent, fallback: Intent? = null) {
        val ok = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!ok && fallback != null) runCatching { context.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context))
    fun shows(g: Grant) = only == null || g in only

    // Runtime permissions: Android's own prompt. Once it has been refused for good, the prompt no
    // longer shows, so the row opens App info instead.
    fun refusedForGood(p: String) = (context as? Activity)?.shouldShowRequestPermissionRationale(p) == false
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        refresh()
        if (result.values.any { !it } && result.keys.all(::refusedForGood)) open(appInfo)
    }

    Group("Permissions") {
        // With Shizuku or root, the rows below can all be allowed in one go. Always shown, so it's
        // clear what a shell would do; it's off once everything is allowed, or without a shell.
        val via = if (a.root) "root" else if (a.shell) "Shizuku" else null
        val done = !a.missingGrants
        SettingRow(
            if (done) "All permissions are set up" else "Allow all permissions",
            description = when {
                done -> null
                via != null -> "Uses $via."
                else -> "Needs Shizuku or root."
            },
            enabled = !done && via != null,
            onClick = { scope.launch { Shell.grantMissing(context) } },
        ) {
            val c = MaterialTheme.colorScheme
            if (done) Ico(Res.drawable.ic_check, tint = c.primary)
            else if (via != null) Text("Allow", style = MaterialTheme.typography.bodyLarge, color = c.primary)
        }
        if (shows(Grant.NOTIFICATIONS)) SetupRow(
            Res.drawable.ic_g_notifications, "Notification access", a.notifications,
            "Notifications panel, song details in Media widgets, and Do not disturb.",
        ) {
            open(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NotificationService.component(context).flattenToString()),
                fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            )
        }
        if (shows(Grant.ACCESSIBILITY)) SetupRow(
            Res.drawable.ic_g_lock, "Accessibility", a.accessibility,
            "Lock the screen, power menu, recent apps and Home button shortcuts. Never reads the screen.",
        ) { open(accessibilitySettings(context)) }
        // Android 13+ blocks the two above for apps installed from a file, until this is allowed.
        val blocked = (shows(Grant.NOTIFICATIONS) && !a.notifications) || (shows(Grant.ACCESSIBILITY) && !a.accessibility)
        if (a.sideloaded && blocked) SetupRow(
            Res.drawable.ic_info, "Allow restricted settings", null,
            "If Android says a setting is restricted, open App info, then ⋮, and allow restricted settings.",
        ) { open(appInfo) }
        if (shows(Grant.WRITE_SETTINGS)) SetupRow(
            Res.drawable.ic_brightness_6, "Modify system settings", a.writeSettings,
            "Change the brightness.",
        ) { open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, packageUri(context))) }
        if (shows(Grant.USAGE)) SetupRow(
            Res.drawable.ic_sort, "Usage access", a.usage,
            "Sort apps by most used.",
        ) { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, packageUri(context)), fallback = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        if (shows(Grant.PHOTOS)) SetupRow(
            Res.drawable.ic_g_image, "Photos", a.photos,
            "Show screenshots in Gallery.",
        ) { ask.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES)) }
        if (shows(Grant.MANAGE_MEDIA) && a.photos) SetupRow(
            Res.drawable.ic_delete, "Media management", a.manageMedia,
            "Easily delete photos in Gallery.",
        ) { open(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, packageUri(context))) }
        if (shows(Grant.BLUETOOTH)) SetupRow(
            Res.drawable.ic_bluetooth, "Bluetooth", a.bluetooth,
            "Show connected Bluetooth devices.",
        ) { ask.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT)) }
        // A shell reads the Wi-Fi name without location access.
        if (shows(Grant.LOCATION) && !a.shell) SetupRow(
            Res.drawable.ic_wifi, "Location", a.location,
            "Show the Wi-Fi network's name. Android only shares it with apps that have location access.",
        ) { ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    }
}

/**
 * Shizuku: adb-level access without root. Each tap takes the next step: get Shizuku, open it to
 * start it, then allow Deck in Shizuku's prompt.
 */
@Composable
private fun ShizukuRow(vm: MainViewModel) {
    val context = LocalContext.current
    val status = vm.access.shizuku
    SetupRow(
        Res.drawable.ic_g_terminal, "Shizuku", status == ShizukuStatus.READY,
        "Most features, without root.",
        missing = when (status) {
            ShizukuStatus.MISSING -> "Get"
            ShizukuStatus.STOPPED -> "Start"
            else -> "Allow"
        },
    ) {
        when (status) {
            ShizukuStatus.MISSING -> runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            ShizukuStatus.STOPPED -> context.packageManager.getLaunchIntentForPackage(ShizukuShell.PACKAGE)
                ?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            ShizukuStatus.DENIED -> ShizukuShell.request()
            ShizukuStatus.READY -> ShizukuShell.update()
        }
    }
}

private const val SHIZUKU_URL = "https://shizuku.rikka.app/"

/**
 * One kind of access. [on] null: a link with no status of its own. [icon] marks rows that open
 * Android settings (links); Root has none, since a tap asks su in Deck.
 */
@Composable
internal fun SetupRow(
    icon: DrawableResource?,
    title: String,
    on: Boolean?,
    description: String? = null,
    missing: String = "Allow",
    missingMuted: Boolean = false,
    onClick: () -> Unit,
) = SettingRow(title, description = description, icon = icon, onClick = onClick) {
    val c = MaterialTheme.colorScheme
    when (on) {
        true -> Ico(Res.drawable.ic_check, tint = c.primary)
        false -> Text(missing, style = MaterialTheme.typography.bodyLarge, color = if (missingMuted) c.onSurfaceVariant else c.primary)
        null -> {}
    }
}

/** The current [AccessLevel]: its name, and a meter with one step per level. */
@Composable
private fun LevelBar(level: AccessLevel) {
    val c = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(level.label, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
        for (l in SHOWN_LEVELS) Box(
            Modifier
                .size(width = 24.dp, height = 8.dp)
                .clip(CircleShape)
                .background(if (l <= level) c.primary else c.outlineVariant),
        )
    }
}

/** [AccessLevel.SYSTEM] isn't reachable yet, so it isn't shown. */
private val SHOWN_LEVELS = AccessLevel.entries - AccessLevel.SYSTEM

private fun packageUri(context: Context) = Uri.parse("package:${context.packageName}")

/** Accessibility settings, scrolled to and highlighting Deck's service where the Settings app supports it. */
private fun accessibilitySettings(context: Context): Intent {
    val key = DeckAccessibility.component(context).flattenToString()
    return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .putExtra(":settings:fragment_args_key", key)
        .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", key) })
}
