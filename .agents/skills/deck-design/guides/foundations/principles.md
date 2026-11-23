# Principles

The first rule is that any rule can be broken if under special circumstances or explicitly asked to.


## Rules for Gamepad (D-Pad) Input

Note: Gamepad input is not supported on Deck mode. Never show

#### 1. The Deck Home Launcher is a Gamepad first UI

D-Pad navigation is a strict requirement. Everything should work with only a gamepad.

#### 2. D-Pad for navigation - Face buttons for mutation

Moving around with the D-Pad should never change settings or options. Only face button presses should change state.

Additionally (with the exception for tab/pagination controls) no new screens or menus should be opened simply on focus/hover of a control. For example never open a keyboard for simply focusing a input field.

#### 3. Predicable and reversible navigation

All navigation should be eclidian such that navigating right then left always takes you back to the same spot. The user should always be able to expect that doing the opposite thing will undo their navigation.

This also applies to opening menus or apps. Going back either with B or Android Back should focus the controls that was used to open the menu.

#### 4. Never loose focus

An element should always be in focus when using D-Pad. When opening a new menu a sensible first option should be automatically focused. This usually occurs as a bug either when dismissing keyboard input or a menu.

#### 5. D-Pad input shall always show the focus ring

Never rely on solely a state change like background color or scale to convey focus. Always show the focus ring.

#### 6. Focus the first item rather than the nearest

When navigating between flows such as from a sidebar to page content always focus the first item such as the top item in the page.

#### 7. Show enough up ahead during navigation

When navigating be sure that the entire content of the focused item is scrolled into view + some padding. Never have a focused element touch the edge or have related content such as a description cut off. Ideally show at least half of the next time in view.

The user should be able to scroll fully top to bottom using gamepad focus only and not need to rely on touch swipes.


## Rules for Touch Input

#### 1. Touch should never show a focus ring

Normally, touch inputs should never should a focus ring outside of special circumstances (such as deck edit mode).

#### 2. Support seamless handoff between Touch and Gamepad input

The user should be able to use controller or gamepad input whenever or whereever they want (except for Deck mode).

#### 3. Close (X) buttons

For popups only show an "X" close button when the panel fills up most of the screen and doesn't leave enough backdrop of the content behind for the user to tap. Small dialogs or popups usually don't need a close button, the user can just tap the backdrop.
