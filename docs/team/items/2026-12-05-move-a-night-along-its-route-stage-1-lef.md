# Move a night along its route, stage 1 leftovers

- [ ] **Move a night along its route, stage 1 leftovers** (donald 05.12., `feat/move-night-no-routing`): the marker snaps only on release, not while dragging; after a reload the drag is routed again (moveCut reads the session's leg memory only); detour points on the stretch are routed. Shared code touched: `core/…/LegSplit.kt` (join, moveCut; the app does not call them).
