# Touch

#### 1. Touch doesn't show the focus ring

Touch input normally never shows a focus ring. Exceptions are where a tap selects rather than acts: a selected widget in edit mode, and an app tile on Home or in All apps (the first tap selects it, the second launches it).

#### 2. Switch between touch and gamepad seamlessly

The user can switch between touch and gamepad at any moment, anywhere except Deck mode. Neither input ever has to finish what the other started.

#### 3. Follow the finger 1:1

Drags, resizes, swipes and dismisses track the finger exactly, with no lag or easing while it's down. On release, finish or spring back based on distance and fling speed.

#### 4. Hit areas match what's drawn

What looks touchable is touchable, at the size it looks. Handles are small and precise, not oversized or overdrawn.

#### 5. No buttons that repeat a gesture

If a swipe or tap already does something, don't also add a button for it (an X on a notification you can swipe away). Popups still need a way back: tapping the backdrop ([popups](../components/popups.md)).

#### 6. Deck mode is single-touch

Only the first finger counts. Don't design multi-touch gestures for Deck mode.

#### 7. Waking is not pressing

The first tap after the screen dims only wakes it. It never also presses what's under the finger.

#### 8. Touches never fall through a screen

A full screen opened over another (All apps, Gallery, Settings, the wizard, a full-screen popup) takes every touch, even on its empty background. A tap that just misses one of its buttons must not reach Home under it (`ownTouches` in `App.kt`).
