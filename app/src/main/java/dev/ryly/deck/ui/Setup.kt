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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.res.*
import dev.ryly.deck.sys.Access
import dev.ryly.deck.sys.DeckAccessibility
import dev.ryly.deck.sys.NotificationService
import dev.ryly.deck.sys.Root
import dev.ryly.deck.sys.Shell
import dev.ryly.deck.sys.ShizukuShell
import dev.ryly.deck.sys.ShizukuStatus
import dev.ryly.deck.ui.common.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource

/**
 * Settings → Setup: each kind of access Deck can use, what it turns on, and whether this device
 * has it. Each row opens the Android screen that grants it; [Access] re-reads everything when
 * Deck comes back to the front, so the status updates on return.
 */
@Composable
fun SetupSection(vm: MainViewModel) {
    val context = LocalContext.current
    val a = vm.access
    val scope = rememberCoroutineScope()
    fun refresh() = Access.refresh(context)
    fun open(intent: Intent, fallback: Intent? = null) {
        val ok = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!ok && fallback != null) runCatching { context.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context))

    // Runtime permissions: Android's own prompt. Once it has been refused for good, the prompt no
    // longer shows, so the row opens App info instead.
    fun refusedForGood(p: String) = (context as? Activity)?.shouldShowRequestPermissionRationale(p) == false
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        refresh()
        if (result.values.any { !it } && result.keys.all(::refusedForGood)) open(appInfo)
    }
    val askHome = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    Group("Home") {
        SetupRow(
            Res.drawable.ic_home_app_logo, "Default home app", a.isHome,
            "The home button opens Deck.",
        ) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                askHome.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
            } else open(AppRepository.HOME_SETTINGS)
        }
    }

    Group("Permissions") {
        SetupRow(
            Res.drawable.ic_g_notifications, "Notification access", a.notifications,
            "Notifications panel, song details in Media widgets, and Do not disturb.",
        ) {
            open(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NotificationService.component(context).flattenToString()),
                fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            )
        }
        SetupRow(
            Res.drawable.ic_g_lock, "Accessibility", a.accessibility,
            "Lock the screen, and open the power menu and Android's recent apps. Deck never reads the screen.",
        ) { open(accessibilitySettings(context)) }
        // Android 13+ blocks the two above for apps installed from a file, until this is allowed.
        if (a.sideloaded && (!a.notifications || !a.accessibility)) SetupRow(
            Res.drawable.ic_info, "Allow restricted settings", null,
            "If Android says a setting is restricted, open App info, then ⋮, and allow restricted settings.",
        ) { open(appInfo) }
        SetupRow(
            Res.drawable.ic_brightness_6, "Modify system settings", a.writeSettings,
            "Change the brightness.",
        ) { open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, packageUri(context))) }
        SetupRow(
            Res.drawable.ic_sort, "Usage access", a.usage,
            "Sort apps by most used.",
        ) { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, packageUri(context)), fallback = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        SetupRow(
            Res.drawable.ic_g_image, "Photos", a.photos,
            "Show screenshots in Gallery.",
        ) { ask.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES)) }
        if (a.photos) SetupRow(
            Res.drawable.ic_delete, "Media management", a.manageMedia,
            "Delete photos in Gallery without Android asking again.",
        ) { open(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, packageUri(context))) }
        SetupRow(
            Res.drawable.ic_bluetooth, "Bluetooth", a.bluetooth,
            "Show connected Bluetooth devices.",
        ) { ask.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT)) }
        // A shell reads the Wi-Fi name without location access.
        if (!a.shell) SetupRow(
            Res.drawable.ic_wifi, "Location", a.location,
            "Show the Wi-Fi network's name. Android only shares it with apps that have location access.",
        ) { ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    }

    Group("Full access") {
        // Root already covers everything Shizuku would.
        if (!a.root) ShizukuRow(vm)
        // Asks su only on a tap, which shows the root manager's prompt; it's never asked unprompted.
        val su = remember { Root.installed() }
        SetupRow(
            null, "Root", a.root,
            "Everything, including App switcher previews.",
            missing = if (su) "Grant" else "Not found",
            missingMuted = !su,
        ) {
            scope.launch { if (Access.probeRoot(context)) Shell.grantMissing(context) }
        }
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
        "Turn Wi-Fi and Bluetooth on and off, Vibration, Restart, Power off and the App switcher, without root.",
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
private fun SetupRow(
    icon: DrawableResource?,
    title: String,
    on: Boolean?,
    description: String,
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

private fun packageUri(context: Context) = Uri.parse("package:${context.packageName}")

/** Accessibility settings, scrolled to and highlighting Deck's service where the Settings app supports it. */
private fun accessibilitySettings(context: Context): Intent {
    val key = DeckAccessibility.component(context).flattenToString()
    return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .putExtra(":settings:fragment_args_key", key)
        .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", key) })
}
