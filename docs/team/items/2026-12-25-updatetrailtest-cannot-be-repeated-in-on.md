# `UpdateTrailTest` cannot be repeated in one process

- [app] `UpdateTrailTest` cannot be repeated in one process (cloud 2026-12-25): from the 2nd time on „installer opened“ times out, with the old looper too – Android's `FileProvider` keeps the first test app's folder. Cleared before each round on `survey/looper-load-update`: 160 of 160 green under load (51851830011). Build it only when load runs need this test again.
