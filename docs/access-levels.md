# Access levels

Deck runs on any Android 13+ device. It checks what access it has and hides or grays out anything unavailable. Open **Settings**, then **Setup** to see your current level and permissions.

Each level includes everything before it:

1. **Stock.** Standard Android permissions that work on any device.
2. **Shizuku (ADB).** ADB-level access without root, using [Shizuku](https://github.com/thedjchi/Shizuku).
3. **Root.** Full root access through your root manager.

## Features

✓ works, — unavailable. "With ..." names the permission needed in Setup.

| Feature | Stock | Shizuku (ADB) | Root |
|---|---|---|---|
| **Home and apps** | | | |
| Home, All apps, Deck mode, and Edit mode | ✓ | ✓ | ✓ |
| Recent apps, ordered by last use | Apps opened from Deck only. With Usage access, all apps | ✓ | ✓ |
| Sort apps by most used | With Usage access | ✓ | ✓ |
| Gallery | With Photos | ✓ | ✓ |
| Delete in Gallery without prompts | With Media management | ✓ | ✓ |
| App switcher | Android's recent apps, with Accessibility | Deck's own, without previews | ✓ |
| **Screen and power** | | | |
| Dim and Blank | ✓ | ✓ | ✓ |
| Separate brightness for Deck mode | ✓ | ✓ | ✓ |
| Brightness button and widget | With Modify system settings | ✓ | ✓ |
| Wake when docked | ✓[^wake] | ✓ | ✓ |
| Lock screen | With Accessibility. Blank otherwise | ✓ | ✓ |
| Restart and Power off | Android's power menu, with Accessibility | ✓ | ✓ |
| Open Quick Settings | ✓[^qs] | ✓ | ✓ |
| **Connections and sound** | | | |
| Wi-Fi toggle | Opens Android's Wi-Fi panel | ✓ | ✓ |
| Bluetooth toggle | Opens Android's Bluetooth controls | ✓ | ✓ |
| Wi-Fi network name | With Location | ✓ | ✓ |
| Connected Bluetooth devices | With Bluetooth | ✓ | ✓ |
| Volume and Sound | ✓ | ✓ | ✓ |
| Do not disturb | With Notification access | ✓ | ✓ |
| Vibration | — | ✓ | ✓ |
| **Notifications and media** | | | |
| Notifications panel | With Notification access | ✓ | ✓ |
| Media widgets: play, pause, skip | ✓ | ✓ | ✓ |
| Media widgets: song, artist, and cover art | With Notification access | ✓ | ✓ |
| **Integrations** | | | |
| Desktop, editor, Home Assistant, OBS, and AI usage | ✓ | ✓ | ✓ |
| Web widgets and plugins | ✓ | ✓ | ✓ |

[^wake]: Without Shizuku or root, Deck uses a wake lock. Android 14+ may ignore it unless Deck is allowed to turn the screen on.

[^qs]: Some devices block direct Quick Settings access. Deck falls back to Accessibility.

## Setup

- **Stock.** Grant permissions in **Settings**, **Setup**. If Android blocks restricted settings, see [If Android blocks the install](getting-started.md#if-android-blocks-the-install).
- **Shizuku (ADB).** Follow [Shizuku (level 2)](getting-started.md#shizuku-level-2) in Getting started.
- **Root.** Follow [Root (level 3)](getting-started.md#root-level-3) in Getting started.

Deck's Accessibility service only locks the screen and opens the power menu, Quick Settings, and Android's recent apps. Deck can't read your screen.
