# In-app update: no log trail, hint names another button, Back lands in Android settings

- **Found:** donald, Pixel 7, 2026-12-06 ~01:35–01:40 UTC, Part C of the pre-release test-725c9f7c2 (8ee4ff06f with „Interne Updates“ on, update through the app).
- **Captain (2026-12-06 01:45):** three backlog points, not for tonight.

1. **No trail.** The whole in-app update flow writes nothing to `events.log` or `problems.json`: not the check, the offered tag, the download, the hand-off to Android's installer, nor the stop/cancel. Wanted: one events.log line per step (check result + tag, download done + sha, installer opened, permission screen opened), so a field report can show where an update stopped.
2. **Hint names a button that is labelled differently.** After „Installieren unbekannter Apps“ the app says „Erlaube OnPath, Updates zu installieren, und tippe dann noch einmal auf „Installieren“.“ – the button reads „test-725c9f7c2 herunterladen und installieren“ (for a release: „… herunterladen und installieren“). New wording only as a proposal to Chriss (owner words stay). Also: after granting, the app does not go on by itself – a second tap is needed; worth asking whether it should continue on return.
3. **Back from Android's permission screen.** The first BACK from „Installieren unbekannter Apps“ landed in Android's language settings, not in OnPath. Check how `AppUpdater.permissionIntent` starts the screen (task/flags) – Back should return to OnPath.

- **Pictures (project library):** `vorab725-6b1-hinweis-erneut-tippen.png`, `vorab725-6a-angebot.png`.
- **Parity:** app only (the planner has no updater).
