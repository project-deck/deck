# Text entry

<!-- Edit buttons instead of inline fields, keyboard behavior, cursor position. -->
 ## With gamepad input
 
 On-screen keyboard (OSK) should only be shown when user presses A. Then the either put the cursor at the end or select the whole text to overwrite it.
 
 Ensure that the keyboard is properly dismissed with B or the OSK enter/done/send button. A common bug is the whole dialog is dismissed when B is pressed rather than just the keyboard.
 
 Ensure that dismissing the keyboard properly returns focus.
