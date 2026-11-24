package dev.ryly.deck.sys

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Process
import android.provider.MediaStore
import android.provider.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * How much of the system Deck can reach, shown at the top of Setup. Each level includes the
 * ones before it; [AccessState.level] picks the highest one this device has.
 */
enum class AccessLevel(val label: String) {
    /** A normal app: only the permissions Android lets anyone allow. */
    STOCK("Stock"),
    /** Adb-level shell through Shizuku, without root. */
    SHIZUKU("Shizuku (ADB)"),
    ROOT("Root"),
    /**
     * Planned, not reachable yet: Deck set as the system's launcher and recents provider, so it
     * runs the whole shell (App switcher, navigation, notifications and Quick Settings).
     */
    SYSTEM("System"),
}

/**
 * What this device lets Deck do. Deck runs on stock devices with no special access, and each
 * grant below turns more features on. Features ask the getters at the bottom, never the grants
 * directly, so the route to each one (shell, accessibility, a permission, a fallback) lives here.
 */
data class AccessState(
    /** `su` works for Deck. Cached across starts, confirmed at start ([Access.verifyRoot]), and asked for in Setup. */
    val root: Boolean = false,
    /** Shizuku (adb-level shell without root): installed, running, and allowed Deck to use it. */
    val shizuku: ShizukuStatus = ShizukuStatus.MISSING,
    /** Deck's accessibility service is on (lock screen, power menu, Quick Settings, recents). */
    val accessibility: Boolean = false,
    val notifications: Boolean = false,
    val usage: Boolean = false,
    val writeSettings: Boolean = false,
    val photos: Boolean = false,
    val manageMedia: Boolean = false,
    val bluetooth: Boolean = false,
    val location: Boolean = false,
    val isHome: Boolean = false,
    /**
     * Installed from a file, not an app store. Android 13+ then blocks Notification access and
     * Accessibility until "Allow restricted settings" is turned on in App info.
     */
    val sideloaded: Boolean = false,
) {
    /** Some way to run shell commands as a privileged user. */
    val shell: Boolean get() = root || shizuku == ShizukuStatus.READY

    val level: AccessLevel get() = when {
        root -> AccessLevel.ROOT
        shizuku == ShizukuStatus.READY -> AccessLevel.SHIZUKU
        else -> AccessLevel.STOCK
    }

    /** Some permission a shell can allow for Deck is still missing ([Shell.grantMissing]). */
    val missingGrants: Boolean get() = !(notifications && accessibility && usage && writeSettings && photos && manageMedia && bluetooth)

    /** Lock the screen (Sleep, "Turn off by: Lock", Lock after). */
    val canLock: Boolean get() = shell || accessibility
    /** Restart and power off directly. Without it, Power opens Android's power menu if it can. */
    val canReboot: Boolean get() = shell
    val canPowerMenu: Boolean get() = canReboot || accessibility
    /** Turn Wi-Fi and Bluetooth on and off. Without it, their toggles open Android's settings. */
    val canToggleRadios: Boolean get() = shell
    /** Ring and notification vibration: a hidden system setting only a shell can write. */
    val canSetVibration: Boolean get() = shell
    val canSetDnd: Boolean get() = shell || notifications
    /** Deck's own App switcher: running apps, closing them, memory. Previews need root. */
    val ownSwitcher: Boolean get() = shell
    val switcherPreviews: Boolean get() = root
    /** Some App switcher: Deck's own, or Android's recents through accessibility. */
    val hasSwitcher: Boolean get() = ownSwitcher || accessibility
    val canSetBrightness: Boolean get() = writeSettings
    val mediaInfo: Boolean get() = notifications

    /** What's granted, for bug reports. */
    fun summary(): String = listOfNotNull(
        "root".takeIf { root }, "shizuku".takeIf { shizuku == ShizukuStatus.READY }, "accessibility".takeIf { accessibility },
        "notifications".takeIf { notifications }, "usage".takeIf { usage }, "write-settings".takeIf { writeSettings },
        "photos".takeIf { photos }, "manage-media".takeIf { manageMedia }, "bluetooth".takeIf { bluetooth },
        "location".takeIf { location }, "sideloaded".takeIf { sideloaded },
    ).joinToString(", ").ifEmpty { "none" }
}

object Access {
    private val _state = MutableStateFlow(AccessState())
    val state: StateFlow<AccessState> = _state
    val now: AccessState get() = _state.value

    private const val PREFS = "access"

    /** Starts from the last known root result so root features don't flicker off while [probeRoot] runs. */
    fun init(context: Context) {
        val cached = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("root", false)
        val source = runCatching { context.packageManager.getInstallSourceInfo(context.packageName).packageSource }
            .getOrDefault(PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED)
        val sideloaded = source == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE || source == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE
        _state.value = read(context, _state.value.copy(root = cached, sideloaded = sideloaded))
    }

    /** Re-reads every grant. Cheap; call it whenever Deck comes back to the front. */
    fun refresh(context: Context) {
        _state.value = read(context, _state.value)
        ShizukuShell.update()
    }

    /** Checks whether `su` works, without blocking the caller. Runs a process: not on every resume. */
    suspend fun probeRoot(context: Context): Boolean {
        val ok = Root.check()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("root", ok).apply()
        _state.value = _state.value.copy(root = ok)
        return ok
    }

    /**
     * At start: confirms that root found before still works, so a later refusal turns root
     * features off. `su` may not be ready right after boot, so it tries a few times before
     * giving up. Without root before, it only checks on a first start: asking again on every
     * start would show the root manager's prompt each time. Setup's Root row asks on demand.
     */
    suspend fun verifyRoot(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!now.root) return if (prefs.contains("root")) false else probeRoot(context)
        repeat(ROOT_RETRIES) {
            if (Root.check()) return true
            delay(ROOT_RETRY_MS)
        }
        return probeRoot(context)
    }

    private const val ROOT_RETRIES = 2
    private const val ROOT_RETRY_MS = 10_000L

    fun setShizuku(status: ShizukuStatus) {
        if (_state.value.shizuku != status) _state.value = _state.value.copy(shizuku = status)
    }

    private fun read(context: Context, prev: AccessState): AccessState {
        fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        return prev.copy(
            accessibility = DeckAccessibility.isOn(context),
            notifications = NotificationService.hasAccess(context),
            usage = hasUsageAccess(context),
            writeSettings = Settings.System.canWrite(context),
            photos = granted(Manifest.permission.READ_MEDIA_IMAGES),
            manageMedia = runCatching { MediaStore.canManageMedia(context) }.getOrDefault(false),
            bluetooth = granted(Manifest.permission.BLUETOOTH_CONNECT),
            location = granted(Manifest.permission.ACCESS_FINE_LOCATION),
            isHome = runCatching {
                context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
            }.getOrDefault(false),
        )
    }

    fun hasUsageAccess(context: Context): Boolean = runCatching {
        context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** Do not disturb access: granted with Notification access, or on its own. */
    fun dndAccess(context: Context) = runCatching {
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
    }.getOrDefault(false)
}
