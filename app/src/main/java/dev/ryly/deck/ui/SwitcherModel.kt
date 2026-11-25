package dev.ryly.deck.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ryly.deck.data.Settings
import dev.ryly.deck.data.SwitcherApp
import dev.ryly.deck.data.SwitcherMemory
import dev.ryly.deck.data.SwitcherRepository
import dev.ryly.deck.sys.AccessState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What one App switcher shows: the running apps and memory, and whether it's open. Home has one
 * (in MainViewModel), and so does the switcher drawn over other apps ([SwitcherOverlay]).
 */
class SwitcherModel(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settingsOf: () -> Settings,
    private val accessOf: () -> AccessState,
) {
    var open by mutableStateOf(false)
    var items by mutableStateOf<List<SwitcherApp>>(emptyList())
    var memory by mutableStateOf(SwitcherMemory())
    val settings: Settings get() = settingsOf()

    /** It shows app previews: this device can read them and they're turned on. */
    val previews: Boolean get() = accessOf().switcherPreviews && settings.switcherPreviews

    private var job: Job? = null
    /** Done once the list from the [job] running now is in [items] (previews may still load). */
    private var listDone = CompletableDeferred(Unit)
    /** When the last list came in (uptime ms): one this fresh isn't loaded again. */
    private var loadedAt = 0L

    /** Drops a load started by a Home swipe that didn't open the switcher. */
    fun cancel() { if (!open) job?.cancel() }

    /** Frees the previews while it's closed; they load again when it opens. */
    fun dropPreviews() { if (!open) items = items.map { it.copy(preview = null) } }

    /** Waits for the list being loaded now, if any. */
    suspend fun awaitList() = listDone.await()

    /**
     * Loads the apps; a Home swipe or a first Home button press starts this before the switcher
     * opens. [open] opens it at once with the last list, which the new one replaces when the shell
     * scan is done. A load already running, or a list from the last second, isn't started again.
     */
    fun load(open: Boolean = false) {
        if (!accessOf().ownSwitcher) return
        if (open) this.open = true
        if (job?.isActive == true || android.os.SystemClock.uptimeMillis() - loadedAt < FRESH_MS) return
        if (memory.totalKb <= 1L) {
            val (t, a) = SwitcherRepository.readMemoryInfo(context)
            memory = SwitcherMemory(totalKb = t, availKb = a)
        }
        val done = CompletableDeferred<Unit>()
        listDone = done
        job = scope.launch {
            val snap = try { SwitcherRepository.load(context) } catch (e: Throwable) { done.complete(Unit); throw e }
            // Keep the previews already shown until fresh ones load, so the cards don't blink.
            val shown = items.mapNotNull { a -> a.taskId?.let { id -> a.preview?.let { id to it } } }.toMap()
            items = snap.apps.map { a -> a.taskId?.let(shown::get)?.let { a.copy(preview = it) } ?: a }
            memory = snap.memory
            loadedAt = android.os.SystemClock.uptimeMillis()
            done.complete(Unit)
            if (!previews) return@launch
            for (app in snap.apps) {
                val tid = app.taskId ?: continue
                val bmp = SwitcherRepository.loadPreview(tid) ?: continue
                items = items.map { if (it.pkg == app.pkg) it.copy(preview = bmp) else it }
            }
        }
    }

    private companion object {
        const val FRESH_MS = 1_000L
    }
}
