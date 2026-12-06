# Voice and notifications: settled at setup, quiet on the way (owner 2026-11-29 12:39 UTC)

Owner, on the Pixel 8 with 0.18.13 after a fresh install:

1. Missing voice data is dealt with while setting up the phone – never before „Los geht's“.
2. A basic problem with the voice, or the media volume at 0: the phone vibrates instead. The vibration can be switched off
   (existing settings).
3. The notification permission (the tour on the lock screen) is asked exactly once. On „Später“ one line says that it is
   not shown and can be changed in the settings at any time. After that no card about it during a tour.

Found by donald: `RecordingService.voiceOn()` (line 1155) wants `Prefs.voiceHeard == YES`, so a fresh phone stays silent.
This was a written rule until today (`AppSettings.kt:74`: voice only after the test sentence was heard, until then it
vibrates). The owner's word replaces it: the voice speaks as soon as it is ready.

Build on a branch; main only with the owner's word. New words are proposals for him. Parity: app only (the planner neither
speaks nor asks for notifications).
