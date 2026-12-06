# The owner's test of 06.12. (planner 67a87e621, pre-release test-df3d31554) – findings

Kept by the captain. One line per finding; details in the role threads.

| Time (UTC) | Finding | State |
| --- | --- | --- |
| 16:25 | Search „Rom“ from Germany: only German places, Rome (Italy) missing | Cause: Photon's places request asked with the town bias (zoom 12), short prefix hits filled the five rows. Fix `fix/search-far-city-behind-namesake` 3f7637c4f (places request zoom 5, `FarCityBehindNamesakeTest`), captain's go |
| 16:27 | Boston: map there, „Offline: lädt …“ still loading | No bug: the window waited for three corridor cells of the route; closed when they joined (owner 16:34) |
| 16:32 | Planner: two small pills flash before the wait window when a new area loads | Laptop, `fix/planner-load-one-sign`: when a build is certain, the one window at once, no pill before it |
| 16:39 | Wait window reopened from the pill: the bar starts at 0 again | Rule: the bar belongs to the load, not to the window; never backwards. donald (app, `fix/wait-window-keeps-progress`), laptop (planner) – red test first |
| 16:42 | After several taps the „Karte lädt“ pill no longer opens the window | Rule: while the pill shows, every tap opens the window. Laptop (planner, likely place) and donald (app), in the same branches as the bar – red case first |
| 16:38 | Does the user see two loads (region z7–9, then detail)? | donald measures (finding only) |
| 16:41 | Wish, not a must: at detail zoom show the region view (z7–9, magnified) where no cell is, instead of the empty overview | After the release. Captain's estimate, not measured: possible in the shared style (`make_style.py region_view`: package layers go on above z9 outside the cells' cover); risk: a magnified map looks like a map that is there – it must stay clearly „not detailed“ and the „overview only“ hint stays. Proposal with pictures first |
| 16:44 | The owner's wording: the build window's title „Detailkarten für diese Gegend“ instead of „Karten für eine neue Gegend“ | Captain: one title always (something coarse always shows), no case rule; EN proposal „Detailed maps for this area“. donald: pictures app + planner on `feat/build-window-title-detail`, then the owner's yes |
| 16:46 | A tour saved in the planner arrives on the phone after pairing; its preview shows straight lines between the points, not the routed line | donald, `fix/synced-tour-preview-routed`: first what arrives (line or points only), when the phone routes, whether the area was on the phone; rule: never straight lines shown silently as the route. A protocol change (sending the line) is a proposal first |
