# [donald] Main thread, the two left

- **[donald] Main thread, the two left** (S10 2026-12-04): `NavSessionStore.save` 943 ms (fsync behind a 750 MB join; moving it safely needs one writer per folder for the command order); speech 1 s (the voice loads on the main thread, measurable on a phone only).
