# [donald] Main thread, the two left

- **[donald] Main thread, the two left** (S10 2026-12-04): `NavSessionStore.save` 943 ms (fsync behind a 750 MB join; moving it safely needs one writer per folder for the command order); speech 1 s (the voice loads on the main thread, measurable on a phone only).

**`NavSessionStore.save`: built 2026-12-14**, branch fix/nav-save-no-wait (captain's go 13:52Z). Measured on the Pixel 7 with
the real classes outside the app, 3,000–20,000 points, 750 MB written beside it: the app's write stood 2.3–3 s (max 3.2), the
service's up to 3.5 s; a write without the fsync 10 ms (max 0.15 s). So no writer thread: both files are written and renamed at
once in the same locked order, the fsync follows (`data/SyncLater`); the service knows whose file it is without reading it again.
After the change, same measurement: median 12–182 ms, max 267 ms while 750 MB are written. Crash or kill: nothing lost. The phone off in that moment (0.8 s at most measured): the file may be gone – `FollowMemory` (boot
count + what is followed, in `trip-pace.json`) builds the guidance from the saved plan / track again, or the card says „Ohne Route
weiter“. Parity: app only. **Left: speech 1 s** (the voice loads on the main thread).
