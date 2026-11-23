---
name: screenshots
description: Steps for capturing and updating Deck's reference screenshots in screenshots/, for both the deck and the desktop app. Use after changing how a screen or popup looks, or when adding one.
---

# Screenshots

`screenshots/README.md` lists every reference screenshot as a tree of screens, and the images sit next to it under `screenshots/deck/` and `screenshots/desktop/`.

## 1. Find what changed

List the screens and popups your change affects, using the tree in `screenshots/README.md`. A new screen or popup gets a new file and a new entry in the right place in the tree.

Done when you have the list of files to replace or add.

## 2. Capture the deck

Take your turn first ([deck-device](../deck-engineering/guides/testing/deck-device.md#taking-turns)), install the build with the change, and open each screen.

```sh
adb -s <serial> exec-out screencap -p > screenshots/deck/<area>/<name>.png
```

- Use the layout that's on the deck. To show something that isn't there, use a temporary page and restore the layout afterwards ([deck-device](../deck-engineering/guides/testing/deck-device.md#back-up-and-restore-the-layout)).
- Wake the deck first: if it's dimmed, the first tap only wakes it.
- Stay inside Deck.

Done when every deck file on your list is replaced, and the layout matches its backup.

## 3. Capture the desktop

Render offscreen, with no window ([desktop testing](../deck-engineering/guides/testing/desktop.md)):

```sh
desktop/build/compose/binaries/main/app/Deck/bin/Deck --snapshot screenshots/desktop/<area>/<name>.png --snapshot-input "c:x,y w"
```

- Render once without input to find coordinates (the window is 1360×860).
- Click only navigation and the editor. Buttons on other screens still act.
- This replaces your running desktop app. Restart it afterwards.

Done when every desktop file on your list is replaced and the user's desktop app is running again.

## 4. Update the list

Add entries for new files to `screenshots/README.md`, and remove entries for screens that no longer exist (and their images).

Done when every image in `screenshots/` has an entry and every entry has an image.
