package dev.ryly.deck.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.desktop.link.Paths
import dev.ryly.deck.desktop.sys.AppIcon
import dev.ryly.deck.desktop.sys.Platform
import dev.ryly.deck.desktop.sys.MacTray
import dev.ryly.deck.desktop.sys.NativeTray
import dev.ryly.deck.desktop.sys.SniTray
import dev.ryly.deck.desktop.sys.WinTray
import dev.ryly.deck.desktop.ui.AddDeckScreen
import dev.ryly.deck.desktop.ui.AddPluginDialog
import dev.ryly.deck.desktop.ui.AppNav
import dev.ryly.deck.desktop.ui.CommandsScreen
import dev.ryly.deck.desktop.ui.DEFAULT_LOOK
import dev.ryly.deck.desktop.ui.DeckTheme
import dev.ryly.deck.desktop.ui.EditorScreen
import dev.ryly.deck.desktop.ui.EditorState
import dev.ryly.deck.desktop.ui.IntegrationsScreen
import dev.ryly.deck.desktop.ui.LocalAppNav
import dev.ryly.deck.desktop.ui.OnboardingScreen
import dev.ryly.deck.desktop.ui.SettingsScreen
import dev.ryly.deck.desktop.ui.SetupDialog
import dev.ryly.deck.desktop.ui.Tab
import dev.ryly.deck.desktop.ui.TopBar
import dev.ryly.deck.protocol.DeckInfo
import dev.ryly.deck.protocol.toLook
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico

fun main(args: Array<String>) {
    // Started at login (or from a menu with --hidden): stay in the tray.
    val startHidden = "--hidden" in args
    // Dev aid: `--snapshot out.png` renders the window offscreen to a PNG every 2 s (no screen capture).
    // It shows no window and no tray icon: the real session isn't touched.
    val snapshot = args.indexOf("--snapshot").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    // Icons the deck's sources name that aren't bundled are downloaded once and kept here.
    dev.ryly.deck.ui.common.DynamicIcons.cacheDir = java.io.File(dev.ryly.deck.desktop.link.Paths.dir, "icons").path
    application {
        val scope = rememberCoroutineScope()
        val hub = remember { Hub(scope).also { it.start() } }
        var visible by remember { mutableStateOf(!startHidden) }
        // Bumped to show the window and bring it in front of other apps' windows.
        var front by remember { mutableStateOf(0) }
        fun show() { visible = true; front++ }
        // The deck screen the editor shows: the window is sized to fit it once per screen size.
        var fitFor by remember { mutableStateOf<DeckInfo?>(null) }
        var fitted by remember { mutableStateOf<Any?>(null) }
        fun quit() { hub.stop(); exitApplication() }

        if (snapshot != null) LaunchedEffect(Unit) {
            val input = args.indexOf("--snapshot-input").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
            while (true) {
                kotlinx.coroutines.delay(2000)
                // A scripted run waits for a deck (with its layout), then renders once: a long script
                // blocks this thread, and repeating it would starve the deck's connection.
                val ready = hub.decks.any { it.layout != null && it.info != null }
                if (input != null && !ready) continue
                runCatching { renderSnapshot(hub, snapshot, input) }.onFailure { it.printStackTrace() }
                if (input != null) { System.err.println("snapshot written: $snapshot"); break }
            }
        }

        // While the window is open, decks keep their widgets live for the editor. A snapshot run
        // draws the deck too.
        LaunchedEffect(visible) { hub.watching = visible || snapshot != null }

        // macOS: clicking the Dock icon brings the window back, and Quit (Cmd+Q, the Dock menu, logging
        // out) stops the hub first so held keys are let go.
        if (Platform.os == "macos" && snapshot == null) DisposableEffect(Unit) {
            runCatching {
                val d = java.awt.Desktop.getDesktop()
                if (d.isSupported(java.awt.Desktop.Action.APP_EVENT_REOPENED)) {
                    d.addAppEventListener(java.awt.desktop.AppReopenedListener { show() })
                }
                if (d.isSupported(java.awt.Desktop.Action.APP_QUIT_HANDLER)) {
                    d.setQuitHandler { _, response -> hub.stop(); response.performQuit() }
                }
            }
            onDispose {}
        }

        // A deck asking to pair brings the window back.
        LaunchedEffect(hub.attention) { if (hub.attention > 0 && snapshot == null) show() }

        if (snapshot == null) {
            val connected = hub.decks.isNotEmpty()
            fun openFolder() = Platform.open(Paths.dir.path)
            val items = remember {
                listOf(
                    NativeTray.Item("Open") { show() },
                    NativeTray.Item("Reload") { hub.reload() },
                    NativeTray.Item("Settings folder") { openFolder() },
                    NativeTray.Item(null),
                    NativeTray.Item("Quit") { quit() },
                )
            }
            // A monochrome icon that matches the system: a StatusNotifierItem on Linux (the shell draws
            // the menu), a template image in the macOS menu bar, white or black to match the Windows
            // taskbar. AWT's tray, in color, only without any of them.
            val tray: NativeTray? = remember {
                when (Platform.os) {
                    "linux" -> SniTray.create(items) { show() }
                    "macos" -> MacTray.create(items) { show() }
                    "windows" -> WinTray.create(items) { show() }
                    else -> null
                }
            }
            DisposableEffect(tray) { onDispose { tray?.close() } }
            if (tray != null) {
                LaunchedEffect(connected) { tray.isConnected = connected }
            } else {
                Tray(
                    icon = remember(connected) { BitmapPainter(AppIcon.tray(64, connected).toComposeImageBitmap()) },
                    tooltip = if (connected) "Deck: connected" else "Deck: not connected",
                    onAction = { show() },
                    menu = { items.forEach { if (it.label == null) Separator() else Item(it.label, onClick = it.onClick) } },
                )
            }
        }

        val state = rememberWindowState(size = DpSize(1360.dp, 860.dp))
        Window(
            onCloseRequest = { visible = false }, // keeps running in the tray
            // In snapshot mode the window stays hidden; it only keeps the application running.
            visible = visible && snapshot == null,
            state = state,
            title = "Deck",
            icon = remember { BitmapPainter(AppIcon.app(256).toComposeImageBitmap()) },
        ) {
            window.minimumSize = java.awt.Dimension(960, 600)
            LaunchedEffect(front) { if (front > 0) bringToFront(window, state) }
            val info = fitFor
            LaunchedEffect(info, visible) {
                val key = info?.let { it.screenW to it.screenH }
                if (info != null && visible && window.isShowing && key != fitted) { fitted = key; fitEditor(window, state, info) }
            }
            App(hub) { fitFor = it }
        }
    }
}

/**
 * Shows the window in front of other apps' windows, not just open behind them. On Linux a window
 * manager may refuse a plain toFront, so it's briefly made always on top.
 */
private fun bringToFront(window: java.awt.Window, state: WindowState) {
    state.isMinimized = false
    java.awt.EventQueue.invokeLater {
        if (Platform.os == "macos") runCatching {
            val d = java.awt.Desktop.getDesktop()
            if (d.isSupported(java.awt.Desktop.Action.APP_REQUEST_FOREGROUND)) d.requestForeground(true)
        } else {
            window.isAlwaysOnTop = true
            window.toFront()
            window.isAlwaysOnTop = false
        }
        window.toFront()
        window.requestFocus()
    }
}

/**
 * Sizes the window so the editor fits around the deck screen with nothing to spare: the deck at
 * its own size, or smaller to fit this screen. The sizes are the editor's own (Editor.kt): the top
 * bar, the inspector beside the deck, the page bar and the Add widget shelf under it.
 */
private fun fitEditor(window: java.awt.Window, state: WindowState, info: DeckInfo) {
    if (state.placement != WindowPlacement.Floating || info.screenW <= 0 || info.screenH <= 0) return
    val chromeW = 24 + 16 + 380 + 16
    val chromeH = 64 + 8 + 8 + 48 + 12 + 300 + 16
    val gc = window.graphicsConfiguration ?: return
    val screen = gc.bounds
    val ins = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc)
    val frame = window.insets
    val frameW = frame.left + frame.right
    val frameH = frame.top + frame.bottom
    val margin = 32
    val availW = screen.width - ins.left - ins.right - margin * 2
    val availH = screen.height - ins.top - ins.bottom - margin * 2
    val scale = minOf(1f, (availW - frameW - chromeW).toFloat() / info.screenW, (availH - frameH - chromeH).toFloat() / info.screenH)
    val w = (chromeW + info.screenW * scale + frameW).toInt().coerceAtLeast(window.minimumSize.width)
    val h = (chromeH + info.screenH * scale + frameH).toInt().coerceAtLeast(window.minimumSize.height)
    state.size = DpSize(w.dp, h.dp)
    // Keep it on this screen: move it in if it now runs past an edge.
    val left = screen.x + ins.left
    val top = screen.y + ins.top
    val x = window.x.coerceIn(left, maxOf(left, left + availW + margin * 2 - w))
    val y = window.y.coerceIn(top, maxOf(top, top + availH + margin * 2 - h))
    if (x != window.x || y != window.y) state.position = WindowPosition(x.dp, y.dp)
}

@Composable
private fun App(hub: Hub, onEditing: (DeckInfo?) -> Unit = {}) {
    val nav = remember { AppNav() }
    // A deck asked to see an installed plugin's page.
    LaunchedEffect(hub.pluginAsked) { hub.pluginAsked?.let { nav.openPlugin(it); hub.pluginAsked = null } }
    var selectedDeck by remember { mutableStateOf<String?>(null) }
    val deck = hub.decks.find { it.id == selectedDeck } ?: hub.decks.firstOrNull()
    val editor = remember(deck?.id) { EditorState() }
    // The window wears the connected deck's Home colors.
    val look = deck?.layout?.home?.toLook() ?: DEFAULT_LOOK
    // Shown once. Desktops paired before the wizard existed skip it.
    var onboarding by remember { mutableStateOf(!hub.config.onboarded && hub.config.decks.isEmpty()) }
    LaunchedEffect(Unit) { if (!onboarding && !hub.config.onboarded) hub.updateConfig { it.copy(onboarded = true) } }
    val info = deck?.info
    LaunchedEffect(onboarding, info?.screenW, info?.screenH, deck?.id) { onEditing(if (onboarding) null else info) }

    DeckTheme(look, deck?.info?.systemSeed ?: 0, deck?.info?.roundedText == true) {
        CompositionLocalProvider(LocalAppNav provides nav) {
            if (onboarding) OnboardingScreen(hub) { id ->
                onboarding = false
                if (id != null) selectedDeck = id
                nav.show(Tab.DECK)
            } else Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                TopBar(hub, nav, deck) { id ->
                    selectedDeck = id
                    if (nav.addingDeck) nav.show(Tab.DECK)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (nav.addingDeck) {
                        AddDeckScreen(hub, onBack = { nav.addingDeck = false }) { id ->
                            selectedDeck = id
                            nav.show(Tab.DECK)
                        }
                    } else when (nav.tab) {
                        Tab.DECK -> if (deck != null) EditorScreen(hub, deck, editor) else NoDeck { nav.addingDeck = true }
                        Tab.INTEGRATIONS -> IntegrationsScreen(hub, deck, nav)
                        Tab.COMMANDS -> CommandsScreen(hub)
                        Tab.SETTINGS -> SettingsScreen(hub)
                    }
                }
            }
        }
        nav.addingPlugin?.let { from -> AddPluginDialog(hub, nav, deck, from) { nav.addingPlugin = null } }
        hub.setupOpen?.let { id -> SetupDialog(hub, id) { hub.setupOpen = null } }
        hub.pairing.firstOrNull()?.let { req ->
            AlertDialog(
                onDismissRequest = {},
                icon = { Ico(Res.drawable.ic_g_link) },
                title = { Text("Pair ${req.deckName}?") },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Check the deck shows the same code.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(req.code.chunked(3).joinToString(" "), fontSize = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp)
                    }
                },
                confirmButton = { TextButton({ req.answer(true) }) { Text("Pair") } },
                dismissButton = { TextButton({ req.answer(false) }) { Text("Decline") } },
            )
        }
    }
}

@Composable
private fun NoDeck(onAdd: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(120.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Ico(Res.drawable.ic_sports_esports, size = 52.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("No deck connected", style = MaterialTheme.typography.titleLarge)
            Button(onAdd, shapes = ButtonDefaults.shapes()) { Text("Pair a deck") }
        }
    }
}

/**
 * Dev aid: renders the window offscreen to [out]. [input] optionally replays mouse input first, as
 * space-separated steps: `c:x,y` clicks, `d:x,y` presses, `m:x,y` moves there (pressed, in small
 * steps), `w` waits a second. The button is never let go at the end, so a drag is shown in
 * progress; the pointer's last spot is marked with a magenta dot. Editor changes are never sent to
 * the deck here ([LocalDryRun]), but other screens' buttons (Run now, Unpair...) do act: only
 * script clicks in the editor.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun renderSnapshot(hub: Hub, out: String, input: String?) {
    val scene = androidx.compose.ui.ImageComposeScene(1360, 860, androidx.compose.ui.unit.Density(1f)) {
        CompositionLocalProvider(dev.ryly.deck.desktop.ui.LocalDryRun provides true) { App(hub) }
    }
    try {
        var t = 0L
        fun frame(ms: Long = 16) { t += ms * 1_000_000; scene.render(t) }
        frame(); frame(1000)
        var at = androidx.compose.ui.geometry.Offset.Zero
        var down = false
        fun send(type: androidx.compose.ui.input.pointer.PointerEventType, p: androidx.compose.ui.geometry.Offset, pressed: Boolean) {
            scene.sendPointerEvent(
                type, p, timeMillis = t / 1_000_000,
                type = androidx.compose.ui.input.pointer.PointerType.Mouse,
                buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = pressed),
                button = androidx.compose.ui.input.pointer.PointerButton.Primary,
            )
            frame()
        }
        val ev = androidx.compose.ui.input.pointer.PointerEventType
        for (step in input?.split(' ')?.filter { it.isNotBlank() }.orEmpty()) {
            val xy = step.substringAfter(':', "").split(',').mapNotNull { it.trim().toFloatOrNull() }
            val p = if (xy.size >= 2) androidx.compose.ui.geometry.Offset(xy[0], xy[1]) else at
            when (step.first()) {
                'c' -> { send(ev.Move, p, false); send(ev.Press, p, true); send(ev.Release, p, false); frame(500) }
                'd' -> { send(ev.Move, p, false); send(ev.Press, p, true); down = true }
                'm' -> for (i in 1..12) send(ev.Move, at + (p - at) * (i / 12f), down)
                'w' -> repeat(60) { frame() }
                // s:x,y,dy scrolls the wheel at x,y (dy in wheel steps, positive is down).
                's' -> {
                    scene.sendPointerEvent(ev.Scroll, p, scrollDelta = androidx.compose.ui.geometry.Offset(0f, xy.getOrElse(2) { 1f }), timeMillis = t / 1_000_000, type = androidx.compose.ui.input.pointer.PointerType.Mouse)
                    repeat(30) { frame() }
                }
            }
            at = p
        }
        frame(); frame(400)
        val img = scene.render(t + 1)
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(img.width, img.height)
        surface.canvas.drawImage(img, 0f, 0f)
        if (input != null) surface.canvas.drawCircle(at.x, at.y, 6f, org.jetbrains.skia.Paint().apply { color = 0xFFFF00FF.toInt() })
        java.io.File(out).writeBytes(surface.makeImageSnapshot().encodeToData()!!.bytes)
    } finally {
        scene.close()
    }
}
