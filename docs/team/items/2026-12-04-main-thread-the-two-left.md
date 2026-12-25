# [donald] Main thread, the two left

- **[donald] Main thread, the two left** (S10 2026-12-04): `NavSessionStore.save` 943 ms (fsync behind a 750 MB join; moving it safely needs one writer per folder for the command order); speech 1 s (the voice loads on the main thread, measurable on a phone only).

**`NavSessionStore.save`: built 2026-12-14**, branch fix/nav-save-no-wait (captain's go 13:52Z). Measured on the Pixel 7 with
the real classes outside the app, 3,000–20,000 points, 750 MB written beside it: the app's write stood 2.3–3 s (max 3.2), the
service's up to 3.5 s; a write without the fsync 10 ms (max 0.15 s). So no writer thread: both files are written and renamed at
once in the same locked order, the fsync follows (`data/SyncLater`); the service knows whose file it is without reading it again.
After the change, same measurement: median 12–182 ms, max 267 ms while 750 MB are written. Crash or kill: nothing lost. The phone off in that moment (0.8 s at most measured): the file may be gone – `FollowMemory` (boot
count + what is followed, in `trip-pace.json`) builds the guidance from the saved plan / track again, or the card says „Ohne Route
weiter“. Parity: app only. On main 7a99a2f6c; Pixel 7 with that build 2026-12-14: killed
three times (once 0.3 s after „Los geht's“) and force-stopped once during a navigation – the route and the guidance were back each time.

**Speech: built 2026-12-14**, branch fix/voice-off-main (captain's go 15:57Z). What asks the engine while it loads (engines, voices,
setting the voice, closing it) runs on a thread per engine in `Speaker`; the state stays on the main thread, a late answer of an
older start is dropped, every voice language is compared once. A slow reading is waited for (GitHub's emulator once took more than 2.5 s: with a 2.5 s watch the voice was given up, E2E run
49396929598); one that takes 20 s counts as hung: vibration and a new start, as for a silent engine. A direction that waits for it more than 3 s is vibrated (inside the 6 s of VoiceOutage) and dropped; the voice stays. Longest stand of the main
thread per start, debug build, 12 starts each, before → after: Pixel 7 (474 voices) idle 77–171 → 9–51 ms; beside 8 busy loops
122 ms – 10.7 s → 15–63 ms; emulator idle 23–51 → 2–34 ms, beside 12 busy loops 99–257 → 14–78 ms. The S10 was not measured again.
Parity: app only.
