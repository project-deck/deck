package dev.ryly.deck.sys

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A notification button (reply actions with text input are left out). */
data class NotifAction(val title: String, val intent: PendingIntent)

/** One posted notification as shown in the notifications panel. */
data class Notif(
    val key: String,
    val pkg: String,
    val app: String,
    val icon: Drawable?,
    val title: String,
    val text: String,
    val time: Long,
    val clearable: Boolean,
    val intent: PendingIntent?,
    val autoCancel: Boolean,
    val actions: List<NotifAction> = emptyList(),
)

/**
 * Mirrors the system's notifications into [items]. Access is granted through root
 * (`cmd notification allow_listener`, see [Root.ensurePermissions]); without it the list stays empty.
 */
class NotificationService : NotificationListenerService() {
    override fun onListenerConnected() { instance = this; refresh() }
    override fun onListenerDisconnected() { if (instance === this) instance = null; _items.value = emptyList() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) = refresh()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = refresh()
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    private fun refresh() {
        val list = runCatching { activeNotifications }.getOrNull() ?: return
        val pm = packageManager
        val labels = HashMap<String, Pair<String, Drawable?>>()
        _items.value = list
            .filter { keep(it) }
            .sortedByDescending { it.postTime }
            .map { sbn ->
                val n = sbn.notification
                val e = n.extras
                val (app, appIcon) = labels.getOrPut(sbn.packageName) {
                    runCatching {
                        val ai = pm.getApplicationInfo(sbn.packageName, 0)
                        pm.getApplicationLabel(ai).toString() to pm.getApplicationIcon(ai)
                    }.getOrDefault(sbn.packageName to null)
                }
                Notif(
                    key = sbn.key,
                    pkg = sbn.packageName,
                    app = app,
                    icon = appIcon,
                    title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                    text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))
                        ?.toString().orEmpty(),
                    time = sbn.postTime,
                    clearable = sbn.isClearable,
                    intent = n.contentIntent,
                    autoCancel = n.flags and Notification.FLAG_AUTO_CANCEL != 0,
                    actions = n.actions.orEmpty()
                        .filter { a -> a.actionIntent != null && a.remoteInputs.isNullOrEmpty() && !a.title.isNullOrBlank() }
                        .map { a -> NotifAction(a.title.toString(), a.actionIntent) },
                )
            }
    }

    private fun keep(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (sbn.packageName == packageName) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        // Ongoing ones (media, downloads, foreground services) aren't news; the switcher covers them.
        if (sbn.isOngoing) return false
        val e = n.extras
        return !e.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank() || !e.getCharSequence(Notification.EXTRA_TEXT).isNullOrBlank()
    }

    companion object {
        private val _items = MutableStateFlow<List<Notif>>(emptyList())
        val items: StateFlow<List<Notif>> = _items
        @Volatile private var instance: NotificationService? = null

        fun component(context: Context) = ComponentName(context, NotificationService::class.java)

        fun hasAccess(context: Context) = runCatching {
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))
        }.getOrDefault(false)

        fun dismiss(n: Notif) {
            _items.value = _items.value.filterNot { it.key == n.key }
            runCatching { instance?.cancelNotification(n.key) }
        }

        fun dismissAll() {
            _items.value = _items.value.filterNot { it.clearable }
            runCatching { instance?.cancelAllNotifications() }
        }

        /** Opens the notification's target; best effort. */
        fun open(n: Notif) {
            n.intent?.let(::send)
            if (n.autoCancel && n.clearable) dismiss(n)
        }

        /** Fires one of the notification's buttons; best effort. */
        fun runAction(a: NotifAction) = send(a.intent)

        private fun send(pi: PendingIntent) = runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(null, 0, null, null, null, null, opts.toBundle())
            } else pi.send()
        }
    }
}
