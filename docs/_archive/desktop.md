# Desktop companion

`desktop/` is **Deck for desktop**: a Compose Multiplatform app that runs on the PC and does two things:

1. **Runs PC actions** for deck widgets: output volume and mute, mic volume and mute, shell commands, shortcuts (tapped or held down), typing text, media playback, and OBS Studio. It also reads **AI usage** (Claude, Codex, Antigravity limits) from a CLIProxyAPI hub.
2. **Edits the deck remotely.** It shows the deck's pages as the deck draws them. You can add, move, resize, restyle and remove widgets, manage pages, page colors and grid size, and undo or redo.
3. **Sets up web widgets, pictures, plugins and Home Assistant** (they run on the deck): endpoints, actions, headers, plugin options, secrets, image uploads, HA entities and service calls. See [widgets.md](widgets.md).

Linux comes first. Windows and macOS only need new `sys/` backends.

## Build and run

```sh
scripts/deck.sh desktop             # build, quit any running copy, run in the foreground
scripts/deck.sh desktop-install     # copy to ~/.local/share/deck-desktop, add a menu entry and login autostart (--hidden), start it
scripts/deck.sh desktop-uninstall   # remove that again (config stays)
```

Underneath: `./gradlew :desktop:createDistributable` → `desktop/build/compose/binaries/main/app/Deck/bin/Deck` (`--hidden` starts in the tray). Only one copy can run, since it holds port 47811. For offscreen test renders (`--snapshot`, `--snapshot-input`), see AGENTS.md.

The app folder bundles a trimmed Java runtime, so it runs on its own (about 165 MB, not yet trimmed further). Closing the window keeps it running in the tray. The tray icon is a StatusNotifierItem with a dbusmenu menu (`sys/SniTray.kt`, dbus-java), so the shell draws the menu: Open, Reload (reloads the config, drops deck connections so they reconnect, restarts mDNS, adb reverse and uinput), Settings folder, Quit. It's green with a deck connected, red without. On GNOME it needs the AppIndicator extension; without a StatusNotifierWatcher it falls back to AWT's tray. The window and tray icons are drawn from `desktop/icon.svg`'s shapes in `sys/AppIcon.kt`.

Config is in `~/.config/deck-desktop/` (mode 0700):

| File | Contents |
|---|---|
| `config.json` | PC id and name, paired decks (hashed tokens only), commands, Allow commands, USB setting |
| `ai-history.json` | AI usage history for graphs (safe to delete) |
| `tls.p12` | The desktop's self-signed certificate. Decks pin it, so **deleting it means pairing every deck again** |

## Pairing

1. On the deck, open Settings → Integrations → Add desktop. Desktops show up under Nearby: on the network through mDNS, and as **USB** when the deck is plugged into this PC (or enter an IP/host manually).
2. Pick one. Both screens show the same 6-digit code; confirm it in the desktop's dialog.
3. The deck pins the desktop's certificate and stores a token. The desktop stores a hash of the token.

The code is `SHA-256(certificate fingerprint | deck nonce | desktop nonce)`. A machine in the middle with its own certificate would make the two codes differ. To unpair, press the PC twice on the deck, or use Devices → delete on the desktop (the deck then forgets it too).

## How it fits together

```
deck (app/, Android)                         desktop (desktop/, JVM)
 MainViewModel ── layout = source of truth    Hub: Ktor/Netty TLS WebSocket :47811/deck
 link/DeckLink ── OkHttp WSS client  ◄──────►  ├─ pairing, tokens, per-deck sessions
   ├─ NsdManager discovery (_deck._tcp)         ├─ Mdns (JmDNS) advertises _deck._tcp
   ├─ 127.0.0.1:47811 first (adb reverse)       ├─ AdbReverse keeps `adb reverse tcp:47811` on USB devices
   └─ certificate pinning                       ├─ actions → sys/ (PulseAudio, UinputKeyboard, HostExec)
                                                └─ UI: editor, commands, devices, settings
   shared/core (KMP): model + layout rules (DeckLayout.place), protocol      shared/ui (Compose MP): theme,
   widget drawing (WidgetContent/WidgetEnv), grid geometry, icons, font  ── used by both apps ──
```

- **Shared code:** everything both apps draw or compute is in `shared/`: the model and `DeckLayout.place` (push/swap/squeeze/park), the protocol, the theme, every widget's drawing, grid geometry, editing visuals (`LiftedWidget`, `FlipTab`, `EditSpec`), icons and font. Widgets get live values through `WidgetEnv`: the deck's (`app/.../ui/Widgets.kt`) uses its device state; the desktop's (`PreviewEnv`) uses the deck's reported `DeckLive` plus this PC's audio and ignores actions. Only interaction is per app.
- **The deck owns the layout.** It sends `Layout` snapshots on every change; the editor sends `Edit` ops and the deck applies them with its own rules (`MainViewModel.applyRemote`), so undo/redo covers remote edits too.
- **Each desktop owns its actions and commands.** Remote widgets are `PC_*` widgets with `opts["src"]` = the desktop's id. Commands are stored on the desktop (the deck keeps only `opts["cmd"]`, an id); either side can add them. The desktop pushes live `State` (volume, mute). Several desktops can be paired.
- **Connections:** one socket per paired desktop. USB first (`127.0.0.1` through `adb reverse`), then the mDNS address, then the last known one; backoff 1–30 s, woken early by discovery. A certificate mismatch stops before the token is sent.
- **Live state:** the deck sends `DeckInfo` (screen size in dp ÷ UI scale, system color, clock format, rounded text) and `DeckLive` (brightness, volume, radios, DND, tap sounds, media, battery, App widgets' labels and icons), so the editor shows what the deck shows.

### Editor

- Draws the pages at the deck's proportions in a `HorizontalPager`, at the deck's dp scaled down.
- **Drag** (`Carry`): a widget off the deck, out of Recently removed, or new from Add widget. It floats in a window-wide overlay, held where it was grabbed. The drop preview runs the deck's `DeckLayout.place`; the drop sends `Place` (or `Add`) and shows the result until the deck confirms (guesses expire after 1.5 s). Let go outside the deck screen or press Esc to cancel.
- **Resize** with the handle on the selected widget. Widgets animate in cell units with the deck's springs.
- **Pages:** chevrons, dots, PgUp/PgDn, mouse wheel, or hold a dragged widget at the left/right edge (the deck's flip timing and tab). The editor tracks pages by id, so moves and reorders keep it on the right page, and it follows the deck only when the deck shows a different page.
- Input is read in the Initial pass, before the widgets. Editor keys go to a focused text field first; clicking the deck screen returns focus.

### Protocol

All in [`shared/core/.../protocol/Protocol.kt`](../shared/core/src/commonMain/kotlin/dev/ryly/deck/protocol/Protocol.kt). JSON with a `"t"` type field, unknown fields ignored.

| Deck → desktop | Desktop → deck |
|---|---|
| `hello` (device id, name, token or pairing nonce) | `pair.pending` (nonce, desktop id, name), `pair.ok` (token), `denied` |
| `info` (DeckInfo), `live` (DeckLive) | `welcome` (desktop id, name, OS, commands) |
| | `obs` (the whole OBS state, on connect and on change), `obs.levels` (meters) |
| | `ai` (AI usage with history, on connect and after each read) |
| `layout` (pages, widgets, Recently removed, Home look, current page, undo/redo) | `edit` (place, add, update, remove, page add/remove/move/look/show, grid, undo, redo) |
| `invoke` (action, params, press / release / value) | `state` (key, value, on), `result` (failed actions flash the widget), `commands` |
| `cmd.save`, `cmd.delete` | |
| `web` (every web widget's state, unreachable ones) | `web.refresh` (fetch a widget's state now) |
| `image` (a picture's preview, ≤ 360 px, base64) | `image.set` (upload a picture's image) |
| `plugins` (URLs and manifests) | `plugin.add`, `plugin.remove`, `plugin.refresh` |
| `secrets` (names only) | `secret.set` (name, value; no value deletes) |
| `ha` (Home Assistant URL, name, state, error, servers found on the network) | `ha.login` (URL, client id, code from a browser sign-in), `ha.set` (URL, long-lived token), `ha.signout` |
| `ha.entities` (entities with area and the widget types they suit, or an error) | `ha.list` (fetch it) |

`Add` also takes an optional size (`w`, `h`), for plugin widgets. The deck sends `web`, `image`, `plugins`, `secrets` and `ha` when a desktop connects and whenever they change. Older builds skip message types they don't know.

Actions: `audio.volume` / `audio.mute` (`dev` = sink or source), `command.run` (`id`), `keys.combo` (`keys` such as `ctrl+shift+m`; `hold=1` sends press and release separately), `keys.text` (`text`), `media.*`, and `obs.scene` (`scene`), `obs.source` (`scene`, `source`), `obs.volume` (`input`, value = fader position), `obs.mute` (`input`), `obs.stream`, `obs.record`, `obs.vcam`. Key names are listed in `KeyNames`.

## Deck widgets

| Type | Kind | Does |
|---|---|---|
| `PC_VOLUME`, `PC_MIC` | Slider | Default output / input volume. Live, with a muted icon when muted |
| `PC_MUTE`, `PC_MIC_MUTE` | Toggle | Mute. "On" = muted |
| `PC_COMMAND` | Button | Runs a stored command with `sh -c`. Label defaults to the command's name |
| `PC_KEYS` | Button | Shortcut (tap, or "Hold while pressed": down on touch, up on release) or text |

| `OBS_SCENE` | Toggle | Switches OBS's program scene (`opts["scene"]`); on = it's the program scene. Labeled with the scene's name |
| `OBS_SOURCE` | Toggle | Shows or hides a source in a scene (`scene`, `source`, by name; the first if a scene has it twice) |
| `OBS_VOLUME` | Slider | An audio input's volume (`input`) on OBS's own fader curve, value in dB. Tapping the icon toggles mute (a muted input keeps its level, drawn faint). `meter` = "1" adds a thin level meter: level, peak and a 1.5 s peak hold (red when clipping) |
| `OBS_STREAM`, `OBS_RECORD` | Toggle | Start or stop; while running, the duration shows under the icon (a paused recording shows a pause icon) |
| `OBS_TIMER` | Text | Streaming or recording duration: `of` = auto (streaming, else recording), `record` or `stream` |
| `OBS_VCAM` | Toggle | Virtual camera |

| `AI_USAGE` | Progress | Percent of one AI limit used (`ai` = provider, `win` = window id, `acct` = email when a provider has several accounts), with the provider's monochrome logo as default icon, labeled with the limit ("Claude 5h") and the time until it resets. Shows the percent left (`show` = `used` for used). `pace` = `1` (off by default) draws a pace mark on the bar or a dashed pace line on the graph; `look` = `graph` draws the window's history instead. While disconnected, shows the provider icon and limit name dimmed without a zero |

They dim while their desktop is offline (OBS widgets also while OBS is). In the editor, shortcuts are recorded by pressing them. On the deck they're typed as `ctrl+shift+m`, which is clumsy with a gamepad; a gamepad-friendly key picker is still to do. A held key is released if the deck disconnects mid-hold. A hold widget doesn't open edit mode on long press, so long-press the deck somewhere else.

## Linux backends (`desktop/.../sys/`)

- **Audio:** `pactl` (PipeWire's pulse server). It reads `@DEFAULT_SINK@` / `@DEFAULT_SOURCE@` and watches `pactl subscribe`. Writes are coalesced: one pactl runs at a time and the latest value wins.
- **Keystrokes:** a uinput virtual keyboard (`Deck virtual keyboard`) through JNA. It works on Wayland, X11 and in games. It needs write access to `/dev/uinput`: here that comes from the `input` group, elsewhere from a udev rule (`KERNEL=="uinput", GROUP="input", MODE="0660"`). Text uses a US layout map. Anything else falls back to Ctrl+Shift+U Unicode entry (works in GTK and IBus apps, not everywhere). `printscreen` sends KEY_SYSRQ and `menu` sends KEY_COMPOSE, like real keys do.
- **Commands:** `sh -c` with the user's environment. It waits 3 s for an exit code. Anything still running after that counts as started and isn't killed. Turn off **Allow commands** in Settings to block them all.
- **OBS:** `link/Obs.kt`, an obs-websocket v5 client on the JDK's WebSocket. Settings → OBS: by default it reads port and password from the local OBS's own obs-websocket settings (`~/.config/obs-studio/plugin_config/obs-websocket/config.json`, or the Flatpak's), so there's nothing to set up; or set host, port and password (stored in `config.json`; they never go to decks). It retries every 3 s while OBS isn't running. It keeps the state from OBS's events and sends it whole (at most 20 times a second); durations are sent as elapsed time and tick on each side's own clock. Meter events (20 a second) are only subscribed to while some deck has a Mixer widget with levels on, and only those inputs' levels are sent (not at all while they're silent). Scenes and sources are in OBS's order (top first); inputs are those GetInputVolume works for.
- **AI usage:** `link/AiUsage.kt` reads a [CLIProxyAPI](https://help.router-for.me/) hub's management API every 2 minutes: `auth-files` lists the signed-in accounts, and `api-call` makes a request with an account's own token, so the providers' usage endpoints are read without any tokens on this PC (the same requests T3 Code's usage view makes): Claude `api.anthropic.com/api/oauth/usage` (5-hour, weekly, per-model weekly), Codex `chatgpt.com/backend-api/wham/usage` (its windows: 5-hour and weekly, or monthly on the free plan), Antigravity `retrieveUserQuotaSummary` (5-hour and weekly per model group: Gemini, Claude (AG), Argon; an unused window's moving reset time is dropped). Google only reports the Gemini group to the Antigravity client's User-Agent, and a personal account's real numbers come from the `daily-cloudcode-pa` endpoint, so both endpoints are asked, daily first. The hub keeps no usage history (its statistics go to a Redis queue, request logging is off), so graphs start when this desktop starts reading. Settings → AI usage: by default it uses T3 Code's CLIProxyAPI usage source (`~/.t3/userdata/settings.json` `usageLimitSources` and the key T3 saved in `secrets/usage-limit-source-*.bin`); or set the address and management key (stored in `config.json`; they never go to decks). The history (one series per account and window, only the current window, or a week without one; runs of equal values keep their ends) is in `ai-history.json` and goes to decks with the state, so graphs survive restarts. A provider that fails keeps its last values; widgets dim when the last good read is over 10 minutes old.
- **USB:** `adb reverse` for USB-attached devices (not adb over Wi-Fi), checked every 5 s, if `adb` is on PATH or in the Android SDK.
- Everything that runs a host process goes through `HostExec`, which adds `flatpak-spawn --host` inside a Flatpak.

## Tested (Nov 21, 2026)

On the RP5 and this PC (GNOME, Wayland): mDNS and USB discovery, pairing (confirmed by a temporary auto-accept hook), USB preference and reconnecting, remote edits (pages, add, update, show), live volume/mute both ways, mic mute, a shortcut and hold-to-press via uinput (F24, read back), a command. The editor's drag, drag from Add widget, edge page flip, resize, selection and search were checked offscreen with scripted input.

OBS (Nov 22, 2026, OBS 32.2.2, read-only apart from a mute toggled and restored): auto-detected password, scene/source/vcam/stream/record state, input volumes in dB matching OBS, icon tap toggling mute, meters (drawing checked with fake levels: OBS reported no audio), durations ticking (with a faked recording), the deck sidebar and desktop inspector lists, and the editor preview. **Not tested:** switching scenes, toggling sources, dragging a volume, starting or stopping streaming, recording or the virtual camera (all on the user's live OBS), real audio levels, pause/resume, manual host/password, the Flatpak OBS.

AI usage (Nov 22, 2026, against the user's hub through T3's saved source): all three providers read (Claude 5h and week, Codex free month, Antigravity 5h and week), bar and graph widgets on a temporary deck page (graphs checked with temporarily seeded history, removed afterwards), the editor preview, Add widget tiles and the inspector (offscreen). **Not tested:** the manual address/key, the deck sidebar's Limit list, several accounts of one provider, per-model Claude limits (none reported), a Codex 5h/week plan.

**Not yet tested:** real mouse use of the editor and the inspector, Move page, typing text and the Unicode fallback, the tray menu clicked in the shell (its D-Bus calls are tested), Open and Settings folder, clicking the pairing dialog, multiple decks or desktops, `desktop-install`.

## Flatpak plan (one format for every distro)

Flatpak is the right single format for Linux: one build runs on every distro, and Flathub handles updates. The app is already written for it: `HostExec` switches to `flatpak-spawn --host`, and config lives in `$XDG_CONFIG_HOME`. What it needs:

| Need | Permission / approach |
|---|---|
| Server + mDNS | `--share=network` |
| Window | AWT is X11-only today, so `--socket=x11` (XWayland) plus `--share=ipc`. JetBrains Runtime's Wayland toolkit could drop this later |
| Tray | `--talk-name=org.kde.StatusNotifierWatcher` and an owned `org.kde.StatusNotifierItem-*` name (StatusNotifierItem over D-Bus; AWT XEmbed tray only as fallback) |
| Audio | `--socket=pulseaudio`, and bundle `pactl` (pulseaudio-utils module) or switch to libpulse through JNA. Better than host spawning, because it doesn't depend on host tools |
| Commands, adb | `--talk-name=org.freedesktop.Flatpak` (runs them on the host with `flatpak-spawn --host`). Flathub allows this with a justification (IDEs and terminals do it). Running the user's shell commands on the host is the feature itself |
| Keystrokes (uinput) | `--device=all`, plus the host's udev rule for `/dev/uinput`. Sunshine on Flathub does exactly this and asks users to install the rule once |
| Keystrokes (no udev) | Alternative: the RemoteDesktop portal (`NotifyKeyboardKeycode` / `NotifyKeyboardKeysym` over dbus, with a restore token so it asks only once). Needs no device access and handles layouts through keysyms. The cost is a consent dialog and GNOME's remote-desktop indicator while a session is open. Good as the fallback when uinput isn't writable |
| Start at login | Background portal (`RequestBackground` with `autostart`), launching with `--hidden` |

**Build:** Flathub builds from source offline. Gradle dependencies go into the manifest with flatpak-builder-tools' Gradle generator, and the build uses the `org.freedesktop.Sdk.Extension.openjdk21` SDK extension. The app runs on its own jlink'd runtime from `createDistributable`, installed under `/app`. It's sizeable work (offline Gradle builds are the fiddly part), so do it when going public. Until then, a local `flatpak-builder` manifest that wraps the prebuilt `createDistributable` folder is a quick way to test the sandbox permissions.

## Code map

```
shared/core/.../protocol/Protocol.kt   messages, DTOs, action ids, key names, pairing code (Mapping.kt: model <-> DTO)
shared/core/.../protocol/Obs.kt        OBS state, OBS's fader curve (position <-> dB)
shared/ui/.../ui/common/ObsWidgets.kt  what OBS widgets show (both apps)
shared/core/.../protocol/Ai.kt         AI usage state (accounts, limit windows, history)
shared/core/.../data/Series.kt         values over time, for graphs
shared/ui/.../ui/common/AiWidgets.kt   what AI usage widgets show (both apps)
shared/ui/.../ui/common/Graphs.kt      the graph look of progress widgets
shared/core/.../data/Model.kt          the deck model and layout rules
shared/ui/.../ui/common/               theme, widget drawing, grid, icons/font (see launcher.md's code map)
desktop/src/main/kotlin/dev/ryly/deck/desktop/
  Main.kt            window, tray, nav rail, pairing dialog, --snapshot renderer
  link/Hub.kt        TLS WebSocket server, pairing, sessions, action dispatch, UI state
  link/Config.kt     config.json, paths
  link/Tls.kt        self-signed identity (tls.p12)
  link/Mdns.kt       JmDNS advertising on LAN IPv4 addresses
  link/AdbReverse.kt adb reverse for USB-attached decks
  link/Obs.kt        OBS (obs-websocket v5): state, meters, actions
  link/AiUsage.kt    AI usage from a CLIProxyAPI hub, history (ai-history.json)
  sys/               Backends.kt interfaces; PulseAudio, UinputKeyboard + KeyMap, HostExec, Platform
  ui/Editor.kt       EditorState, deck canvas (pager, drag/carry, resize, page flips), page bar, PreviewEnv
  ui/Panels.kt       Add widget, page settings, widget inspector, key recorder, glyph picker, command dialog
  ui/WebPanels.kt    web widget and picture settings, plugin options, secrets, Plugins in Add widget
  ui/HaPanels.kt     Home Assistant: connect dialog (browser sign-in on a local port, or a token), HA widget settings, entity picker
  ui/Screens.kt      Commands, Devices (+ activity log), Settings
  ui/Theme.kt        DeckTheme: the shared theme with the deck's system color
app/src/main/java/dev/ryly/deck/link/
  DeckLink.kt        connections, discovery, pairing, invoke/value coalescing, live state
  PcStore.kt         paired desktops (pcs.xml) and this deck's id
  Mapping.kt         DeckInfo, app icons as PNG
```

## Next

- A gamepad key picker on the deck. Desktop Choice controls should use the same connected ToggleButton groups as the deck. The editor should have multi-select and copy/paste between pages.
- Windows backends (WASAPI, `SendInput`) and macOS (CoreAudio, `CGEvent`). Package with Conveyor or jpackage.
- Per-app volume, pages that follow the focused app. OBS: a confirm step for Stream (it starts a public broadcast), studio mode (preview vs program), the input's name on Mixer sliders, and controller A on a Mixer slider to mute.
- Graphs for every progress widget (see [widgets.md](widgets.md#graphs)), not just AI usage.
- Web widgets ([widgets.md](widgets.md)): icons downloaded on demand, HA entity search outside Add widget (an entity picker in the inspector), SVG pictures, and a deck-side way to edit endpoints.
- The RP5's gamepad buttons as PC shortcuts. The deck already reserves them (`isPadKey`).
