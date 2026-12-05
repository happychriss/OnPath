# Planner: header total and day table total differ

- [ ] **Planner: header total and day table total differ** (HP 05.12., live): header „Gesamte Reise 33,5 km“, table „Gesamt 33,4 km“ (days 8,8 + 24,7); M4 picture: header 237 km, table 236,3 km, and the label „Gesamt“ overlaps its number. Cause not known; app not checked → HP reads.

**05.12. 17:41 (HP):** cause: head = router length (`wholeTrip`), „Gesamt“ = sum of the days (`DayTable.total`), two formats. Fix `fix/one-total-for-the-trip` e06e7281a: both the days' sum over `Format.distance`. Left over: the card in „Meine Touren“ (DayPickCard, `tour.distanceM`) still shows the router length – up to 0.1 km off the day sheet below 100 km, never on one screen. Not fixed, captain decides after the release.
