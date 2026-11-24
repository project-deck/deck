# Access levels

Deck works on any Android 13+ device straight after you install it. Some features need more access than Android gives a normal app. Deck checks what it has and hides or grays out what it can't do. Settings → Setup shows your access level at the top, then each kind of access, what it turns on, and whether you have it.

There are three access levels. Each one includes everything in the levels before it.

1. **Stock:** a normal app. Some features need a permission that you allow in Setup. Any device can allow them.
2. **Shizuku (ADB):** the [Shizuku](https://shizuku.rikka.app/) app gives Deck the same access as a computer connected over adb, without root.
3. **Root:** the device is rooted, and you allowed Deck in your root manager.

## Features

✓ works, — not available. "With" names the permission from Setup that the feature needs. Other text means the feature works only partly, and says how.

| Feature | Stock | Shizuku (ADB) | Root |
|---|---|---|---|
| **Home and apps** | | | |
| Home, All apps, Deck mode and Edit mode | ✓ | ✓ | ✓ |
| Recents, in order of last use | Only apps opened from Deck. With Usage access, all apps | ✓ | ✓ |
| Sort apps by most used | With Usage access | ✓ | ✓ |
| Gallery | With Photos | ✓ | ✓ |
| Delete in Gallery without Android asking each time | With Media management | ✓ | ✓ |
| App switcher | Android's recent apps, with Accessibility | Deck's own, without previews | ✓ |
| **Screen and power** | | | |
| Dim and Blank | ✓ | ✓ | ✓ |
| Separate brightness for Deck mode | ✓ | ✓ | ✓ |
| Brightness button and widget | With Modify system settings | ✓ | ✓ |
| Wake when docked | ✓[^wake] | ✓ | ✓ |
| Lock the screen (Sleep, Turn off by Lock, Lock after) | With Accessibility. Blank otherwise | ✓ | ✓ |
| Restart and Power off | Android's power menu, with Accessibility | ✓ | ✓ |
| Open Quick Settings | ✓[^qs] | ✓ | ✓ |
| **Connections and sound** | | | |
| Wi-Fi button and widget | Opens Android's Wi-Fi panel | ✓ | ✓ |
| Bluetooth button and widget | Opens Android's Bluetooth controls | ✓ | ✓ |
| Wi-Fi network name | With Location | ✓ | ✓ |
| Connected Bluetooth devices | With Bluetooth | ✓ | ✓ |
| Volume and Sound | ✓ | ✓ | ✓ |
| Do not disturb | With Notification access | ✓ | ✓ |
| Vibration | — | ✓ | ✓ |
| **Notifications and media** | | | |
| Notifications panel | With Notification access | ✓ | ✓ |
| Media widgets: play, pause, skip | ✓ | ✓ | ✓ |
| Media widgets: song, artist and cover art | With Notification access | ✓ | ✓ |
| **Integrations** | | | |
| Desktops, the editor, Home Assistant, OBS and AI usage | ✓ | ✓ | ✓ |
| Web widgets and plugins | ✓ | ✓ | ✓ |

[^wake]: Not tested yet. Without Shizuku or root, Deck turns the screen on with a wake lock, and Android 14 and later may ignore it unless Deck is also allowed to turn the screen on.

[^qs]: Some devices may block the way Deck opens Quick Settings. Deck then uses Accessibility, so without it Quick Settings may not open.

## Setting up

### Stock

Open Settings → Setup and select each row under Permissions. Each one opens the Android screen or prompt that allows it, and the row shows a check when you come back.

If you installed Deck from an APK file, Android 13 and later block Notification access and Accessibility at first. If Android says the setting is restricted, open App info for Deck, then ⋮, and select **Allow restricted settings**. Setup shows a row for this when you need it.

Accessibility only lets Deck lock the screen and open the power menu, Quick Settings and Android's recent apps. Deck can't read what's on the screen.

### Shizuku (ADB)

1. Install Shizuku from [shizuku.rikka.app](https://shizuku.rikka.app/), or select **Get** on the Shizuku row in Setup.
2. Start Shizuku, following its own guide. Without root, it starts with Wireless debugging. You need to start it again after each restart of the device.
3. Back in Setup, select **Allow** on the Shizuku row and allow Deck in Shizuku's prompt.
4. Select **All permissions** at the top of Permissions to allow the rest in one go.

Setup hides the Shizuku row on rooted devices, since root already covers it.

### Root

Select the Root row in Setup. Your root manager asks whether to allow Deck. Then select **All permissions** at the top of Permissions.

Deck only asks for root when you select the Root row, or once on its first start, so the root manager's prompt doesn't show at every start.
