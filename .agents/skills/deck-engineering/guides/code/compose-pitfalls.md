# Compose pitfalls

Bugs we've already hit. Check for these when touching state, gestures or input.

## State

- **No state writes in constructors.** `MainViewModel` and `DeckLink` can be created inside a composition, where state can't be written. Pass the starting value to `mutableStateOf(initial)` instead. This covers everything they call while starting, too: write inside the coroutine they launch. It only crashes once there's data to load (a plugin added), so test with some.
- **Pagers keep their page by key** when pages are reordered. Track pages by id, never by index.
- **Pass a lambda, not `::localFun`,** as a composable's callback. Compose can keep a reference to a local function from an earlier composition, still holding the values it saw then: the UI scale stepper used to step from a stale scale, so it skipped back over 100%.

## Gestures

- **Drag and resize previews:** compute them from the geometry at gesture start plus the pointer delta. Never compute from the already-previewed layout: the error compounds by one cell each time.
- **Gesture endings:** a gesture can stop without its end callback, so clean up in `try/finally`. Coroutines launched from drag callbacks can run after the gesture ends, so they must not write gesture state. A cancelled gesture ends with a fake, already-consumed release, so check `isConsumed` before treating an up as a drop.
- **Widget previews keep their (disabled) click handlers,** and those take presses first. That's why the desktop editor reads input in `PointerEventPass.Initial`.
- **The deck is single-pointer** (`MainActivity.dispatchPrimaryOnly`). Extra fingers are dropped. Don't add multi-touch gestures to the deck.

## Gamepad and keyboard

- **Deck mode ignores the gamepad** except B and Home (`isPadKey` in `MainActivity`). Held-A repeats are dropped (`CONFIRM_KEYS`).
- **Overlays need a `FocusLayer`** (`ui/Focus.kt`) to keep gamepad focus inside them. Deck mode is touch-only (`noFocus`).
- **Moving focus before something disappears** (a row that hides itself, a keyboard closing, a panel swapping content): call `requestFocus()` on the new target before the old one leaves, or focus falls to nothing ([gamepad](../../../deck-design/guides/input/gamepad.md) rule 4).
- **Gboard ignores `IME_FLAG_NO_FULLSCREEN`.** Use `InlineKeyboard` from `ui/Focus.kt`, which adds `IME_FLAG_NO_EXTRACT_UI`.

## Drawing and motion

- `lerp(Color, Color)` blends in Oklab, so a small blend from black stays black. Use `copy(alpha = …)` for faint overlays.
- Springs on `0..1` values or cell units need a sub-pixel `visibilityThreshold`, or they stop early and snap.
- In-app motion ignores the system animator duration scale: `MainActivity` pins it to 1. Don't rely on the system setting.
- **ColorBlendr's monochrome theme** turns every dynamic `*Container` color pure black. The shared `Theme.kt` rebuilds containers that come out darker than their surface. Check contrast on the device.

## A step's leaving content can steal focus

During an `AnimatedContent` change, the content on its way out is still composed. Its `autoFocus` can take focus (after touch, when the input mode flips back to keyboard) and then drop it when it's removed, leaving nothing focused. A screen that handles the d-pad itself should take focus back whenever it loses it (the wizard's `holding` in `Onboarding.kt`).
