# Recording and a busy screen

## Idea
The recording is the one thing that must never suffer. Every GPS fix is handled the moment it arrives and its point
is stored at once, whatever the screen is doing. Handling a fix is small work, so it never makes the map stutter; and a
busy or slow screen never delays or drops a point.

## Requirements
1. Every kept point is written to the phone's storage as soon as it arrives, never held only in memory.
2. Recording never loses a point when the screen is busy, the app is left, or the screen is off.
3. Handling a fix (position, off-route check, cues, voice, pace, storing the point) never makes the screen stutter.
4. A long stall of the app is noted in the problems log, so a slow phone shows on a tour.
5. A change to what happens on each fix is measured before and after with the repeatable measurement on the emulator.
