# [laptop] poipin-smoke (c) "the stop dragged off the POI: no longer pinned, the plain ②" is red

- **[laptop] poipin-smoke (c) "the stop dragged off the POI: no longer pinned, the plain ②" is red**, the same on main and on
  the night state (HP 2026-12-05). The test, not the planner (proven): it drags at the place remembered before the menu
  (`pb`, poipin-smoke.mjs:96, drag :108–111), but after menu and Escape ② lies 22 px lower (y 303 → 325) because the map
  moves once with the menu (PanOnce, 074cb525) – the press lands on the map, point and `pinned` stay. Since when: not
  proven (probably since PanOnce; last test change 00c63fe31). Fix without loosening: read ②'s box right before the drag
  and wait until the map stands still.
