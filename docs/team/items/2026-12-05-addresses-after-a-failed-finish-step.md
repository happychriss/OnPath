# [after 0.18.19] Addresses after a failed finish step

- **[after 0.18.19] Addresses after a failed finish step** – since 5946071da a failing address install no longer fails the join; the area's address file is then missing until its next version (the download folder is deleted, MapCells.kt ~681/716). Fetch it again at start, like the suggest files (SuggestFetch).

**Done**, on main since 950b13dbc + 013334c24 (`AddressFetch`: the missing file is fetched again once at start).
