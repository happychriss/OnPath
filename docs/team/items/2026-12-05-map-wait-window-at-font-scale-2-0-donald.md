# Map wait window at font scale 2.0 (donald 05.12.)

- **Map wait window at font scale 2.0 (donald 05.12.)** – the map window overflows and "Im Hintergrund laden" is half cut off, no scrolling; old and new (`feat/build-wait-text`) window alike. Pictures `/mnt/project-files/wartefenster-0512-*`.

**Built 2026-12-14** (captain's order; fix/wait-window-large-font). `WaitWindowView`: title, note, bar, steps, count, hint and
the mobile line scroll; the buttons stand fixed under them. Every wait window (map, route, round-trip search, the load sign)
uses this view. Seen before on the emulator at S10 size, font 2.0: with the server's day limit on mobile data the button was
gone, waiting for Wi-Fi „Jetzt über Mobilfunk laden“ was missing, and nothing scrolled. After: all buttons whole, also in
landscape. Kept by `WaitWindowLargestFontTest` (upright and landscape). While more text follows, the lower edge fades into the paper; the fade is gone at the end
(captain 2026-12-14; no scroll bar; the same `Modifier.fadeAtEdges` as the round-trip cards). Parity: app only – the planner's window has fixed px type and no
system font scale; its height at browser zoom was not checked.
