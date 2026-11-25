package dev.ryly.deck.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import kotlinx.coroutines.withTimeoutOrNull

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
    /** Bumped each time a fresh scan replaces [items], so the UI can snap without animating a reorder. */
    var listVersion by mutableIntStateOf(0); private set
    /** Task id of the currently visible foreground app from the last scan, or null when Deck is in front. */
    var foregroundTaskId: Int? = null; private set
    val settings: Settings get() = settingsOf()

    /** It shows app previews: this device can read them and they're turned on. */
    val previews: Boolean get() = accessOf().switcherPreviews && settings.switcherPreviews

    /** Scan of running apps/memory only (separate from [previewJob] so previews never block a new scan). */
    private var listJob: Job? = null
    private var previewJob: Job? = null
    private var openJob: Job? = null
    /** Done once the list from the [listJob] running now is in [items] (previews may still load). */
    private var listDone = CompletableDeferred(Unit)
    /** When the last list came in (uptime ms); reset on close so the next open always scans fresh. */
    private var loadedAt = 0L
    /** Packages closed by the user while a scan was in flight, so the scan won't resurrect them. */
    private val closedDuringLoad = HashSet<String>()
    /** Live screen capture of the foreground task for the current open; disk snapshots must not overwrite it. */
    private var livePreview: Pair<Int, Bitmap>? = null

    /** Drops a load started by a Home swipe that didn't open the switcher. */
    fun cancel() {
        if (open) return
        listJob?.cancel()
        previewJob?.cancel()
        openJob?.cancel()
        loadedAt = 0L
    }

    /** Stops background preview work and marks the list stale once the switcher closes. */
    fun onClosed() {
        previewJob?.cancel()
        openJob?.cancel()
        loadedAt = 0L
        livePreview = null
        closedDuringLoad.clear()
    }

    /** Frees the previews while it's closed; they load again when it opens. */
    fun dropPreviews() {
        if (!open) {
            previewJob?.cancel()
            livePreview = null
            items = items.map { it.copy(preview = null) }
        }
    }

    /** Removes [pkgs] immediately (user closed them) and keeps an in-flight scan from putting them back. */
    fun removeApps(pkgs: Set<String>) {
        if (listJob?.isActive == true) closedDuringLoad.addAll(pkgs)
        items = items.filterNot { it.pkg in pkgs }
    }

    /** Sets the live foreground capture for [taskId], keeping it ahead of any older disk snapshot. */
    fun setLivePreview(taskId: Int, bmp: Bitmap) {
        livePreview = taskId to bmp
        items = items.map { if (it.taskId == taskId) it.copy(preview = bmp) else it }
    }

    /** Waits for the list being loaded now, if any. */
    suspend fun awaitList() = listDone.await()

    /** Starts a fresh scan and opens once it finishes (or [waitMs] passes), so cards don't jump after opening. */
    fun openAfterLoad(waitMs: Long = 800L) {
        if (!accessOf().ownSwitcher) return
        load(open = false)
        openJob?.cancel()
        openJob = scope.launch {
            withTimeoutOrNull(waitMs) { awaitList() }
            open = true
        }
    }

    /**
     * Loads the apps; a Home swipe or a first Home button press starts this before the switcher
     * opens. [open] opens it at once (used mid-swipe). A list scan already running, or one that
     * just finished before this open, isn't started again.
     */
    fun load(open: Boolean = false) {
        if (!accessOf().ownSwitcher) return
        if (open) this.open = true
        if (listJob?.isActive == true || (loadedAt > 0L && android.os.SystemClock.uptimeMillis() - loadedAt < FRESH_MS)) return
        previewJob?.cancel()
        closedDuringLoad.clear()
        if (memory.totalKb <= 1L) {
            val (t, a) = SwitcherRepository.readMemoryInfo(context)
            memory = SwitcherMemory(totalKb = t, availKb = a)
        }
        val done = CompletableDeferred<Unit>()
        listDone = done
        listJob = scope.launch {
            val snap = try { SwitcherRepository.load(context) } catch (e: Throwable) { done.complete(Unit); throw e }
            val live = livePreview
            // Keep previews already shown for the same task id until fresh ones load, so cards don't blink.
            val shown = items.mapNotNull { a -> a.taskId?.let { id -> a.preview?.let { id to it } } }.toMap()
            val fresh = snap.apps
                .filterNot { it.pkg in closedDuringLoad }
                .map { a ->
                    val bmp = when {
                        live != null && a.taskId == live.first -> live.second
                        else -> a.taskId?.let(shown::get)
                    }
                    if (bmp != null) a.copy(preview = bmp) else a
                }
            closedDuringLoad.clear()
            items = fresh
            memory = snap.memory
            foregroundTaskId = snap.foregroundTaskId
            loadedAt = android.os.SystemClock.uptimeMillis()
            listVersion++
            done.complete(Unit)
            if (!previews) return@launch
            previewJob = scope.launch {
                for (app in fresh) {
                    val tid = app.taskId ?: continue
                    if (livePreview?.first == tid) continue
                    val bmp = SwitcherRepository.loadPreview(tid) ?: continue
                    if (livePreview?.first == tid) continue
                    items = items.map { if (it.taskId == tid) it.copy(preview = bmp) else it }
                }
            }
        }
    }

    private companion object {
        const val FRESH_MS = 1_000L
    }
}
