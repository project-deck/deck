package dev.ryly.deck.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.ryly.deck.update.Product
import dev.ryly.deck.update.Updater

/**
 * DeckTV's updates (shared/core `update/Updater.kt`). Only release builds check
 * ([BuildConfig.UPDATES]): on their own at most every 12 hours when Home comes to the front, or
 * from Settings › About. Installing is a tap; DeckTV is stopped as it updates, and opens again.
 *
 * The TV has no root, so Android asks once to let DeckTV install apps; after that it updates
 * without asking.
 */
object TvUpdates {
    @Volatile private var updater: Updater? = null

    fun get(context: Context): Updater = updater ?: synchronized(this) {
        updater ?: Updater(
            context,
            enabled = BuildConfig.UPDATES,
            apps = mapOf(Product.TV to context.packageName),
            receiver = UpdateReceiver::class.java,
        ).also { updater = it }
    }
}

/** Passes the installer's answers to [TvUpdates], and opens DeckTV again after it updated itself. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Updater.onReplaced(context, Intent(context, MainActivity::class.java))
        } else {
            TvUpdates.get(context).onStatus(intent)
        }
    }
}
