# Pixel 7 check 05.12.2026 (donald) – 0.18.19 and the main build against the live planner 1252040c7

Pictures: `/mnt/project-files/pixel7-check-0512-*` (r1, r2, wb, p4). Own test trip (bike, 3 days, 113 km), no trip of the owner's.

Proven: 0.18.19 reads a trip of the new planner (tag 11, field 13) without a fault or crash; points, order, nights right.
The main build 5919a9552 (install -r, data kept, pairing kept): the day sheet shows all 3 days with the planner's numbers.
Plan link (way B): day sheet right. No crash in either round.

Open, nothing fixed:
1. **Three ascent numbers for one day.** Sheet (planner numbers, `PlanDays.kt:195`) / planner's elevation profile / day
   opened on the phone (own routing): day 1 ↑18 / ↑17 / ↑17, day 2 42.4 km ↑304 / ↑301 / 42.5 km ↑301, day 3 ↑409 / ↑399 / ↑400.
   The planner's sheet and its own profile differ too. Cause not proven.
2. **112 km in the head and in My routes, 113.0 km in the "Gesamt" row** after the sync. Cause not checked.
3. **Planner "Speichern unter neuem Namen" renamed the plan instead of copying it.** Not checked whether meant so.
4. A plan link of a synced trip makes a second plan of the same name (link copy 113 km, sync copy 112 km).
5. "Not calculated" offline (flight mode, no routing data): the missing leg dashed straight, "vorerst gerade Linie",
   "Offline: unvollständig"; the head shows no numbers at all (not for the calculated legs either), the destination
   row no km. Online the app fetched the rd5 itself and routed again.
6. WARN "Main thread blocked while leaving the app" (see the main-thread items).
