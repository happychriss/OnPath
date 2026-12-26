# First route's fit pulls the map off a place picked meanwhile

- [app] **First route's fit pulls the map off a place picked meanwhile** (read only, cloud 2026-12-25): not after Undo / Redo (`PlanEditState.step` sends no FitNext), but a search pick while the FIRST route (or a place's route, a loaded route) is still calculating is not counted as a touch in `MapViewSlice.fitFirstRoute`; the place's menu then closes (onGone). The planner counts it since `fix/search-best-first` (`placeShown` in main.ts).
