# Internal updates: rule (b) marks the tag already at the tap

- **From:** feat/internal-updates 37ee8c25e (night shift 2026-12-05). Rule (b) remembers a test build's tag (`lastInstalledTestTag`) as soon as „Installieren“ is tapped, before Android's install dialog.
- **Effect:** if the owner cancels Android's dialog, that test build is never offered again by the app – he needs the release link. Accepted for tonight (captain 2026-12-05 22:27).
- **Seen on the device:** Pixel 7 2026-12-06 ~01:40 UTC, test-725c9f7c2 stopped at Play Protect → „Du hast die neueste Version.“ although 8ee4ff06f still ran.
- **Done:** captain 2026-12-06 01:45 „Regel (b) fällt jetzt“ → branch fix/internal-updates-drop-rule-b (red test, then rule b + `lastInstalledTestTag` removed).
- **Proposal (taken):** drop rule (b). After a real install, rule (a) (published_at vs the running APK's `lastUpdateTime` + 2 min) already keeps the same build from being offered again. Keep the test case for (a) after an install; remove `lastInstalledTestTag`.
