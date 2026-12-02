# Map loading: the time estimate is unreliable

- **Map loading: the time estimate is unreliable** (owner 2026-11-29 12:04, „immer noch extrem unzuverlässig“, at a new place on the phone): no picture / log yet (Pixel was not on USB). donald's three suspects from the code, none proven on the phone: the countdown shows the minimum and is never raised (`WaitProgress.kt:272`); `TimeLeft` covers only the running step; without a server estimate flat 180 s / 9 MB a region (`PrepareProgress.DEFAULT_S`, `MapWaitRules.kt:128`). Order follows once the evidence is there; test first.
