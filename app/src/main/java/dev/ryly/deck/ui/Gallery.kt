package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.data.Photo
import dev.ryly.deck.data.PhotoRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val GALLERY_COLUMNS = 5

/** Screenshots and saved images, newest first, with an album filter and a full-screen viewer. */
@Composable
fun GalleryScreen(vm: MainViewModel) {
    // null = every visible album.
    var album by remember { mutableStateOf<String?>(null) }
    val all = vm.galleryPhotos
    val photos = remember(all, album) { if (album == null) all else all.filter { it.album == album } }
    var viewing by remember { mutableStateOf<Int?>(null) }
    var lastViewed by remember { mutableIntStateOf(0) }
    // Bumped when the viewer closes, so the grid focuses the photo that was showing.
    var returnTick by remember { mutableIntStateOf(0) }
    viewing?.let { lastViewed = it }

    // Selection mode: null when off. Long press (A or touch) turns it on.
    var selected by remember { mutableStateOf<Set<Long>?>(null) }

    val menus = rememberDropdownHost()
    BackHandler {
        when {
            menus.isOpen -> menus.close()
            viewing != null -> { viewing = null; returnTick++ }
            selected != null -> selected = null
            else -> vm.galleryOpen = false
        }
    }
    LaunchedEffect(album) { viewing = null; selected = null }
    // The first time Gallery has images to show, it asks which albums to show them from.
    val access = vm.photos.hasAccess()
    LaunchedEffect(access, vm.photoList.isEmpty()) {
        if (access && vm.photoList.isNotEmpty() && !vm.settings.galleryAsked) {
            vm.updateSettings(vm.settings.copy(galleryAsked = true))
            vm.panel = dev.ryly.deck.Panel.GalleryAlbums
        }
    }
    LaunchedEffect(vm.photosDeleted) { selected = null }
    LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) viewing = null }
    fun confirmDelete(ids: Collection<Long>) {
        if (ids.isNotEmpty()) vm.panel = dev.ryly.deck.Panel.DeletePhotos(ids.toList())
    }
    // The photo with gamepad focus in the grid, for X without a selection.
    var focusedId by remember { mutableStateOf<Long?>(null) }
    // X: the photo in the viewer, else the selection, else the focused photo.
    LaunchedEffect(vm.galleryDeleteTick) {
        if (vm.galleryDeleteTick == 0) return@LaunchedEffect
        when {
            viewing != null -> photos.getOrNull(lastViewed)?.let { confirmDelete(listOf(it.id)) }
            !selected.isNullOrEmpty() -> confirmDelete(selected.orEmpty())
            else -> focusedId?.let { confirmDelete(listOf(it)) }
        }
    }

    // Android's delete request needs an activity; with Manage media it finishes without showing anything.
    val delete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        vm.onDeleteResult(it.resultCode == android.app.Activity.RESULT_OK)
    }
    LaunchedEffect(vm.deleteRequest) {
        val req = vm.deleteRequest ?: return@LaunchedEffect
        runCatching { delete.launch(IntentSenderRequest.Builder(req).build()) }.onFailure { vm.onDeleteResult(false) }
    }

    val headerFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val c = MaterialTheme.colorScheme

    Box(Modifier.fillMaxSize().background(c.background).dropdownRoot(menus)) {
        FocusLayer(blocked = viewing != null || menus.isOpen, Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = LocalEdge.current.h(APP_GRID_SIDE_PADDING), end = LocalEdge.current.h(APP_GRID_SIDE_PADDING), top = LocalEdge.current.v(24.dp), bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        FilledTonalIconButton(
                            onClick = { if (selected != null) selected = null else vm.galleryOpen = false },
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.size(44.dp).noFocus().focusProperties { canFocus = false },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = c.surfaceContainer,
                                contentColor = c.onSurface,
                            ),
                        ) { Ico(if (selected != null) Res.drawable.ic_close else Res.drawable.ic_arrow_back, size = 20.dp) }
                        selected?.let { sel ->
                            Text(
                                "${sel.size}", style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(start = 16.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    // Touch only: the gamepad deletes with X.
                    if (selected != null) {
                        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                            FilledTonalIconButton(
                                onClick = { confirmDelete(selected.orEmpty()) },
                                enabled = !selected.isNullOrEmpty(),
                                shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier.size(44.dp).noFocus().focusProperties { canFocus = false },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = c.errorContainer,
                                    contentColor = c.onErrorContainer,
                                ),
                            ) { Ico(Res.drawable.ic_delete, size = 20.dp) }
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    val albums = remember(all) { PhotoRepository.albums(all) }
                    val keys = listOf<String?>(null) + albums.map { it.key }
                    menus.Trigger(
                        icon = Res.drawable.ic_filter_list,
                        label = album?.let(PhotoRepository::albumName) ?: "All",
                        active = album != null,
                        options = listOf(DropdownOption("All")) + albums.map { DropdownOption(it.name) },
                        selected = keys.indexOf(album).coerceAtLeast(0),
                        modifier = Modifier
                            .focusRequester(headerFocus)
                            .focusProperties {
                                down = gridFocus
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                up = FocusRequester.Cancel
                            },
                    ) { i -> album = keys[i] }
                }

                when {
                    !access -> AccessPrompt(vm)
                    photos.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Ico(Res.drawable.ic_g_image, Modifier.alpha(0.3f), size = 56.dp)
                    }
                    else -> PhotoGrid(
                        vm, photos, gridFocus, returnTick, lastViewed, album,
                        selected = selected,
                        onSelect = { selected = it },
                        onFocusPhoto = { focusedId = it },
                        onTopEdge = { runCatching { headerFocus.requestFocus() } },
                    ) { viewing = it }
                }
            }
        }

        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            viewing != null,
            enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f) + fadeIn(motion.defaultEffectsSpec()),
            exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f) + fadeOut(motion.fastEffectsSpec()),
        ) {
            FocusLayer(blocked = viewing == null, Modifier.fillMaxSize()) {
                PhotoViewer(vm, photos, lastViewed, onPage = { if (viewing != null) viewing = it }) {
                    viewing = null
                    returnTick++
                }
            }
        }

        DropdownOverlay(menus)
    }
}

/** Shown when Deck can't read images, which only happens when root didn't grant it. */
@Composable
private fun AccessPrompt(vm: MainViewModel) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPhotos() }
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Ico(Res.drawable.ic_g_image, Modifier.alpha(0.3f), size = 56.dp)
        Spacer(Modifier.size(20.dp))
        Button(
            onClick = { ask.launch(Manifest.permission.READ_MEDIA_IMAGES) },
            modifier = Modifier.focusRequester(autoFocus()),
        ) { Text("Allow access to photos") }
    }
}

@Composable
private fun PhotoGrid(
    vm: MainViewModel,
    photos: List<Photo>,
    focus: FocusRequester,
    returnTick: Int,
    returnTo: Int,
    album: String?,
    selected: Set<Long>?,
    onSelect: (Set<Long>?) -> Unit,
    onFocusPhoto: (Long?) -> Unit,
    onTopEdge: () -> Unit,
    onOpen: (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val hold = remember { HoldA() }
    val sel by rememberUpdatedState(selected)
    val list by rememberUpdatedState(photos)
    /** A press without a hold or a move: toggles in selection mode, otherwise opens. */
    fun press(i: Int) {
        val s = sel
        val id = list[i].id
        if (s != null) onSelect(if (id in s) s - id else s + id) else onOpen(i)
    }
    /** A long press: turns selection mode on with this photo, or adds it. */
    fun longPress(i: Int) = onSelect(sel.orEmpty() + list[i].id)
    fun aKey(i: Int, e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        when (e.type) {
            KeyEventType.KeyDown -> {
                if (hold.down) return true
                hold.down = true; hold.anchor = i; hold.moved = false; hold.long = false
                hold.base = sel.orEmpty()
                hold.job = scope.launch {
                    delay(450)
                    if (hold.down && !hold.moved) { hold.long = true; longPress(i); hold.base = sel.orEmpty() + list[i].id }
                }
            }
            KeyEventType.KeyUp -> {
                hold.job?.cancel()
                if (hold.down && !hold.long && !hold.moved) press(i)
                hold.down = false
            }
        }
        return true
    }
    /** Moving while A is held selects every photo from where A went down to here. */
    fun holdMovedTo(i: Int) {
        if (!hold.down || i == hold.anchor) return
        hold.moved = true
        hold.job?.cancel()
        val (a, b) = minOf(hold.anchor, i) to maxOf(hold.anchor, i)
        onSelect(hold.base + (a..b).mapNotNull { list.getOrNull(it)?.id })
    }
    val state = rememberLazyGridState()
    val tiles = remember { HashMap<Int, FocusRequester>() }
    val first = remember { FocusRequester() }
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    // The photo the grid should focus: the last one viewed, or the last one focused.
    var target by remember { mutableIntStateOf(0) }
    // Back to the top for a new album, but not when photos are deleted (that would drop focus).
    LaunchedEffect(album) { target = 0; state.scrollToItem(0) }
    // Set while returning from the viewer, so whatever the d-pad focuses first can't replace the target.
    var returning by remember { mutableStateOf(false) }
    LaunchedEffect(returnTick) {
        if (returnTick == 0) return@LaunchedEffect
        target = returnTo
        returning = true
        // Only scroll when needed: scrolling away disposes the tile that still holds focus.
        if (state.layoutInfo.visibleItemsInfo.none { it.index == returnTo }) state.scrollToItem(returnTo)
    }
    // Focus the target whenever the gamepad takes over: on open (the newest photo), after closing
    // the viewer, and on the first d-pad press after touch, which otherwise leaves nothing focused.
    var hasFocus by remember { mutableStateOf(false) }
    // After a delete the focused tile may be gone: focus the photo now in its place.
    LaunchedEffect(vm.deleteFinished) {
        if (vm.deleteFinished == 0) return@LaunchedEffect
        target = target.coerceIn(0, maxOf(0, photos.lastIndex))
        returning = true
    }
    // Android's delete request briefly takes window focus, so wait for it to come back too.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(returnTick, keyboard, vm.deleteFinished, windowFocused) {
        if (!windowFocused) return@LaunchedEffect
        if (!keyboard) return@LaunchedEffect
        delay(100)
        if (hasFocus && !returning) return@LaunchedEffect
        if (state.layoutInfo.visibleItemsInfo.none { it.index == target }) { state.scrollToItem(target); delay(80) }
        runCatching { tiles[target]?.requestFocus() }
        returning = false
    }
    val thumbPx = with(LocalDensity.current) { 320.dp.roundToPx() }
    LazyVerticalGrid(
        GridCells.Fixed(GALLERY_COLUMNS),
        state = state,
        modifier = Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus; if (!it.hasFocus) onFocusPhoto(null) }.focusRequester(focus).focusRestorer(first),
        contentPadding = PaddingValues(start = LocalEdge.current.h(APP_GRID_SIDE_PADDING), end = LocalEdge.current.h(APP_GRID_SIDE_PADDING), top = 8.dp, bottom = LocalEdge.current.v(32.dp)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(photos, key = { _, p -> p.id }) { i, p ->
            val r = if (i == 0) first else remember { FocusRequester() }
            tiles[i] = r
            PhotoTile(
                vm, p, thumbPx,
                Modifier
                    .focusRequester(r)
                    .onFocusChanged {
                        if (!it.isFocused) return@onFocusChanged
                        onFocusPhoto(p.id)
                        if (!returning) target = i
                        holdMovedTo(i)
                    }
                    .focusProperties { if (i < GALLERY_COLUMNS) up = FocusRequester.Cancel }
                    .onPreviewKeyEvent {
                        when (it.key) {
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> aKey(i, it)
                            Key.DirectionUp -> if (i < GALLERY_COLUMNS && it.type == KeyEventType.KeyDown) { onTopEdge(); true } else false
                            else -> false
                        }
                    },
                selected = selected?.let { p.id in it },
                onLongClick = { longPress(i) },
            ) { press(i) }
        }
    }
}

@Composable
private fun PhotoTile(
    vm: MainViewModel, p: Photo, px: Int, modifier: Modifier,
    /** null outside selection mode. */
    selected: Boolean?,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    // A thumbnail loaded before shows on the first frame; a new one fades in (LoadedImage).
    val load by produceState(vm.photos.cachedThumbnail(p)?.let { Load.Done(it) } ?: Load.Loading, p.id) {
        if (value is Load.Done) return@produceState
        val b = vm.photos.thumbnail(p, px)
        value = when {
            b != null -> Load.Done(b)
            !vm.photos.isSupported(p) -> { vm.dropPhoto(p.id); Load.Failed }
            else -> Load.Failed
        }
    }
    Box(
        modifier
            .aspectRatio(16f / 9f)
            .focusRing(focused, shape, gap = 3.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(interaction, ripple(), onLongClick = onLongClick, onClick = onClick),
    ) {
        LoadedImage(load, ContentScale.Crop)
        if (selected != null) {
            val c = MaterialTheme.colorScheme
            if (selected) Box(Modifier.fillMaxSize().border(4.dp, c.primary, shape).background(c.primary.copy(alpha = 0.18f)))
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (selected) c.primary else c.surfaceContainerHighest.copy(alpha = 0.6f))
                    .border(2.dp, if (selected) c.primary else c.onSurface, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) Ico(Res.drawable.ic_check, tint = c.onPrimary, size = 20.dp) }
        }
    }
}

/** One photo at a time, full screen. Left/Right or a swipe moves between photos; B or a tap goes back. */
@Composable
private fun PhotoViewer(
    vm: MainViewModel, photos: List<Photo>, start: Int,
    onPage: (Int) -> Unit, onClose: () -> Unit,
) {
    if (photos.isEmpty()) return
    val pager = rememberPagerState(initialPage = start.coerceIn(0, photos.lastIndex)) { photos.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { onPage(pager.currentPage) }
    val maxPx = LocalConfiguration.current.let { with(LocalDensity.current) { maxOf(it.screenWidthDp, it.screenHeightDp).dp.roundToPx() } }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(autoFocus(key = vm.deleteFinished to LocalWindowInfo.current.isWindowFocused))
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (it.key) {
                    Key.DirectionLeft -> { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) }; true }
                    Key.DirectionRight -> { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(photos.lastIndex)) }; true }
                    Key.DirectionUp, Key.DirectionDown -> true
                    else -> false
                }
            }
            // Focusable so it takes the d-pad; it shows no ring, as the photo itself is the only thing here.
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClose),
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { photos[it].id }, beyondViewportPageCount = 1) { i ->
            val p = photos[i]
            val load by produceState<Load>(Load.Loading, p.id) {
                value = vm.photos.full(p, maxPx)?.let { Load.Done(it) } ?: Load.Failed
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // The grid's thumbnail stands in until the full image fades in over it.
                if (load !is Load.Failed) vm.photos.cachedThumbnail(p)?.let { LoadedImage(Load.Done(it), ContentScale.Fit) }
                LoadedImage(load, ContentScale.Fit)
            }
        }
    }
}

private sealed interface Load {
    data object Loading : Load
    data class Done(val bitmap: Bitmap) : Load
    data object Failed : Load
}

/**
 * The image once loaded, or an error icon if it couldn't be. One that was ready on the first
 * frame shows at once; one that arrives later fades in.
 */
@Composable
private fun LoadedImage(load: Load, scale: ContentScale) {
    val shown = remember { Animatable(if (load is Load.Loading) 0f else 1f) }
    val spec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    LaunchedEffect(load is Load.Loading) { if (load !is Load.Loading) shown.animateTo(1f, spec) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }, contentAlignment = Alignment.Center) { LoadedContent(load, scale) }
}

@Composable
private fun LoadedContent(load: Load, scale: ContentScale) {
    when (load) {
        is Load.Done -> Image(remember(load.bitmap) { load.bitmap.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = scale)
        Load.Failed -> Ico(Res.drawable.ic_g_warning, Modifier.alpha(0.4f), size = 40.dp)
        Load.Loading -> {}
    }
}

/** Where A went down in the grid, so holding it and moving selects a range. */
private class HoldA {
    var down = false
    var anchor = -1
    var moved = false
    var long = false
    var base: Set<Long> = emptySet()
    var job: kotlinx.coroutines.Job? = null
}
