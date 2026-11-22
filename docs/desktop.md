# Desktop companion

`desktop/` is **Deck for desktop**: a Compose Multiplatform app that runs on the PC and does two things:

1. **Runs PC actions** for deck widgets: output volume and mute, mic volume and mute, shell commands, shortcuts (tapped or held down), and typing text.
2. **Edits the deck remotely.** It shows the deck's pages as the deck draws them. You can add, move, resize, restyle and remove widgets, manage pages, page colors and grid size, and undo or redo.

Linux comes first. Windows and macOS only need new `sys/` backends.

## Build and run

```sh
./gradlew :desktop:run                    # run from source
./gradlew :desktop:createDistributable    # plain executable, no installer:
desktop/build/compose/binaries/main/app/Deck/bin/Deck            # add --hidden to start in the tray
```

Dev aid: `--snapshot /tmp/deck.png` renders the window offscreen to that PNG every 2 s, so the UI can be checked without screen capture (useful for agents).

The app folder bundles a trimmed Java runtime, so it runs on its own (about 165 MB, not yet trimmed further). Closing the window keeps it running in the tray; quit from the tray menu. On GNOME the tray needs the AppIndicator extension.

Config is in `~/.config/deck-desktop/` (mode 0700):

| File | Contents |
|---|---|
| `config.json` | PC id and name, paired decks (hashed tokens only), commands, Allow commands, USB setting |
| `tls.p12` | The desktop's self-signed certificate. Decks pin it, so **deleting it means pairing every deck again** |

## Pairing

1. On the deck, open Settings → Computers. Desktops show up under Found: on the network through mDNS, and as **USB** when the deck is plugged into this PC.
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

**What's shared and what isn't.** Everything both apps draw or compute is in `shared/`:
- **Model and rules:** the deck's `WidgetType`, `Widget`, `DeckLayout` (with `place`: push/swap/squeeze/park), `Look` and color presets.
- **Protocol:** the messages and their mapping.
- **Drawing:** the theme, widget colors and shapes, every widget's drawing, the big slider, focus rings, grid geometry, empty states and page dots.
- **Resources:** all icons and the font, as Compose resources.

Widgets get live values and send actions through `WidgetEnv`. The deck's implementation (`app/.../ui/Widgets.kt`) uses its device state, root and the link. The desktop's (`PreviewEnv` in `ui/Editor.kt`) uses the deck's reported `DeckLive` state plus the PC's own audio, and ignores actions. What stays per app is interaction: the deck's touch/gamepad editor and the desktop's mouse editor.

- **The deck owns the layout.** It sends `Layout` snapshots on every change. The editor sends `Edit` ops, and the deck applies them with its own `DeckLayout` rules (`place`, push/swap/squeeze, parking) and sends the result back. So the editor never needs its own copy of those rules. `MainViewModel.applyRemote` maps ops to the same functions the deck's own editor uses, so undo/redo covers remote edits too.
- **Each desktop owns its actions and commands.** Remote widgets are ordinary deck widgets of type `PC_*` with `opts["src"]` = the desktop's id. Commands are stored on the desktop: the deck stores only `opts["cmd"]` (an id), and either side can add commands. The desktop pushes live `State` (volume, mute), so the deck stays right when you change things on the PC. Several desktops can be paired; each widget picks one.
- **Connections:** the deck keeps one socket per paired desktop. It tries USB (`127.0.0.1`, through `adb reverse`) first, then the address mDNS found, then the last known one. It backs off from 1 s up to 30 s, and wakes early when discovery or the USB probe sees the desktop. A certificate mismatch stops a connection before the token is sent.
- **Info and live state:** the deck sends `DeckInfo` (screen size in dp divided by its UI scale, system color, clock format, rounded text) and `DeckLive` whenever its own widget state changes: brightness, volume, Wi-Fi, Bluetooth, DND, tap sounds, media, battery, and the label and icon (PNG) of every app an App widget uses. So the editor shows exactly what the deck shows.
- **Editor:** it draws the page at the deck's proportions with `DeckGrid` and `WidgetContent`. While you drag, it previews the drop with the deck's own `DeckLayout.place`, then sends `Place` and shows the result straight away. Guessed positions expire if the deck doesn't confirm them within 1.5 s. Pages switch with the chevrons, the dots, PgUp/PgDn or the mouse wheel. The editor also follows the deck when it changes page itself.

### Protocol

All in [`shared/core/.../protocol/Protocol.kt`](../shared/core/src/commonMain/kotlin/dev/ryly/deck/protocol/Protocol.kt). JSON with a `"t"` type field, unknown fields ignored.

| Deck → desktop | Desktop → deck |
|---|---|
| `hello` (device id, name, token or pairing nonce) | `pair.pending` (nonce, desktop id, name), `pair.ok` (token), `denied` |
| `info` (DeckInfo), `live` (DeckLive) | `welcome` (desktop id, name, OS, commands) |
| `layout` (pages, widgets, Recently removed, Home look, current page, undo/redo) | `edit` (place, add, update, remove, page add/remove/move/look/show, grid, undo, redo) |
| `invoke` (action, params, press / release / value) | `state` (key, value, on), `result` (failed actions flash the widget), `commands` |
| `cmd.save`, `cmd.delete` | |

Actions: `audio.volume` / `audio.mute` (`dev` = sink or source), `command.run` (`id`), `keys.combo` (`keys` such as `ctrl+shift+m`; `hold=1` sends press and release separately), `keys.text` (`text`). Key names are listed in `KeyNames`.

## Deck widgets

These appear under each paired PC in Add widget, on the deck and in the editor.

| Type | Kind | Does |
|---|---|---|
| `PC_VOLUME`, `PC_MIC` | Slider | Default output / input volume. Live, with a muted icon when muted |
| `PC_MUTE`, `PC_MIC_MUTE` | Toggle | Mute. "On" = muted |
| `PC_COMMAND` | Button | Runs a stored command with `sh -c`. Label defaults to the command's name |
| `PC_KEYS` | Button | Shortcut (tap, or "Hold while pressed": down on touch, up on release) or text |

They dim while their desktop is offline. In the editor, shortcuts are recorded by pressing them. On the deck they're typed as `ctrl+shift+m`, which is clumsy with a gamepad; a gamepad-friendly key picker is still to do. A held key is released if the deck disconnects mid-hold. A hold widget doesn't open edit mode on long press, so long-press the deck somewhere else.

## Linux backends (`desktop/.../sys/`)

- **Audio:** `pactl` (PipeWire's pulse server). It reads `@DEFAULT_SINK@` / `@DEFAULT_SOURCE@` and watches `pactl subscribe`. Writes are coalesced: one pactl runs at a time and the latest value wins.
- **Keystrokes:** a uinput virtual keyboard (`Deck virtual keyboard`) through JNA. It works on Wayland, X11 and in games. It needs write access to `/dev/uinput`: here that comes from the `input` group, elsewhere from a udev rule (`KERNEL=="uinput", GROUP="input", MODE="0660"`). Text uses a US layout map. Anything else falls back to Ctrl+Shift+U Unicode entry (works in GTK and IBus apps, not everywhere). `printscreen` sends KEY_SYSRQ and `menu` sends KEY_COMPOSE, like real keys do.
- **Commands:** `sh -c` with the user's environment. It waits 3 s for an exit code. Anything still running after that counts as started and isn't killed. Turn off **Allow commands** in Settings to block them all.
- **USB:** `adb reverse` for USB-attached devices (not adb over Wi-Fi), checked every 5 s, if `adb` is on PATH or in the Android SDK.
- Everything that runs a host process goes through `HostExec`, which adds `flatpak-spawn --host` inside a Flatpak.

## Tested on the device (Nov 21, 2026)

These worked end to end on the RP5 and this PC (GNOME 51, Wayland):
- mDNS and USB discovery.
- Pairing. The confirmation was auto-accepted by a temporary test hook (since removed), so the dialog itself hasn't been clicked yet.
- The deck preferring USB once paired, and reconnecting after the desktop restarts.
- The editor drawing the real layout.
- Remote edits: add page, add widgets, update, show page, remove page.
- Live volume and mute on the deck; slider → PC volume; mic mute toggle.
- A shortcut reaching uinput (F24 down and up read back from the event device).
- Hold-to-press (down for as long as the touch).
- A command running.

**Not yet tested:**
- Typing text, and the Unicode fallback.
- The tray icon on GNOME.
- Dragging and resizing with the mouse in the editor, and the inspector.
- Multiple decks or desktops.
- Pairing over Wi-Fi with the dialog clicked by hand.

## Flatpak plan (one format for every distro)

Flatpak is the right single format for Linux: one build runs on every distro, and Flathub handles updates. The app is already written for it: `HostExec` switches to `flatpak-spawn --host`, and config lives in `$XDG_CONFIG_HOME`. What it needs:

| Need | Permission / approach |
|---|---|
| Server + mDNS | `--share=network` |
| Window | AWT is X11-only today, so `--socket=x11` (XWayland) plus `--share=ipc`. JetBrains Runtime's Wayland toolkit could drop this later |
| Tray | `--talk-name=org.kde.StatusNotifierWatcher`. AWT's tray is XEmbed, which GNOME's AppIndicator extension handles under XWayland; a real StatusNotifierItem (dbus) tray would be more robust and is a later change |
| Audio | `--socket=pulseaudio`, and bundle `pactl` (pulseaudio-utils module) or switch to libpulse through JNA. Better than host spawning, because it doesn't depend on host tools |
| Commands, adb | `--talk-name=org.freedesktop.Flatpak` (runs them on the host with `flatpak-spawn --host`). Flathub allows this with a justification (IDEs and terminals do it). Running the user's shell commands on the host is the feature itself |
| Keystrokes (uinput) | `--device=all`, plus the host's udev rule for `/dev/uinput`. Sunshine on Flathub does exactly this and asks users to install the rule once |
| Keystrokes (no udev) | Alternative: the RemoteDesktop portal (`NotifyKeyboardKeycode` / `NotifyKeyboardKeysym` over dbus, with a restore token so it asks only once). Needs no device access and handles layouts through keysyms. The cost is a consent dialog and GNOME's remote-desktop indicator while a session is open. Good as the fallback when uinput isn't writable |
| Start at login | Background portal (`RequestBackground` with `autostart`), launching with `--hidden` |

**Build:** Flathub builds from source offline. Gradle dependencies go into the manifest with flatpak-builder-tools' Gradle generator, and the build uses the `org.freedesktop.Sdk.Extension.openjdk21` SDK extension. The app runs on its own jlink'd runtime from `createDistributable`, installed under `/app`. It's sizeable work (offline Gradle builds are the fiddly part), so do it when going public. Until then, a local `flatpak-builder` manifest that wraps the prebuilt `createDistributable` folder is a quick way to test the sandbox permissions.

## Code map

```
shared/core/.../protocol/Protocol.kt   messages, DTOs, action ids, key names, pairing code (Mapping.kt: model <-> DTO)
shared/core/.../data/Model.kt          the deck model and layout rules
shared/ui/.../ui/common/               theme, widget drawing, grid, icons/font (see launcher.md's code map)
desktop/src/main/kotlin/dev/ryly/deck/desktop/
  Main.kt            window, tray, nav rail, pairing dialog
  link/Hub.kt        TLS WebSocket server, pairing, sessions, action dispatch, UI state
  link/Config.kt     config.json, paths
  link/Tls.kt        self-signed identity (tls.p12)
  link/Mdns.kt       JmDNS advertising on LAN IPv4 addresses
  link/AdbReverse.kt adb reverse for USB-attached decks
  sys/               Backends.kt interfaces; PulseAudio, UinputKeyboard + KeyMap, HostExec, Platform
  ui/Editor.kt       deck canvas (shared drawing; select, drag with place() preview, resize), page bar, PreviewEnv
  ui/Panels.kt       Add widget, page settings, widget inspector, key recorder, glyph picker, command dialog
  ui/Screens.kt      Commands, Devices (+ activity log), Settings
  ui/Theme.kt        DeckTheme: the shared theme with the deck's system color
app/src/main/java/dev/ryly/deck/link/
  DeckLink.kt        connections, discovery, pairing, invoke/value coalescing, live state
  PcStore.kt         paired desktops (pcs.xml) and this deck's id
  Mapping.kt         DeckInfo, app icons as PNG
```

## Next

- A gamepad key picker on the deck. Desktop Choice controls should use the same connected ToggleButton groups as the deck. The editor should have drag from Add widget, multi-select, and copy/paste between pages.
- Windows backends (WASAPI, `SendInput`) and macOS (CoreAudio, `CGEvent`). Package with Conveyor or jpackage.
- MPRIS media widget, OBS WebSocket, per-app volume, pages that follow the focused app.
- The RP5's gamepad buttons as PC shortcuts. The deck already reserves them (`isPadKey`).
