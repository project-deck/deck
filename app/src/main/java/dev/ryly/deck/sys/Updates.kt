package dev.ryly.deck.sys

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.ryly.deck.BuildConfig
import dev.ryly.deck.update.AppRelease
import dev.ryly.deck.update.Product
import dev.ryly.deck.update.Updater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Deck's updates, and Deck Keyboard's when it's installed (shared/core `update/Updater.kt`). Only
 * release builds update anything ([BuildConfig.UPDATES]).
 *
 * Checks happen on their own at most every [Updater.CHECK_EVERY_MS] ([checkIfDue], when Deck comes
 * to the front), or from Settings › About. Installing is a tap, or by itself while docked and idle
 * when the user turned that on ([installWhenIdle]). Deck is installed last: it's stopped as it
 * updates, opens again (Updater.onReplaced), and its first start on the new version shows What's new.
 */
object Updates {
    private const val KEYBOARD = "dev.ryly.deck.keyboard"

    @Volatile private var updater: Updater? = null
    private val none = MutableStateFlow(Updater.State())
    private val nothingNew = MutableStateFlow(emptyList<AppRelease>())

    val enabled: Boolean get() = BuildConfig.UPDATES

    val state: StateFlow<Updater.State> get() = updater?.state ?: none

    /** The notes to show once after an update. */
    val whatsNew: StateFlow<List<AppRelease>> get() = updater?.whatsNew ?: nothingNew

    /** Reads the last check and works out What's new. Call at start. */
    fun init(context: Context): Updater = updater ?: synchronized(this) {
        updater ?: Updater(
            context,
            enabled = enabled,
            apps = mapOf(Product.DECK to context.packageName, Product.KEYBOARD to KEYBOARD),
            receiver = UpdateReceiver::class.java,
            prepare = { prepare(context.applicationContext) },
        ).also { updater = it }
    }

    fun whatsNewSeen() { updater?.whatsNewSeen() }
    fun currentNotes(): AppRelease? = updater?.currentNotes()

    /** When Deck comes to the front: Deck Keyboard may have been installed or updated meanwhile. */
    fun checkIfDue(context: Context, auto: Boolean) = init(context).run {
        refresh()
        checkIfDue(auto)
    }

    fun checkNow(context: Context) = init(context).checkNow()
    fun install(context: Context) = init(context).install()
    fun installWhenIdle(context: Context) = init(context).installWhenIdle()

    /**
     * With root or Shizuku, lets Deck install apps, so Android doesn't ask. Deck Keyboard's first
     * update from Deck still asks once when it was installed some other way: Android updates an
     * app without asking only for the app that installed it (and root can't change that one).
     */
    private suspend fun prepare(context: Context) {
        if (!Access.now.shell || context.packageManager.canRequestPackageInstalls()) return
        Shell.run("appops set ${context.packageName} REQUEST_INSTALL_PACKAGES allow")
    }
}

/** Passes the installer's answers to [Updates], and opens Deck again after it updated itself. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setClassName(context.packageName, "dev.ryly.deck.MainActivity")
            Updater.onReplaced(context, home)
        } else {
            Updates.init(context).onStatus(intent)
        }
    }
}
