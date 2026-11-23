# Rules from past threads

Raw material, not a guide. Collected from the 35 T3 Code threads in this project (2026-11-21 to 11-22): the rules you gave agents more than once, filed under the guide they belong in. (n) = number of threads it came up in. Delete this file once the guides are written.

## foundations/principles
- Standard Material 3 Expressive, not console look-alikes (no Switch-style underlined tabs, flat back buttons). (4) "more standard android material 3 looking like the rest of the app… less like Switch with the underlines."
- Reuse existing patterns and build reusable components so screens stay consistent. (6) "Make the app grid a reusable component to ensure that the're both consistent."
- Touch and gamepad get the same features; drop buttons that another input already covers (X once swipe works). (6) "Remove the X button since now you can swipe."
- Keep it minimal and clean. (2) "keep it minimal and clean"

## foundations/copy
- Minimal text: no subtitles or flavor text, most settings need no description, status goes in focus labels or dynamic icons. (3) "Most settings should not need descriptions."
- Plain words; you reject jargon names. (1) "I don't like 'active' and dont love 'background'."
- A short hint line beats an extra button; agents should propose better wording. (2) "say something along the lines of 'This is the deck - it's empty right now'"
- Open question: an agent added descriptive subtitles to the timeout options in Integrations and you didn't object.

## foundations/color-and-shape
- Pure black background; theme colors, never hardcoded ones (no red warnings, no edge glows). (4) "Instead of making the close confirmation (button and glow) red use theme colors."
- Every color looks like what it is and has a bright and a dim version; state is shown by brightness. (2) "bright when it's the current scene"
- Reuse the same colors, shapes and backgrounds as the rest of the UI (rounded square, not cookie). (3) "Use the same rounded square shape … instead of the cookie shape"
- Selected states are unmistakable; different choices look different. (2) "Circle and Square shape looks the same in the edit panel."
- Controls look different from read-only displays. (1) "so they look different from progress bars."

## foundations/spacing-and-layout
- Precise spacing: even gaps, square cells, centered dividers, focus-ring corners that match the tile, room around icon parts. (5) "grid cells are perfectly square and the gap between cells is also the same."
- Hit areas match visuals; handles are small and not overdrawn. (2) "The hitbox and the visual don't seam to match up that well. I tend to miss it."
- Content fits its box: no jitter, flicker or odd cropping; art fills the tile. (3) "The icon doesn't fill the space correctly."
- Ignore the system DPI. (1)

## foundations/icons
- Icons default to one that fits the source; make it obvious when the default is in use. (2) "default to an appropriate icon based on the source."
- Badges: bigger, outlined in the widget's own background color, no circle behind. (1) "The icon outline should use the background color of the widget"

## foundations/motion
- No idle animation on the deck screen outside edit mode. (1, strong) "nothing on the deck screen should have idle animations like this unless in edit mode or explicitly asked for."
- Springs only where a bounce is deliberate; none on sliders. (1) "avoid using spring animations too much and only where appropriate."
- Fast, parallel, physical; no sequential steps, no snap at the end. (2) "the background fade in THEN the apps slide in making the animation really slow."
- Drag, resize and dismiss track the finger 1:1; colors change continuously during a swipe. (3) "The dismiss animation for notification is not 1-1"
- Ignore the system animation scale. (1)
- Animations are expected; if you leave one out, explain why. (1)

## input/gamepad-focus
- Controller support is first class everywhere except the deck grid; every screen opens with something focused. (3) "Auto focus the top left app in the app grid. Do the same for other menus."
- Focus is never lost or reset, stays inside the top layer, is kept between menus. Closing a keyboard or sub-editor returns focus to what opened it. Most repeated frustration. (6) "Closing the keyboard focuses the edit title button again so focus is never lost. Be sure this works with touch"
- A enters a control, Left/Right adjusts, A or B leaves. B goes back one level, not out of the whole panel. (3) "Pressing B should just confirm the name change and go back to the 'Edit name' 'change icon' menu"
- The d-pad never changes pages by accident; scope bindings to their screen. (2) "Be sure it doesn't do this else where like settings or deck mode."
- Focus rings never get clipped. (2) "Focus ring on selected action gets cut off"

## input/touch-and-gestures
- Editing works like a normal Android launcher: widgets reflow on drop. (3)
- Drag rearranging does the obvious thing: swap, or nudge the row over. (1) "the obvious thing of swapping the widgets around is done"

## components/settings
- Long option lists go behind a button that opens a picker popup. (5) "just put a button you can press to open popup with all the options (like the icon picker)."
- New options are switches with sensible defaults; extras are off by default. (2) "A switch to toggle it on and off. It's off by default"
- Show a follow-up option only when it applies. (3) "If blank screen is selected then show another setting for 'Sleep after'"
- Settings for one screen go in that screen's tab, with links between tabs; matching features get matching settings. (4) "Give the launcher it's own screen timeout. Similar to deck mode"
- Preview changes live while adjusting. (1) "Preview the brightness when adjust settings brightness sliders"
- Sensible defaults: new pages copy the current page's settings, a fresh install starts pure black. (1)

## components/menus-and-tabs
- Menus are simple vertical rows; one entry point plus a confirm popup beats several buttons. (3) "menus should be laid out as simple rows of options."

## components/pickers
- Grouped (by provider or area), with icons, searchable when long, default clearly marked. (4)

## components/popups
- No X buttons and no rows that duplicate a tap (Open); popups still need a way back. (3) "Remove the X from the app info popup" / "Also remove the redundant Open button"
- Nothing destructive without a confirm or a way back (recently removed, forgotten after a day). (2)

## components/text-entry
- Replace an inline field with an "Edit name" button that starts editing; cursor at the end. (1) "Swap the input field with an 'Edit name' button."
- Gboard fullscreen input is rejected. (1)

## components/sliders
- Follow the finger, no jumping back after release, don't flood slow devices, seek on release. (3) "Only send the seek on release."

## components/empty-and-offline
- No rows of zeros when disconnected; show the item's real name. (1) "When the host is disconnected don't show a bunch of zeros. Also show the limit name"
- Introduce the feature on a fresh install with a hint, not a button. (1)

## widgets/widget-design
- Every widget gets the same label and icon options. (1) "add an option to display a text label and icon like every other widget."
- User styling overrides endpoint styling. (1)

## widgets/live-controls
- Optimistic: show the result right away, revert only if nothing confirms within about 3 s; a success never flashes as an error. (3) "only switch icon if the play/pause doesn't get reciprocated for a while like 3 seconds"

## widgets/integrations
- Integrations are first-class sources in Add widget (like This device, a PC, Web), with basic types plus an entity picker; no generic REST hacks. (2) "The Home assistant integration should be less janky, more user friendly"
- Setup is a friendly wizard; integrations support more than one instance. (2) "it should be more wizzard like and user friendly for on boarding"

## desktop/desktop-app
- The desktop matches the deck exactly and shares its code. (1, repeated) "Are you sure you're sharing as much code between them as you can"
- The live-preview sidebar sits opposite the widget and hides while moving, resizing or changing pages. (2)

## workflow/planning
- Big features: ask questions, look at similar products, discuss the plan, build in phases. (5) "Don't implement everything at once." / "Look at how other macro pads work like stream deck… Ask questions"
- Do every part of the request. (1) "You forgot to 'Also log every page…'"
- Stop or skip when it turns out infeasible, but don't give up too early: the device is rooted. (3) "If this isn't easy to fix then ignore it" / "Remember the system is rooted so you should have access to do anything."
- When asked to investigate or list, don't change anything. (2) "make a list of them but do not make any changes."
- Fix the root cause, not the symptom. (1)

## workflow/safety
- Stay inside Deck on the live device; don't open other apps. (1) "Don't go into apps!"
- Put real home devices back as they were. (1)
- Don't install while another agent is using the device. (1) "Dont upload a build for this. Another agent is working"
- Desktop tests stay invisible: no windows in GNOME. (1) "every time you said you're testing something offline it's actually shown a window in gnome."

## workflow/docs-and-screenshots
- Write taste rules down (now: these guides); keep the README short and for people. (6) "Keep the readme lean and for humans to read."
- Update reference screenshots with UI changes; add new ones for new screens and popups. (1)

## testing/*
- A compile isn't a test: check UI behavior on the device, under the exact condition described. (3) "This doesn't work. Go ahead and test on device" / "The slider gap bug only happens in edit mode."
- Follow the testing instruction: no testing when told, a build only when asked for one, don't over-test. (6) "Thats enough testing it works." / "Don't worry about testing the fix. Ill test myself"

## testing/performance
- Measure smoothness, don't eyeball it. (1) "Find a good way of testing and quantifying the smoothness of this animation."

## Recurring problems with agents
- Gamepad focus lost after a change (most common).
- "Fixed" after only compiling; fixes that caused regressions.
- Parallel agents overwriting each other's work, or bringing back rejected styles.
- Spacing and alignment taking several rounds.
- Skipped parts of a request; shallow first versions (Home Assistant); desktop drifting from the deck.
