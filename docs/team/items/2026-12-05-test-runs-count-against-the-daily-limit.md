# Test runs count against the testers' daily limit

- **Seen:** 2026-12-05 ~21:55, the TEST map server reached its daily limit (160 builds, wait „day“, resumes 23:15) during donald's release chain and measurements.
- **Lesson (captain):** our measurements, chains and E2E runs use the same daily budget as the testers – a long test evening can lock testers out until the next window.
- **Proposal for later:** a separate counter or quota for our own test runs (e.g. a test header / key the doorman counts apart), so testers keep their budget. Server side: tools/cloud (captain's go needed).
- **Also (captain 2026-12-05 22:44, PR 36):** the nightly E2E run now builds real areas on the TEST server every night through NewcomerE2ETest (plus FirstMapDownloadE2ETest) – it counts against the same daily limit.
