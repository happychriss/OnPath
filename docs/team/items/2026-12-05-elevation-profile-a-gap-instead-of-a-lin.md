# [laptop + donald] Elevation profile: a gap instead of a line over a stretch without a route

- **[laptop + donald] Elevation profile: a gap instead of a line over a stretch without a route** (rule 2; picture in `items/2026-12-05-browser-to-phone.md`). Cause: `ProfileData.of` (`core/…/routing/ProfileData.kt:19–27`) joins across the straight piece; planner `profile.ts:72, 87`, app `ElevationProfile.kt:228–232, 244–263`. Fix: break points in ProfileData (>200 m without height), both drawers start anew there.
