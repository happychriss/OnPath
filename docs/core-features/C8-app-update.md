# C8 – App update


Part of the core features (`docs/core-features.md`): every core feature has JVM regression tests; a field bug first gets a failing test, then the fix.


| # | Core feature | Field bugs guarded against | Regression tests |
| --- | --- | --- | --- |
| C8 | App update from GitHub (Settings → Updates) – resumes after a broken connection | download failed with repeated "connection abort"; GitHub answered 504 and the app blamed the internet connection; a test build said „neueste Version“ while a newer one was out | `UpdateDownloadTest`, `AppUpdaterTest`, `UpdateTrailTest`, `UpdateChoiceTest` |
