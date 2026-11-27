# Getting started

Deck runs on any Android 13+ device. You don't need root or special setup to try it, though higher access levels unlock more device controls.

| Level | What you get |
|---|---|
| **Stock** | Home, Deck mode, all integrations, and basic device controls with normal Android permissions. |
| **Shizuku (ADB)** | Adds direct Wi-Fi and Bluetooth toggles, vibration, restart and power off, Deck's own App switcher, and one-tap permission setup without root. |
| **Root** | Adds app previews in Deck's App switcher and keeps full access after reboots without restarting Shizuku. |

See [Access levels](access-levels.md) for the full feature breakdown.

## 0. Set up Shizuku or root (optional)

If you only want Stock features or just want to try Deck first, skip this step and go to [Install Deck](#1-install-deck).

### Shizuku (level 2)

Shizuku gives Deck ADB-level access without rooting your device. We recommend the maintained [thedjchi/Shizuku](https://github.com/thedjchi/Shizuku) fork, which stays up to date on newer Android versions and can auto-start after a reboot. The original [Shizuku](https://shizuku.rikka.app/) also works, though it isn't actively updated.

1. Download and install the APK from [thedjchi/Shizuku releases](https://github.com/thedjchi/Shizuku/releases).
2. Turn on **Developer options** on your Android device. Open Android's **Settings**, go to **About phone** or **About device**, and tap **Build number** 7 times.
3. Open **Developer options** in Android's **Settings** and turn on **Wireless debugging**. Your device must be on Wi-Fi.
4. Open Shizuku and follow its **Start via Wireless debugging** steps to pair and start the service.
5. Turn on auto-start in Shizuku's settings if you want it to reconnect after restarts. With the original Shizuku app, you have to start it again after each reboot.
6. After you install Deck, open **Settings**, then **Setup** in Deck, select **Shizuku**, and allow Deck when Shizuku asks. Then select **All permissions** to grant the rest in one step.

### Root (level 3)

> [!WARNING]
> Rooting unlocks your bootloader and modifies Android's system partition. Unlocking the bootloader erases all data on your device, can void your warranty, and can brick your device if done wrong. Some banking apps and games also refuse to run on rooted devices. Only root a device if you are comfortable troubleshooting Android.

1. Check whether your device allows unlocking the bootloader. Some phones and tablets lock it permanently. Search for `<your device model> unlock bootloader` on [XDA Forums](https://xdaforums.com/) or Reddit.
2. Back up any files you want to keep before unlocking the bootloader.
3. Follow a root guide written for your exact device model. Most guides use [Magisk](https://github.com/topjohnwu/Magisk) or [KernelSU](https://kernelsu.org/). Search for `<your device model> root guide`.
4. After you install Deck, open **Settings**, then **Setup** in Deck, and select **Root access**. Allow Deck in your root manager's prompt, then select **All permissions**.

## 1. Install Deck

1. On your Android device, go to [deck.ryly.dev/download](https://deck.ryly.dev/download) and download the latest Deck APK.
2. Open the downloaded `.apk` file. Tap the download notification, check your browser's **Downloads** menu, or open your **Files** app and look in the **Downloads** folder.
3. Tap **Install**. If Android asks for permission to install apps from your browser or Files app, open **Settings** in the prompt, turn on **Allow from this source**, and go back to finish installing.

### If Android blocks the install

- **Blocked APK download.** Your browser may say the file could be harmful. Select **Download anyway**.
- **Google Play Protect.** If Play Protect blocks the unrecognized app, expand **More details** and select **Install anyway**.
- **Samsung Auto Blocker.** On Samsung devices, turn off **Auto Blocker** under Android's **Settings**, **Security and privacy**, then install Deck.
- **Restricted settings.** Android 13 and later block **Notification access** and **Accessibility** for apps installed from an APK. If Android says a setting is restricted, open **App info** for Deck, open the top-right menu, and select **Allow restricted settings**. Deck's **Setup** screen also shows a row for this when you need it.

## 2. First-time setup

1. Open the Deck app.
2. On first launch, you should see the "Welcome to Deck" screen:

   ![Welcome to Deck](../screenshots/deck/onboarding/welcome.png)

3. Follow the setup wizard. You can change any of these settings later in **Settings**, or run the wizard again from **Settings**, **About**, **Run setup again**.

## 3. Install the desktop app and pair your deck

### Install the desktop app

1. On your computer, go to [deck.ryly.dev/download](https://deck.ryly.dev/download) and download Deck for Windows, macOS, or Linux.
2. Install or extract the download, then open Deck from your app menu. On Windows, use the Start menu. On macOS, use Applications or Spotlight. On Linux, use your app launcher.
3. On first start, the desktop app opens its setup wizard and waits for a deck to connect.

### Pair your deck

Make sure your deck and desktop are on the same Wi-Fi network. You can also connect by USB if you turn on **USB debugging** on your deck and turn on **Connect over USB** in the desktop app.

1. On your deck, open **Settings**, then **Integrations**, and select **Add desktop**. If you are still in the deck's setup wizard, select **Add desktop** on the **Connect** step.
2. Under **Nearby**, select your desktop.
3. If your desktop doesn't show up, enter one of the IP addresses shown in the desktop app under **Connect by address**, then select **Connect**.
4. Check that the 6-digit code matches on both screens, then select **Pair** on your desktop.
5. Finish the remaining steps in the desktop wizard to name your desktop and choose whether Deck starts at login.
