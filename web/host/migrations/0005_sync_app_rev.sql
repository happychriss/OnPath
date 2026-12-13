-- How far the phone app has read a mailbox (web/host/src/sync.js, docs/design/web-sync.md §8): the highest revision its
-- GET handed out. The browser says a tour is on the phone once the revision it wrote is at most this – exact, unlike the
-- minute of app_seen (Chriss's first install 2026-12-13: „noch nicht auf dem Handy“ stayed although the phone had it).
-- Written only when it grows. No IP, no device id.
ALTER TABLE mailbox ADD COLUMN app_rev INTEGER;
