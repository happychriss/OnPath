# Navigation cues – vibration, screen, lock screen

## Idea
While the user follows a route, three things tell them where to go: a **vibration** felt in the pocket or on the
handlebar, the **screen**, and the **lock screen / notification**. They work together and must stay consistent: when
one changes, check the other two.

The vibration is picky, looking is free. A buzz at every junction teaches the user to ignore it, so the phone only
vibrates where one could really go wrong. The notification and the map name or show every junction, because reading
them costs nothing.

Hike and bike follow the same rules; only the timing (seconds of walking or riding ahead) and the way classes differ.
All bike profiles behave the same here.

## Requirements
**Junction vibration**
1. One setting chooses how turns are told: off, vibration, or voice (the default) – either voice or vibration, never
   both. When the voice cannot speak (no voice ready, media volume at zero) the phone vibrates instead.
2. One pulse means left, two pulses mean right; a roundabout or U-turn vibrates by its side.
3. Only junctions where one could go wrong vibrate: clear turns, forks into a similar way, roundabouts, U-turns.
   Going straight on along the clearly straightest way, or following the trail or street one is on, stays quiet.
4. Two opposite turns very close together count as one sideways step: nearly straight on stays quiet, otherwise only
   the turn of the step's way vibrates.
5. Leaving the way one is on for a smaller way while that way goes on always vibrates, even straight on (off the forest
   road onto a path, off the street onto a field track).
6. On foot all kinds of path count as one class, whatever their surface; on the bike the profile's own classes decide.
7. The cue comes a few seconds before the junction at the current speed, more seconds on foot than on the bike, within
   a minimum and maximum distance; the speed is the recent highest GPS speed.
8. When the next junction worth a cue follows shortly after, one cue comes before the first.
9. Off the route, junction cues stop; a passed junction never vibrates late.
10. A GPX track or a straight line has no junction cues; a route without way data cues every junction except slight
    bends.
11. All navigation vibrations pass Do Not Disturb, silent mode and the phone's touch-vibration setting, and are felt
    with the screen off. Phone setup can play the real junction patterns as a test.

**Other vibrations**
12. Off the route: a long pattern once the user is clearly off the route – only after the route was reached once on
    this tour; with the voice on it is said instead. Settings switch the warning and its vibration (both on by default).
13. A start far away from the route never vibrates; it is a calm, silent question.
14. Moving while paused, and a tour that could not be saved, always vibrate with the long pattern.

**Screen**
15. On foot a setting keeps the screen on while navigating (on by default). On the bike the screen is always on,
    smart (the default), or like the phone.
16. In the pocket (proximity sensor covered for a moment without a break, longer on the bike so a hand reaching for the
    handlebar phone does not count) the screen goes off on the Navigate map; uncovered it comes back.
17. Covered for a long time, the phone sleeps normally; the recording goes on.
18. Without a proximity sensor the screen simply stays on.
19. Smart (bike only): far from the next event a black rest view shows the next turn's sign, the distance to it, time left, metres
    still to climb (while there are any) and arrival, and the map draws nothing under it.
20. Smart shows the map shortly before each event (every junction except slight bends, roundabouts, the destination)
    until shortly after it, for a while after any touch, and while something needs the user (off route, a question,
    GPS lost, paused, map moved by hand, a dialog).

**Lock screen and notification**
21. Following a route, the tour notification shows on the lock screen without sound, vibration or popup; a plain
    recording uses a quieter one. Switching between them never restarts the recording.
22. The notification names the next junction close ahead (every junction, also quiet ones), else the distance to go,
    or the status (paused, searching GPS, off route); below it time to go, arrival and distance left. Its buttons are
    pause and resume, never stop.
23. Off the route, a question offers a new route or keeping the original; it can be answered on the lock screen and
    stays until answered or back on the route.
24. A far start is always a silent question (guide me, or just record); the status stays recording, never off route.
25. While a tour runs in Navigate, the power button shows Navigate over the lock screen without unlocking; Plan, my
    routes and settings ask to unlock first.
26. Notification permission is asked once in the setup guide; saying later explains it in one sentence there and
    never again on a tour.
