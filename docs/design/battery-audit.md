# Battery

## Idea
A tour day is long – six to fourteen hours, the phone mostly in the pocket with the screen off. The app saves power
only where nobody looks: in the background, in the pocket, with the screen off, while paused or resting. On screen it
runs at full speed and stays smooth – the user looking at it must never feel a power saving.

Saving power never costs the track: the GPS slows down but never stops during a tour, and every point is still stored.

How the screen behaves while navigating (pocket, rest view, smart screen on the bike) is in `navigation-cues.md`.

## Requirements
**On screen**
1. The map runs at the display's full rate while the user looks at it; there is no frame-rate cap.

**Tour running, nobody looking**
2. Recording and navigation run in a location foreground service; the app's screen is not needed with the screen off.
3. While paused the GPS runs slower, never off, and the phone may sleep between fixes.
4. While resting the GPS slows down and comes back to its normal rate as soon as the user moves.
5. The recording service uses GPS only, never network location.
6. The tour notification is only redrawn when its content changes.
7. The map draws nothing it does not need to: under the rest view and with the screen off it renders no frames.
8. Re-routing runs one job at a time, a newer job cancels the older one, and repeated attempts back off.

**App open**
9. While the app is visible and GPS is silent indoors, the map may use a rough network fix for the position; the
   recording never does. The app's own location stops when it is left.

**Battery settings**
10. The battery-optimisation hint is a quiet line in Settings, never a popup.
11. The tour summary shows no battery percentage.
