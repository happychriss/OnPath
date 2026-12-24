# planner: first search of a session can lift the town later

- **planner: first search of a session can lift the town later** (review 0.18.24): towns.bin (~1.2 MB) arrives after the 1.5 s wait → search runs again, goalsFirst lifts the exact town over rows already shown (web/app/src/search.ts:255-267). Load the list when the search field gets focus.
