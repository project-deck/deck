# Spacing and layout


## Navigation

Most of the time navigation should always be 1 dimentional. For exmaple a vertical sidebar of tabs and a vertical page of settings. Every page should have a flow between controls and a perpendicular flow between sections/groups of controls generally. Only grids should have 2D navigation. This ensures that users can also predict where navigation leads.


## Grids

Grids should have even X and Y gap cell spacing and have perfectly square cells.


## Focus rings

Be sure to use the shared focus ring that has an idle animation for uniformity.

The ring should fit the shape on the focused control. Be sure to match border radius (ring radius = control radius + gap from ring to control) or for complex shapes fit the outline with a gap.

Only draw the ring around the main control and not additional floating content. For example App tiles draw the ring only around the app icon and not around the app name tooltip.


## Popups

Only show a close ("X") button when a popup big or fills most of the screen and doesn't leave much space for the user to tap the backdrop to close it. In this case put an "X" button on the top right of the popup.

If a popup has a header ensure that:
1. Vertical space is used efficiently. For example do not create 2 rows like a top row with the close button and a second row with header text or searh input.
2. Items are aligned with both other items in the header and the rest of the popup.
