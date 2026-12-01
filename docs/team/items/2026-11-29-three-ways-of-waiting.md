# Waiting has three faces, everywhere (owner 2026-11-29 20:48 / 20:52 UTC)

Owner: „mit dem Warten haben wir jetzt wieder Schrott gemacht und verschiedene Wartemethoden drin. … Eigentlich brauchen
wir doch nur entweder gar nichts, dann passiert es quasi fast sofort, oder irgendwie so eine Schlaufe, wenn man ein paar
Sekunden warten muss, sagen wir 3 oder 4 Sekunden, … und ansonsten die Box.“ Before that: „ja zum Kreisel“ (picture
`warten-vorschlag-3.png`: a white pill with a spinner in the middle of the map).

The rule, for app and planner alike:

1. Almost at once → nothing is shown.
2. A few seconds → one loop (the white pill with the spinner).
3. Longer → the box (the wait window: step, estimate, Cancel).

Never two signs at once („one motion while waiting“, 2026-11-27). Everything else that shows waiting today – the blue ring,
the small spinner in the sheet, the planner's run bar and pale route – is replaced by one of the three or goes.

**Limits, owner 21:13 „ja, die 5 sec sind ok“ (replaces his 3 s of 20:52 – on his Pixel's log of the day 3 s meant 7 boxes
in 40 routes, 5 s meant 5): under about 0.4 s nothing, up to 5 s the pill with the spinner, from 5 s the box** – the same in app and planner, one value in one place. Still open: the
sentence in the box. Background work that the user does not wait for (surroundings loading, the rest of a
multi-day trip) is not waiting and keeps its own quiet state.

Order: an inventory of every wait sign in app and planner first; built after the map-loading branches are on main.

**2026-11-30 21:43, Chriss (a new goal in Bonn, 0.18.15):** „dort kam erst kurz eine pille und dann das overlay - reicht das
overlay hier aus - denke ich.“ Measured (Pixel 7, 27–30 Nov, own point / search, area built): 12.0 s the shortest, usually
16–55 s. So a map the user asked for opens the box at 0.4 s without the pill (`WaitForm.of(map = true)`), on
`feat/map-build-window`, next release. Since 22:02 the first map at the
start too („erst die pille und dann der screen“), after the setup is closed. Unchanged: routing data alone, routes, round trips, background.
