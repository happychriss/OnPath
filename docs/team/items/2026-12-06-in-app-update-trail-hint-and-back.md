# In-app update: log trail, hint, Back from the permission screen

- **Found:** donald, Pixel 7, 2026-12-06 ~01:35–01:40 UTC, Part C of the pre-release test-725c9f7c2 (update through the app).
- **Parity:** app only (the planner has no updater).

## State (2026-12-07)

1. **Trail – done** (`feat/update-trail-steps`, test `UpdateTrailTest`): one `events.log` line (area `update`) per step –
   check result with the offered version, asked during a tour / put off until after it, permission screen opened and
   back (allowed / not), download started and done with the sha256, Android installer opened, back from the installer
   without installing (cancelled or failed there), download stopped. Errors also go to `Problems.warn`.
2. **After the permission the update goes on by itself – done** (`backFromPermission`, `UpdateContinuesAfterPermissionTest`).
   **Open, waits for Chriss:** the wording of `msg_update_download_failed` (owner words stay).
3. **Back from Android's permission screen returns to OnPath – done** (opened from the Activity without NEW_TASK,
   `UpdatePermissionBackTest`).

- **Pictures (project library):** `vorab725-6b1-hinweis-erneut-tippen.png`, `vorab725-6a-angebot.png`.

## State (2026-12-14, checked on main 5c329673d)

All three are built, on main and released since 0.18.20; the update tests are green. Only the words are left (Chriss): `msg_update_download_failed`
stands for every failure of `AppUpdates.install` – no network, a damaged file (wrong sha256), no space, Android's installer not
opened. Proposal: „Das Update hat nicht geklappt. Prüfe die Internetverbindung und tippe noch einmal auf „Installieren“. Deine
aktuelle Version funktioniert weiter.“ / "The update did not work. Check the internet connection and tap Install again. Your
current version keeps working."
