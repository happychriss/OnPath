# Handoff – laptop (HP planner), 2026-11-29 ~21:45

The session got long (context); a fresh laptop thread takes over from here. Everything below is on `main` unless named.

## Live tonight (planner)
- Mirror note „Auf dem Handy mit anderer Routenberechnung geplant …“ gone (ce227eebd).
- Search signs in one row (a8ef8362c), one search field in a multi-day day (756695a89).
- „Deinen alten Plan wiederherstellen?“ gone, Zuletzt keeps the replaced plan's own name (aed2bd4d2, b7ab55606, parity b42cc8050).
- Day list: a tap shows the day, the plan-blue pencil in front opens it (b972e0532, owner „option a“).
- Tracker colours / fixes / logo from the tracker thread deployed with them.

## Open, with the owner's word where given
1. **Tag 4 / plans carry their way setting and day ends** (captain 21:43, owner agreed): the format is led by donald's thread
   „Tag 4 auf dem Handy richtigstellen“; the planner reads against it, then test first (München → Venedig link: same length,
   climb and days on planner and phone whatever the opening device's setting; „Mehr“: 605 km, Tag 4 Hotel → Pension 21,6 km),
   write the way setting + open day ends into every plan, read them on open (device setting only for new plans), old plans
   without the fields route as today, app 0.18.14 reads new plans. Live together with donald, parity.json in the same step,
   each merge needs the owner's own word in the thread. Also: the planner column for „every setting that changes the line“
   (marked trails level `Engine.setMarkedTrails` / routing fingerprint, activity + T level, pace? – check `routingFingerprint`).
   My earlier LegSplit guess for Tag 4 was not the cause (it was the way setting); a stop set on a line still keeps the old
   line without routing (WebLegSplitTest) – worth a look under the same rule.
2. **Three ways of waiting** (owner: 400 ms / 5 s; `docs/team/items/2026-11-29-three-ways-of-waiting.md`, shared doc
   „OnPath: Was heute Warten zeigt“ has the planner column): build after the map-loading branches are on main, together with
   donald; planner: the pill replaces run bar, beside-sign spinners, strip spinners; one value in one place.
3. **All kinds of places from zoom 13**: donald changes make_style.py; my override branch `laptop/poi-zoom-13` (6c5171292)
   is obsolete – bring only its parity-smoke check to main once donald's style is there, then delete the branch.
4. Branches to delete: `laptop/no-routing-note`, `laptop/no-restore-ask` (both merged).
5. Parked item: `docs/team/items/2026-11-29-browser-track-for-long-legs.md`.

## Local facts
- Segments for local smokes: `/tmp/claude-1001/…/scratchpad/segments` (E10_N45, E5_N50 from brouter.de) – the scratchpad is
  wiped on restart; download again as web.yml does.
- Day-4 probes (plan code, not for the repo: it names lodgings): scratchpad `day4/`.
