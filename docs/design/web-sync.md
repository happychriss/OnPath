# Plan sync phone ⇄ browser – phase 2 of the web planner (cloud, 2026-10-27)

Owner decisions (private plan "App + browser, version 2", 2026-10-26): pair once like WhatsApp Web (the browser shows
a QR code, the app scans it once); phone and browser share a secret key that **never goes to the server**; plans are
encrypted on the device and pass through a small **mailbox** (Cloudflare Worker + D1) both ways; the server sees no
content, no names, no e-mail; an offline phone syncs when it is back; **the newer version wins, the older stays as a
copy**; unpair on both sides. Not in phase 2: login, payment, quotas, recorded tracks, multi-day plans. (Multi-day plans came later: they sync as
plans with their days; a day changed on the phone with the same start and goal goes back into the trip –
`docs/design/multi-day-tours.md` §0, MD-3 / MD-8.)

Status: **live** – the mailbox runs in the planner host (`plan.onpath.earth/sync/v1`), the phone side is in the app
(`plansync/`, Settings → Browser sync, §11), the shared code in `app/.../sync/` (compiled by the web engine,
`app/web-shared-files.txt`). The web engine generates the app's `Res.string.*` / `Res.plurals.*` from the same
`strings/…/values/*.xml` (`generateStrings` in `web/engine/build.gradle.kts`), so shared files that use texts compile
on both sides.

## 1. Pieces

| Where | What |
| --- | --- |
| `app/src/main/java/com/onpath/app/sync/` (pure Kotlin, shared with the web) | `SyncCrypto.kt` (SHA-256, HMAC, HKDF, AES-256-GCM, `Aead`), `PairCode.kt` (pairing code, `SyncKeys`), `SyncItem.kt` (item + blob format), `SyncMerge.kt` (conflict rule), `SyncLedger.kt` (one device's local side). Compiled into the web engine like `PlanCode` – app and browser run the same code. |
| `app/src/test/java/com/onpath/app/sync/` | `SyncCryptoTest` (FIPS 180-4, RFC 4231, RFC 5869, FIPS 197, GCM spec vectors; byte-equal to javax.crypto on 200 random inputs), `PlanSyncTest` (formats, frozen v1 values, merge, ledger, two ledgers through a fake mailbox). Run by `./gradlew -p web/engine test`. |
| `web/engine/.../WebSync.kt` | string calls for the page (`syncKeys`, `syncApply`, `syncOutbox`, …; exports in `WebApi.kt`) |
| `web/host/src/sync.js`, `web/host/migrations/0001_sync.sql` | the mailbox (Worker route `/sync/v1/…`, D1) |
| `web/app/src/sync.ts`, `plans.ts` | browser: IndexedDB store with one list (owner 2026-12-04, `docs/team/items/2026-12-04-planner-pairing-model.md` – replaces the folders per phone of §14: Unpair only stops the sync, another phone after a question, earlier hidden folders joined once), sync loop (pull by itself, push on Save), My routes, the Phone window (header entry: state dot, pairing, Sync now, Unpair), join dialog |
| Tests | `web/host/test/sync.test.js` (mailbox on Node's SQLite as fake D1), `web/app/test/sync-engine.mjs` (Wasm = JVM frozen bytes), `web/app/test/sync-smoke.mjs` (two browser contexts, end to end), `web/app/test/sync-rate-smoke.mjs` (pacing and back-off against a per-IP limit; in `check-web.sh`, not yet in web.yml) – none needs map data |

## 2. Threat model

**The server (Cloudflare, or anyone who reads its database) sees:** a random mailbox id (no link to a person), the
SHA-256 of the mailbox token, per item a random id, a revision number, the blob size, and when and from which IP
requests come (Cloudflare logs; the Worker stores no IP). It does **not** see plan points, titles, device names,
the number of points, the activity or the pairing secret – all of that is inside AES-256-GCM.

**The server can:** withhold or delete blobs, replay an old blob, refuse service, count items and see activity times.
**It cannot:** read or change a plan unnoticed (GCM tag), move a blob to another item or mailbox (the item id and
mailbox id are in the additional data), or write without the token. A replayed old version is just an "older
version" – the newer wins locally, nothing is lost. Rollback detection beyond that (signed revision chain) is not
built – overkill for hiking plans.

**Someone with the pairing QR / link** (shoulder-surfing, a screenshot) has everything: they can read and change the
saved plans. Mitigations: the code is shown only on request, the page takes `#pair=` out of the address at once, the
browser says "Keep this code to yourself", Unpair ends the mailbox for everyone. The six check digits show the user
that the phone scanned *this* browser's code.

**On the device:** the secret, the plain plans and the ledger live in the browser's IndexedDB / the app's private
storage – as safe as the device. Not encrypted at rest (a key next to the data would add nothing without a password).

**Lost phone:** unpair from the browser (deletes the mailbox; the phone's local copies stay on the phone).

## 3. Crypto choice

- **SHA-256, HMAC, HKDF in pure Kotlin** – TeaVM has no `javax.crypto` / `MessageDigest`; ~100 lines, proven by the
  RFC vectors and by comparison with the JVM.
- **AES-256-GCM in pure Kotlin as well** (≈150 lines), not WebCrypto: WebCrypto is async-only and lives outside the
  Wasm engine, so the blob format would be split over TypeScript and Kotlin; with pure Kotlin the browser runs exactly
  the code the JVM tests check, synchronously. Proven: GCM spec test cases 13–16, FIPS 197, every byte flip refused,
  and byte-identical to `javax.crypto` `AES/GCM/NoPadding` on random keys / nonces / AAD / lengths.
  Not constant-time (S-box lookups) – acceptable: only the device itself encrypts its own small plans, no remote party
  can time it. **The app may use either** – `Aead` is the interface; `PlanSyncTest.javaxCryptoOpensTheSameBlob`
  shows a javax.crypto `Aead` (12 lines, in the test) makes the same blob. Recommendation: javax.crypto on Android
  (platform, hardware AES), the shared one in the browser.
- **Random bytes** come from the platform (`SecureRandom` / `crypto.getRandomValues`); the shared code takes them as
  parameters (TeaVM has no `SecureRandom`). Nonces are 96-bit random per blob (safe far beyond 2³² blobs per key).

## 4. Pairing code and keys

Link: `https://plan.onpath.earth/#pair=<code>` (after "#": never sent to a server). Only text with `pair=` is read –
a bare plan code also starts with byte 1. `PlanCode.parse` ignores pairing links and `PairCode.parse` ignores plan
links (tested).

```
code = Base64url, no padding, 44 characters, of:
  [0]     version = 1
  [1..32] secret (32 random bytes)
  (a newer version may append fields; version-1 readers ignore them)
```

Derived with HKDF-SHA256 (RFC 5869), IKM = secret, salt = UTF-8 "OnPath sync v1", info = label:

| label | bytes | use |
| --- | --- | --- |
| `mailbox id` | 16 | mailbox id, Base64url (22 chars) – the only name the server knows |
| `mailbox token` | 32 | Base64url (43 chars), header `Authorization: Bearer …`; server keeps hex SHA-256 of the token text |
| `content key` | 32 | AES-256-GCM key; never leaves the device |
| `check digits` | 4 | big-endian uint32 mod 1 000 000, shown "395 514" on both screens |

Frozen test values (`PlanSyncTest`, `sync-engine.mjs`): secret bytes `i*7+1` (i = 0..31) → code
`AQEIDxYdJCsyOUBHTlVcY2pxeH-GjZSboqmwt77FzNPa`, mailbox `6_ppugL_I2cbDsZYhdOddA`, token
`wHErkFiAjM3dUXVy18TJETV0arl4vvuSa21gZUBEpjE`, check `395 514` (also checked independently with Python's hmac/hashlib).

## 5. Item and blob formats

**Item** (plain bytes, version 1):
```
version(1)=1 | kind(1): 1 plan, 2 device hello (3 track, 4 JOIN, 5 kept place – §5.1, §5.4) | id(16) | device(8) | updatedAt (varint, ms since 1970)
| flags(1): bit 0 = deleted | fields until the end: tag (varint), length (varint), bytes
    1 = title (UTF-8, ≤ 100 chars)   2 = plan code (ASCII, PlanCode format v1)   3 = device name (UTF-8, ≤ 60)
    unknown tags are skipped (newer apps)
```
A plan item's payload is the app's **plan code** – points, activity, T level, pinned points, point names – the same
text as in a plan link, so phase 1 and 2 share one plan format. Device hello: id = first 16 bytes of
SHA-256("OnPath device " + device id), name like "Pixel 8" / "Chrome on Linux". A deleted item is a tombstone
(no title, no plan).

**Blob** (what the mailbox stores, version 1):
```
version(1)=1 | nonce(12) | AES-256-GCM(content key, nonce, AAD, item) = ciphertext | tag(16)
AAD = version byte | mailbox id (16 bytes) | item id (16 bytes)
```
A 20-point plan with title ≈ 160 bytes; 500 points ≈ 3 KB. On the wire and in D1: Base64url text.

### 5.1 JOIN item and device role (A-017, 2026-10-30) – format fixed before building

Owner model A-017: one *folder* per phone in the browser; a second browser (laptop + desktop, a friend's PC) pairs
by itself and the phone **redirects** it into the phone's one mailbox. Two additions to the item format, both
backward compatible (old readers skip unknown kinds and tags):

```
kind 4 = JOIN        (only ever written by a phone into a browser's fresh mailbox)
  id      = first 16 bytes of SHA-256("OnPath join")            – one JOIN per mailbox, the same on every side
  device  = the phone's device id (8 bytes)
  fields  5 = the phone's own pairing code (ASCII, PairCode text format, the same text as in a #pair= link)
  sealed with the BROWSER's mailbox keys (the code the phone just scanned), like every item in that mailbox

kind 2 = DEVICE hello, new optional field
  6 = role (varint): 1 = phone app, 2 = browser          – missing = unknown (old app / old page)
```

Tag 5 belongs to JOIN and tag 6 to the role, so one tag never means two things (A-017 named "tag 5" for both; the
item decoder reads tags without looking at the kind, hence two numbers). `SyncItem` gets `pairCode: String?` (kind
JOIN) and `role: Int?` (kind DEVICE); `isUserItem` stays plans + tracks only, so JOIN and hellos never become copies.

**Tour count in the phone's hello (field 14, owner 2026-12-06: 250 tours for phone + browser together).** `14 = tours
(varint)`, kind DEVICE only, missing = not said (an older app, a browser). The phone's `PlanSyncPass.run` says its live
tours (saved plans + imported tracks in its ledger after the export) until the mailbox has stored its hello (the first
pass in a browser's fresh mailbox, or again after the mailbox lost its history); later changes do not rewrite the hello,
a later browser comes by JOIN and reads the whole mailbox. The handshake during a tour says none. A browser pairing for the first time
uses it while the phone's tours still come up (30 a pass, `SyncRound.WRITES_PER_ROUND`): browser + count ≤ 250 → pair at
once; a certain sum above 250 from what is read → refuse; else wait until the phone's tours have all come up, then count
exactly (twins once) – refuse with the number, or pair. When no new phone tour came for 2 minutes and 2 rounds (tours
deleted on the phone after its hello was stored, a track refused for good, a full mailbox – captain 2026-12-06), the
browser decides on what it read: above 250 is refused at once anyway, so it pairs.

**Redirect round (phone, already paired with mailbox P, scans the code B of another browser):**
1. Shows the check number of code B → the user taps Pair (no other question).
2. Derives B's keys and token; claims B's mailbox if needed (`POST /sync/v1/<B>/claim`, §8) and `PUT`s the JOIN item
   (field 5 = P's pairing code) into B. Nothing else is written into B.
3. Shows "Paired". The phone stays in P; `sync_unpair_first` goes.

**Browser side (holds code B, waits after showing the QR code):**
1. On its next pull it finds the JOIN item, opens it with B's keys, checks the code is a valid PairCode.
2. Adopts code P (stores it as the open folder's mailbox, folder key = JOIN's `device`), `DELETE`s mailbox B (its
   own transitional one), reads P from the start (`since = 0`). The check number shown stays B's (both screens
   showed it).
3. Writes its own hello into P with role 2. A phone's hello carries role 1; the browser names the folder after the
   hello with role 1 (two phones with the same name: "· gekoppelt 30.10.").

A browser that pairs directly with an unpaired phone (today's flow) gets no JOIN: the phone joins B itself and B is
the phone's mailbox from then on. The folder key is the device id of the hello with role 1.

### 5.2 Routing fingerprint and routing data dates (2026-10-31) – format fixed, built on main

Owner rule: plans route the same in browser and app; when the routing differs, the other side says so quietly.
Two optional fields for **kind 1 (plan)** items, backward compatible (old readers skip unknown tags):

    kind 1 = PLAN, new optional fields (written by whoever saves the plan – the side whose route the user saw)
      7 = routing      ASCII, RoutingFingerprint text "r1-" + 12 lowercase hex (e.g. "r1-3fa9c2e81b04"), ≤ 32 bytes,
                       code characters only; a value that is not RoutingFingerprint.isComparable is never compared
      8 = routingData  ASCII, rd5 dates of the tiles under the plan's points: "<tile>:<day>" joined by ",", sorted by tile
                       tile = brouter.de's name without ".rd5" ([EW]<lon>_[NS]<lat>), day = UTC days since 1970-01-01 of
                       the rd5's creation time (Rd5Parts.creationTime of its tail) – e.g. "E10_N45:20752,E5_N45:20750";
                       ≤ 200 bytes, whole entries only; tiles without a known date are left out

Days, not ms: brouter.de builds weekly, a day number compares without date parsing and is 5 digits. Neither field is
content: `sameContent` ignores them (no conflict copy for a re-save with other data); `SyncMerge.newer` compares the
content bytes first, the routing fields only for the same content (total order). A rename keeps them. Missing =
unknown = no hint. `SyncItem` has `routing: String?` and `routingData: String?`; the codec is `SyncRoutingData`
(`encode(tile → day)`, `parse`, `newer(text, own)`, `day(ms)`). The plan link (`PlanCode` v1) stays without them.

**Phone:** writes its own fingerprint and the dates of its rd5 files; a plan from the browser whose field 7 differs
gets one grey line when opened ("Im Browser mit anderer Routenberechnung geplant – Route kann leicht abweichen"); a tile
whose field-8 day is newer than the phone's file is fetched again at once (`refreshIfNewer`, not after 35 days);
without field 8 the plan's tiles older than 7 days are checked when it is opened.

**Browser:** writes its engine's fingerprint and the dates of the rd5 it routed with; a plan from the phone whose field
7 differs shows no line (owner 2026-11-29: „da habe ich ja auch nichts von“) – the page routes it with its own engine
from the points, as every plan. The browser
always reads current rd5 files (proxy, cached ≤ 1 day), so it has no refresh to do.

### 5.3 Favourite – the star (owner 2026-11-13) – format fixed, built on the app side

Owner decision 2026-11-13 (My routes L1 + favourites variant C): a route or imported track can be starred; the star
travels with it. One optional field for **kind 1 (plan) and kind 3 (track)** items, backward compatible:

    9 = favourite   one varint: 1 = starred, 0 = not starred; only on live plans / tracks (never a hello, JOIN, tombstone)
                    missing = not said (an item from an older app or page) → the reader keeps its own star

- **A star never makes a copy** (owner policy, review 2026-11-13): `SyncLedger.setFavourite(id, star, now, device)` on a
  version that is in the mailbox and not changed here since writes a *star-only* version – field **10 = star base**
  (varint: the mailbox revision it re-stars; no content, older readers skip it). In `SyncMerge.reconcile`: our star-only
  change meets a newer mailbox version → that version with our star (their rename / edit wins, the star is kept; their
  delete wins, the star goes); our edit / delete meets their star-only version of our very base → our edit with their
  star / our delete wins. A star beside another change still waiting here is a normal edit (the old rule).
  The phone keeps a star set while a browser change waits (`SyncLinks.agreedStar`, the link line's 4th field `s1`/`s0`). `sameContent` reads "not said" as "not starred", so existing items without the field never cause copies, and a
  phone does not upload its routes again after the update (it writes the field with its next real edit / star change).
- **Keeping it:** `save` / `saveTrack` take `favourite: Boolean? = null` – null keeps the star the item had (the page's
  Save before it knows stars never takes one away); `rename` keeps it; `take` (moving) keeps it.
- **Phone:** `tours.favourite` (schema 8); export writes the tour's star (`save(..., t.favourite)`, `setFavourite` when only
  the star differs); import sets the tour's star when the item says one (null = keeps its own), a star alone gives no
  "Changed" tag. Also kept in the GPX backup record ("favourite": true) – not part of the sync.
- **Browser (laptop, 2026-11-13, built):** `WebSync.list` adds `"favourite": true|false` (null → false); `syncSetFavourite(ledger,
  id, star, now, device)` (`WebSync.setFavourite` = the shared `SyncLedger.setFavourite`); sync.ts `PlanSync.setFavourite`
  like rename – stored at once, sent with Save; the star per row in Meine Touren (web-planner.md §29). Tests:
  `WebSyncFavouriteTest`, sync-smoke 16b (phone ★ → browser, browser ★ → phone with Save, a star meeting the phone's
  rename: one route, no copy).
- Tested: `PlanSyncTest.favouriteFieldIsFrozenAndOptional` / `anOldReaderSkipsTheStar` / `starOnlyOnLivePlansAndTracks` /
  `aStarIsContentNotSaidIsNoStar`, `CorePlanSyncTest.aStarTravelsBothWaysWithoutATagOrAnEcho` /
  `aStarredRouteFromTheBrowserArrivesStarred` / `anOlderPageNeverTakesAStarAwayAndNoRouteGoesUpAgain` /
  `aStarMeetingAnUnseenRenameFollowsTheConflictRule`, `SyncRulesRandomTest.starsAgreeOnBothSidesAndNothingIsLost`.

### 5.4 Kept places – Zuhause and the favourites (owner 2026-11-15 „Ja, mit Abgleich“) – format fixed, built on the app side

F-PLAN-14's kept places (the held place's „☆ Merken“ / „⌂ Als Zuhause festlegen“, the empty search's Zuhause and
Favoriten) travel between the phone and the paired browser like saved routes. One new item kind and one field, backward
compatible (old readers skip unknown kinds and tags):

    kind 5 = PLACE                                 never a user item: never copied „(copy)“, never a tour, not in the 250
      11 = place   UTF-8, the app's SearchStore line as it is – id, name, kind, sub, lat, lon, ele, address, source,
                   town, village, shared; tab-separated, lat / lon with 6 decimals (SearchStore.encode = WebKept.encode);
                   ≤ 2000 bytes, no line break, ≥ 9 fields, a non-empty id, readable coordinates (SyncPlaces.clean),
                   further fields of a newer app travel along untouched; kind 5 only, also on its tombstone
    Zuhause   = the item with id SyncPlaces.HOME_ID = first 16 bytes of SHA-256("OnPath home") = "pgMGQeTKkugzkpC39hnwlw"
                – one per mailbox; „Als Zuhause festlegen“ = a new version of it (the old home is replaced),
                „Zuhause entfernen“ = its tombstone
    favourite = the item with id SyncPlaces.itemId(line) = first 16 bytes of SHA-256("OnPath place " + line) – the same
                line on two devices is the same item; „★ Gemerkt“ off = its tombstone
    tombstone = flag deleted, field 11 = the line of the place it removes (the reader finds the place by the same-place rule)

**Same place, one place.** Two lines of one place (the hut held on the map and the same hut from the online search:
another id, the same name < 100 m away – `SavedPlaces.same`) are two items in the mailbox; each device shows the place
once and „★ Gemerkt“ off takes every item of that place away. No clock decides anything.

**Conflict rule** (`SyncMerge.reconcile`, a change made here meets a newer mailbox version – §6's "the version seen
decides"): the mailbox's version stays (both live: the same place; a delete made here on an older version is dropped),
except a live place made here (with its line) over a tombstone or a line-less version the other side wrote without
seeing it – ours goes up on top. **Two new homes at once:** the one that reached the mailbox first stays Zuhause; the
other one stays as a **favourite** on every device – nothing the user kept is lost (`aHomeThatLosesStaysAFavourite`).
Field 11 missing on a live place (an older reader that re-sent it after the mailbox lost its history): read as "not
said" – never shown, never a delete, and the device that has the line sends it again.

**The steps, the same on both sides** (`sync/PlaceSync.kt`, shared – the planner calls it with WebKept's codec):
1. **export** before the round: `PlaceSync.export(ledger, kept, now, device, waiting)` – a favourite with no live item of
   the same place → `keepPlace`; a live item whose place is no longer kept → `unkeepPlace` (tombstone); Zuhause another
   place → `setHome(line)`, none → `setHome(null)`. Items in `waiting` (their change from the other side has not reached
   the device's places yet) and lines the device cannot read are left alone.
2. **round** as for routes (§7; pacing ≤ 30 writes a round counts place items too).
3. **import** after the round: `PlaceSync.changed(before, ledger)` = the place items the round changed →
   `PlaceSync.import(ledger, ids, current, seen)` → the new kept places: a live favourite comes in first unless the same
   place is kept already; a tombstone takes every copy of that place; the home item sets / clears Zuhause. `seen` = what
   the device kept at the export: a home the user changed since, or a favourite he kept again since, stays as he has it
   (the next export sends it).

**Phone (built):** `PlanSyncPass` (`places: PlaceStore` = `SearchPlaceStore` over SearchStore's `onpath-places`): the
changed ids wait in the links (`SyncLinks.pending`, no tour) until written to disk; a leftover from a failed pass comes in
**before** the next export (else the export would take the missing place for a delete); none during a tour; an unreadable
places file leaves the places out of the pass (never "none kept"). All writers of the places – the place menu, a backup
restore, the sync's import – go through `SearchStore.update` (read, change, write in one step). A pass that changed places
refreshes the menu / empty search and writes the places backup (`OnPath Orte.gpx`). Unpair (`forget`) drops the place
items from the ledger; the next pairing exports the phone's places again (same lines → same ids → no copies). Tests:
`SyncPlacesTest` (frozen bytes, merge, export / import – also in the web build's test list), `CorePlaceSyncTest` (phone ⇄
browser: both ways, unkeep, Zuhause entfernen, a new home, two homes at once, pairing with places on both sides, a failed
import, an unreadable file, a tour, an older reader, a phone without place sync).

**Older readers** (an app or page before this): kind 5 is decoded, kept in the ledger, never shown, never copied; an older
app counts such items as "from a newer app" (Settings → Browser sync says update OnPath) – app and planner go out
together. An older reader drops field 11 when it writes its ledger; it only sends such an item again after the mailbox
lost its history (`restart`) – the rule above makes the newer devices keep and resend their lines (`anOlderReaderLosesNothing`).

**Examples** (frozen in `SyncPlacesTest.theFormatIsFrozen`): the line
`n:4711⇥Leiter Alm⇥alpine_hut⇥⇥46.689000⇥11.140000⇥1522⇥⇥POI⇥⇥⇥` (⇥ = tab) is item `COgvE3Dj8pbgW9pnl8DPxw`;
kept by device `AQEBAQEBAQE` at updatedAt 1000 its item bytes are `01 05 <id 16> <device 8> e807 00 0b 3e <the 62 line bytes>`.

**Planner (built, laptop 2026-11-17):** engine `WebSync.placesExport / placesImport / placesChanged / placeItems /
placesForget` over the shared `PlaceSync(WebKept::encode, WebKept::decode)` (WebApi `syncPlaces…`, `syncPlaceItems`);
the page (`sync.ts`, `keptplaces.ts KeptSync`): per round of a paired folder export → pull / push → import. A pull's
changed place ids are stored first (`fach:<folder>:places`, IndexedDB) and stay until the import is written to the
browser's store; a leftover is imported **before** the next export. **Guard:** an unreadable or blocked store
(`keptStore` fell back to "nothing kept") is never exported (`forExport` → null, once to diag); an unreadable store
first takes every place item of the folder back (`needsRestore` – also when the user wrote over it, a `restore` flag in
the store survives a reload), then exports again. Places go with the next round (hello + dirty place ids, not only
with Save; a change here starts a round 1.5 s later; pacing: they count in the ≤ 30 writes, not sent in an early
round). Opening a folder (pairing, the same phone again) drops the folder's place items and reads its mailbox from 0
(`placesForget`): the browser's places are exported into it, the phone's come in – the same line is one item, no old
tombstone of a closed folder deletes a place kept here. Unpair / another phone: the places stay in the browser (one
list per browser). A place keeps the line it came with (a newer app's fields stay); lines the planner cannot read are
neither exported nor dropped. Tests: `WebSyncPlacesTest`, sync-smoke 18 (browser ★ before pairing → phone, phone's
Zuhause → here, ★ without Save, unkeep both ways, two homes, an unreadable store deletes nothing and is restored).

#### For the laptop (planner side) – what to build on this (done, see „Planner (built)“ above)
- **Engine** (`WebSync.kt`, yours): two calls over the shared `PlaceSync(WebKept::encode, WebKept::decode)` –
  `syncPlacesExport(ledger, home, favourites, now, device, waiting)` → `PlaceSync.export` on
  `SavedPlaces(decode(home), favourites.map(decode))`, returns the ledger; and `syncPlacesImport(ledger, ids, home,
  favourites, seenHome, seenFavourites)` → `PlaceSync.import`, returns `{home, favourites}` lines like `WebKept.apply`;
  plus `syncPlacesChanged(before, after)` (or compute the ids in the page: items of kind 5 whose bytes changed).
- **Page:** the places live in the open folder's ledger like routes; per round: export (from `keptplaces.ts`) → round →
  import → write `keptplaces.ts`. Keep the changed ids until the import is written (like the phone's pending) and import
  a leftover **before** the next export. **Never export from a store that could not be read** – `keptStore` reads fall
  back to "nothing kept", which the export would send as deletes of every place: skip the places for that round.
- **When to send:** the browser sends routes only with Save (§14); kept places are no route – recommended: send them with
  the next round at once (like the own hello), so a place kept in the browser reaches the phone without Save.
- **Pairing:** browser-local places join the phone's folder like Without phone's routes (§14.6 rule 2): export them into
  the folder's ledger at the first round; the same lines meet as one item, two lines of one place stay one place.
  `syncRebase` with a new mailbox drops non-user items – export the places again afterwards.
- **Unpair / another phone's folder:** recommended – kept places stay in the browser (one list per browser, not per
  folder); a new pairing exports them into that phone's folder.
- Tests on your side: a sync-smoke step (phone ★ Leiter Alm → browser's empty search; browser ⌂ → phone; ☆ off both
  ways) and an engine test that `WebKept.encode` lines give the same item ids as the app (`SyncPlacesTest`'s frozen line).

## 6. Conflict rule (`SyncMerge`)

Owner 2026-11-12, after the „Bad Honnef“ field bug (an old browser change pushed a phone tour away; research and the
four rules: `sync-research-2026-11-12.md`): **the version seen decides, not the clock.**

- **Not a conflict:** a remote change on an item not edited here since its base revision – the mailbox's
  compare-and-set proves the writer saw this version first. Plain update.
- **Conflict = a change made here meets a newer mailbox revision** (the mailbox moved past our base, the other side
  never saw our change). For saved plans and tracks: **the mailbox version keeps the id**; ours stays as a **copy**
  when it is a live plan / track with other content – id derived from our version (SHA-256 of "OnPath copy " + id +
  updatedAt + device – every device derives the same copy, it never doubles), title "… (copy)". The clock plays no part:
  a device whose clock runs ahead wins nothing.
- **A delete applies only to the version it saw:** a delete made here whose base is no longer current is dropped – the
  edit the deleter never saw stays (rule 3). A delete from the other side that reached the mailbox first keeps the id;
  an edit made here meanwhile stays as a copy. Nothing is lost either way; deletes from outside still go to the phone's
  recycle bin (§14.1).
- **Moving is not an edit** (rule 5): tours moved between the browser's folders (`SyncLedger.take`, web `syncTake` –
  Without phone, the folder "Neu verbinden" closed) and a ledger read again from the start (`restart`, web
  `syncRebase`, the phone's `forget`) keep updatedAt, device and routing fields – never stamped newer. A moved tour
  already in the target with other content leaves that one alone and comes as a copy.
- `updatedAt` orders lists and breaks exact ties; local edits still get `max(now, previous + 1)`.
- Device hellos and JOIN items (one writer each) keep the old rule: newer `updatedAt` wins (`SyncMerge.merge`).
- Kept places (kind 5, §5.4): no clock and no copy – the mailbox's version stays, a live place made here beats an unseen
  tombstone, a losing home stays a favourite.
- Tested: `CorePlanSyncTest` (the incident: an old browser delete / rename, clock ahead, four quiet days, Save),
  `PlanSyncTest.takingAToursFolderNeverMakesOldDataNewer`, `SyncRulesRandomTest` (400 seeded random sequences: edits,
  deletes, skewed clocks, offline, late pushes, restart, take – both sides agree, no last-saved version lost unless a
  user replaced or deleted it knowingly).

## 7. One device's side (`SyncLedger`) and a sync round

The ledger holds every item with its base revision and a dirty flag, plus `since` (mailbox revision read up to).
Text form (stored as one string): header `onpath-sync 1 <since>`, then a line per item `<rev> <d|-> <item Base64url>`.
Unreadable lines are kept verbatim (never dropped).

A round (the same on phone and browser):
1. `hello` (once per name change).
2. **Pull:** `GET /sync/v1/<mailbox>?since=<since>` (pages of 200) → `apply` (open blobs, reconcile, move `since`).
   404 = mailbox not claimed yet or expired → `POST` (claim, any key holder may) and read again.
3. **Push:** for each dirty item `PUT /sync/v1/<mailbox>/<id>` with `x-onpath-base: <rev>` → `acked(item, rev)`.
   409 = someone wrote first → back to 1 (the merge keeps both). At most 4 passes per round.
   **Pull before every push** (rule 4, owner 2026-11-12): every round – the browser's Save, the round right after a
   pairing, the phone's pass – reads first, so each waiting change is checked against the newest state (§6) before
   it goes out; a change that is old by then becomes a copy or (a stale delete) is dropped.
4. 410 / 403 = the pairing was ended → the phone: `forget()` (plans stay, marked to upload again on a new pairing);
   the browser (A-017): the folder closes, nothing is marked to upload. Network error → "Offline – your plans sync
   when the connection is back." (INFO).

Triggers (browser, A-017 §14): **pull** at load, when the tab becomes visible, on `online`, every 30 s while visible (captain 2026-12-13, was 60 s),
every 3 s while the pairing dialog waits for the phone; **push** on Save (the own hello also without) – and **once right
after a pairing** (owner field 2026-11-12: „erst Speichern drücken ist keine gute Idee“): the first round after
`openFolder` (first pairing, Without phone joining, the same phone again, "Neu verbinden" with a reinstalled phone)
sends everything waiting in that folder, as Save does. The mark (`sendAfterPair` in the store) stays until nothing waits,
so offline / a full mailbox is retried every tick; a good round that moves nothing (e.g. the tour cap) ends it.
**Both sides follow quickly right after a pairing** (Chriss 2026-12-13): a round every 3 s, after 30 s every 10 s, at most
2 min – the browser until the phone's tours are here and `appRev` reached its own writes (about 20 rounds), the phone until
tours came and two passes brought nothing more (at most 18 passes). One `GET` a round; then the triggers above only.

## 8. Mailbox API (`web/host/src/sync.js`)

Same hostname as the planner (`plan.onpath.earth`) → no CORS. All answers JSON, `cache-control: no-store`.
Header `Authorization: Bearer <token>` on every call.

| Call | Answer |
| --- | --- |
| `POST /sync/v1/<mb>` | 201 `{rev}` claimed (stores SHA-256 of the token); 200 same token; 403 other token; 410 ended |
| `GET /sync/v1/<mb>?since=N` | 200 `{rev, more, items:[{id, rev, blob}], appSeen, appRev, use}` – items with rev > N, ≤ 200; `rev` = what this page covers; `use` = {items, bytes, maxItems} of the whole mailbox |
| `PUT /sync/v1/<mb>/<id>` body = blob bytes, `x-onpath-base: B` | 200 `{rev}`; 409 `{rev}` when the item is not at B; 413 > 32 KiB; 507 limits |
| `DELETE /sync/v1/<mb>` | 200 – all items deleted, the mailbox answers 410 from then on (cannot be claimed again) |
| `POST` that would create a mailbox, over the daily cap | 429 `{"error": "…", "code": "new-mailbox-cap"}`, `retry-after` = seconds to the next UTC day |
| `appSeen` in every `POST` / `GET` answer | when the **phone app** last used the mailbox (ms, to the minute; `null` = not yet) – see below |
| others | 401 no/odd token, 404 unknown mailbox / path, 429 rate limit (plain `{"error"}`, no `code`, `retry-after: 60`), 503 no database bound |
| anything that throws (D1 overloaded / timed out under a burst) | 503 `{"error": "the sync server is busy …"}`, `retry-after: 30` – never Cloudflare's bare 500 (the limiter failing lets the request through, logged) |

- **Compare-and-set in one D1 batch** (one transaction): `UPDATE mailbox SET rev = rev + 1 … WHERE` the item is
  still at B, then `INSERT … SELECT … WHERE changes() = 1` – two writers on the same item: exactly one wins, the
  other gets 409.
- **250 tours per phone** (owner 2026-11-07; the shared `sync/SyncLimits.MAX_TOURS`, amber from `WARN_TOURS` = 200):
  a tour = a saved plan or imported track that exists (deleted ones and the copies' history do not count). App and
  browser count it – the host cannot read the items. A NEW tour beyond 250 is refused before anything is stored (the
  browser: before the name is asked – Save amber, its tooltip „250 Touren auf dem Handy – lösche erst welche.“);
  changes, renames and deletes always work; room again after a delete (here or on the phone). Tours of Without phone
  joining at a pairing are taken even above 250 (nothing is lost) – only new ones are refused then. The browser's Phone
  window shows „N von 250 Touren“ with a thin bar (amber from 200); the app's Settings → Browser sync line is [donald] (backlog).
  The pull's answer carries the mailbox's `use` ({items, bytes, maxItems} – all items incl. tombstones), shown as the
  bar's tooltip; old clients ignore it.
- **Host limits** (a safety net above the 250 tours, room for tombstones which are never purged): item 32 KiB,
  1000 items and 4 MiB per mailbox (tombstones and copies count), pages of 200;
  **rate limit** 300 requests / min / IP (Workers rate-limit binding `SYNC_RATE`; was 120 until the field bug
  2026-11-12 – a household, or a mobile carrier's shared address, is one IP; the clients pace themselves, below).
- **Pacing and back-off (field bug 2026-11-12, both sides, the numbers in the shared `SyncRound`):** after a
  re-pairing phone and browser pushed ~110 plans each at once from one home IP into the then 120/min limit → 429,
  an uncaught 500, the phone's red „nicht angenommen“, and the open planner tab kept the IP over the limit (each tick
  and tab-back started again). Now:
  - a round writes at most `WRITES_PER_ROUND` = 30 items (the device's hello first); what is left goes in the next
    round `NEXT_BATCH_MS` = 60 s later, by itself (app: `PlanSync.paceNext`; browser: `SyncPlans.later`, also for
    Save and the send-after-pairing). A device stays ≤ ~33 requests a minute, phone + browser well below the limit;
    110 plans take four rounds. A pass that sent something is not "stuck" (`StuckOutbox`).
  - **busy** = 429 or any 5xx except 507 (`SyncRound.busy`): a quiet retry – no red line in the browser, no
    `sync_refused` in the app (`PlanSync.shown`), an INFO in the problem log. The next round after the server's
    `retry-after`, else 30 s doubling per busy round, both at most 10 min. **Nothing asks earlier:** the browser's
    tick, Sync now and the tab coming back wait (`busyUntil`); the app's triggers wait (`quietUntilMs`). If it lasts,
    the app's "no good pass for long" rule (STALE) shows it amber.
  - the browser reads the numbers from the engine (`syncLimits`: writes, batchMs, retryMs, maxRetryMs) – one source.
  - Tests: `SyncPaceTest` (JVM: two devices, 110 plans each, one IP at 120/min – no 429, all arrive),
    `web/app/test/sync-rate-smoke.mjs` (the page: batches, a 429 is quiet and not retried early),
    `web/host/test/sync.test.js` (503 instead of a thrown 500, retry-after).
- **Expiry:** a daily cron (`17 3 * * *`) deletes mailboxes not used for 365 days, and ended pairings after the same
  time. `seen` is written at most once a day per mailbox.
- **Phone last synced (`appSeen`, 2026-10-30):** the browser shows "Paired · phone last 3 days ago". Phone and browser
  share one token, so the host tells them apart by who asks: a request with `x-onpath-client: web` (the planner sends
  it) or a browser user agent (`Mozilla/…`) is the web; anything else is the app (`HttpURLConnection`'s
  `Dalvik/…`). **The app needs no change.** Stored in `mailbox.app_seen` (migration 0003): the minute of the app's
  last `POST` / `GET` / `PUT`, written at most once a minute – no IP, no device id, no extra table. With two phones it
  is the later of them. A browser on an old host gets no `appSeen` and shows only when it synced itself.
- **How far the phone read (`appRev`, 2026-12-13):** every `POST` / `GET` answer also carries `appRev` = the highest
  revision a `GET` of the app handed out (`null` = not yet; `mailbox.app_rev`, migration 0005, written only when it
  grows). The browser's „N tours are not on the phone yet“ counts a tour it sent as fetched once the revision of its
  write is ≤ `appRev` – exact, where the minute of `appSeen` kept a tour „not on the phone“ that the phone fetched in
  the same minute. Without `appRev` (an older host, a write from before) the minute rule stays.
- **The pill says when a tour reaches the phone (Chriss 2026-12-13, variant A):** the Phone button's second line is (a)
  „N tours reach the phone in about a minute“ with a slow wait ring when the phone was here within 2 minutes (server time
  of the last answer's `Date` header − `appSeen` ≤ 2 min; the app fetches once a minute while open) – the browser then asks
  every 15 s, at most 3 minutes; (b) „N tours arrive next time OnPath opens“ when the phone is away; (c) „✓ All tours on the
  phone“ once `appRev` reached every write. Saved here and not sent yet: „N tours are not on the phone yet.“ „Not connected
  for N days“ (amber) goes first (`plans.ts phonePill`, `sync.ts pillState`).
- **Schema:** `migrations/0001_sync.sql` (`mailbox`: id, token_hash, rev, created, seen, deleted; `item`: mailbox,
  id, rev, blob). D1 database `onpath-sync-test`, EU jurisdiction.
- **New mailboxes per IP per day:** at most `SYNC_NEW_PER_IP_DAY` (wrangler var, default 5; the test site sets 50 since A-017, owner 2026-10-30). Only a `POST` that
  creates a mailbox counts – a second device joining an existing pairing (its `POST` answers 200) does not; the
  `GET` 404 → `POST` claim of a not-yet-claimed mailbox does (it creates one). Counted in the map-area quota table
  (`map_quota`, migration 0002): `k = "sync:<SHA-256 of MAP_KEY | day | IP>"`, period = the UTC day – counts only,
  the IP never in plain, the hash changes daily; rows of earlier days are deleted by the daily cron (`purgeQuota`).
  Over the cap: 429 with `code: "new-mailbox-cap"` (above). The browser says "Too many new pairings from this network
  today. Try again tomorrow." (`web_sync_pair_cap`). **App (§11):** map 429 + `code == "new-mailbox-cap"` to the same
  sentence (WARNING, no retry until the next day); a 429 without that code stays "busy, try again in a minute".
- Not built: deleting old tombstones (they are ~60 bytes; the item limit catches abuse), per-mailbox write rate.

## 9. Browser (web/app)

Since 2026-10-30 (owner order A-017) the browser keeps **folders** – one per phone, plus "Without phone" – and sends to
the phone only with **Save** (§14). What the page shows:

- Header: My routes · phone entry · **Save route** · Import GPX · Help (desktop inline, ☰ on phones). **Save** is bold /
  filled while anything in the open phone folder is not on the phone yet, with the quiet "Not saved on the phone yet" /
  "Noch nicht auf dem Handy gespeichert" beside it (hidden below 1180 px, then the tooltip says it); amber "Mailbox
  full – …" instead after a 507. In "Without phone" it saves in this browser only, no hint. A click saves the shown
  route into its folder (name proposal / Save or Save as new, as before) and then sends everything unsaved of the
  folder (`sendAll`); nothing changed on the route → straight to the phone.
- ☰ → **My routes**: heading "Your planned routes · Pixel 8" (or "· Without phone"), Save current route (into the
  folder only – nothing is sent), routes and imported tracks newest first; the phone's new / changed routes **bold**
  with the grey line "New from the phone" / "Changed on the phone" until opened; rename, delete (in place; in a phone
  folder the question names the phone's recycle bin, in Without phone "Delete … from this browser?"). Paired: a quiet
  "Without phone (2)" looks into the routes from before the pairing (and "Back to Pixel 8"); a route opened from there
  shows **Copy to Pixel 8** beside "Saved as …". Closed folders of other phones: "Remove routes of ‹phone› from this
  browser" (quiet, no question).
- Header phone entry → **Phone window** (web-planner.md §13 rows 29, 32): the state (not paired / paired and the phone
  synced within 24 h – green / the phone not for longer – amber, from `appSeen`), "Paired with Pixel 8", How it works,
  privacy; **Pair phone** (always a new code): QR code, steps, check digits, "Waiting for the phone…" → "Paired with
  Pixel 8"; paired: **Sync now** (a pull), **Pair another phone**, **Unpair** (no question); the closed folders'
  "Remove routes of …" lines.
- A pairing link opened in a browser: "Pairing code – usually you scan it with the OnPath app; you can also pair this
  browser instead" → it waits for a phone's hello in that mailbox like a pairing it showed itself. The secret is
  removed from the address bar at once.
- Storage: IndexedDB `onpath` / `kv` – `device`, `pair` (the open folder's code), `pending` (a pairing waiting for the
  phone), `folders` (the directory) and per folder `fach:<key>:ledger`, `:marks`, `:draft` (§14). Blocked storage →
  memory only, with a warning. Web Locks keep two tabs from writing at the same time.
- Test: `web/app/test/sync-smoke.mjs` (67 checks, §14.4).

**Demo without deploying:** `cd web/app && npm run build && node test/sync-smoke.mjs` runs both sides headless. For a
manual look: a few lines around `serve({ …, sync: (r) => handleSync(r, { SYNC: fakeD1() }) })` from that test, then
open the page in two browser windows (one private). The claude.ai preview cannot show sync (no mailbox there).

## 10. Owner steps in Cloudflare (once, after web-planner.md §9)

1. **D1 database:** Cloudflare → Storage & Databases → D1 → Create → name `onpath-sync-test`, location **EU
   jurisdiction** (or `npx wrangler d1 create onpath-sync-test --jurisdiction eu`). Copy its **database id**.
2. **GitHub variable** `SYNC_D1_ID_TEST` = that id (Settings → Secrets and variables → Actions → Variables).
3. **API token** `CLOUDFLARE_PLANNER_TOKEN`: add the permission **Account · D1 · Edit** (keep Workers Scripts ·
   Edit, Zone · Workers Routes · Edit, DNS · Edit).
4. **Access bypass for the mailbox:** Zero Trust → Access → Applications → Add → Self-hosted, name "Planner sync",
   domain `plan.onpath.earth`, **path `sync/`**; policy action **Bypass**, include **Everyone**. (The more specific
   path wins over the planner's Allow app; the phone app cannot log in to Access – the mailbox token is the lock.)
   Check: `curl -i https://plan.onpath.earth/sync/v1/x` → 404 JSON from the Worker, not the Access login page.
5. Actions → Web planner → Run workflow → tick *deploy* (applies `migrations/` to D1, then deploys; the cron and the
   rate limit come with the deploy).
6. Later, for production: a separate database (`onpath-sync`), the privacy notice extended (§12).

## 11. App side (built)

`plansync/` (rules: `.claude/rules/sync-web.md`): `PlanSync` (background thread; during a recording only half – the ⟳ / pull and the phone's own changes send + fetch, nothing into the tours until the tour ends, no poll (Chriss 2026-12-06, `PassGate.Step.HALF`); `SyncPoll`
every 15 s while My routes / Browser sync is shown – owner 2026-11-13, was 60 s –, every 30 s on every other screen of the
open app, the Plan map too (Chriss 2026-12-13; before: nothing there), never in the background or during a recording; right after a
pairing quicker (`SyncDriver.awaitFirst`: every 3 s, after 30 s every 10 s, until tours came and two passes brought nothing more,
at most 2 min = 18 passes); a failed pass doubles it up to 10 min,
the server's busy quiet time wins; an empty pass is 1 request, so 4 a minute on My routes, 2 elsewhere; right away when one of them opens;
pull to refresh / the browser row's ⟳ on My routes → Planned when paired = a pass at once, the spinner until it ends, nothing while quiet; half
during a tour), `PlanSyncPass` (saved routes and imported GPX tracks ⇄
items; a delete from outside → recycle bin, never a hard delete), `HttpMailbox`, `SyncFiles` (`files/sync/`, atomic,
excluded from Android backup so a restored phone does not reuse an old mailbox). Pairing (Meine Touren → Geplant or the Settings card, Chriss 2026-11-30; before that ☰) – Kamera öffnen opens
the camera; the `#pair=` link reaches the app's plan-link filter (`#p=` stays a plan), `SyncKeys.check` digits, Pair /
Cancel. Settings → Browser sync: state, Sync now, Unpair. Tests: `CorePlanSyncTest`, `SyncFilesTest`, `SyncTrackTest`,
and against the real `sync.js` in Node (`tools/sync/e2e.sh`).

**A route the phone already has comes back under another id (field bug 2026-11-12, 52 copies):** a reinstalled phone
keeps its tours (backup) but not `files/sync`, so its first pass gives every tour a new item id while the browser's
folder still holds them under the old ids. On import, a new item whose kind, title and content (plan code / track text,
exactly) equal a live route here – one linked to nothing or only to a fresh item this phone made with the same content –
is **linked** to that route instead of added; the phone's fresh duplicate item gets a tombstone, sent in a second round
of the same pass, so both sides show each route once and keep the browser's id (`PlanSyncPass.twin`; tests
`CorePlanSyncTest.aReinstalledPhoneNeverGetsItsOwnRoutesBackAsNew`, `twoDifferentRoutesWithTheSameNameStayTwo`).
Copies made before this fix stay (they are linked routes) – they are binned by hand.

## 12. Privacy text (proposal, for Settings → Privacy and the website)

> **Plan sync with the web planner (only when you pair).** Your saved plans are encrypted on your phone and in your
> browser before they leave the device. They pass through our sync server (Cloudflare, EU) as locked data: the server
> cannot read them and never learns your name, e-mail or where you plan to go. It stores a random mailbox number, the
> locked plans and when they last changed, and when the phone app last fetched them (to the minute, so the browser can
> say "phone last synced 3 days ago"); against misuse it counts new pairings per network for one day (your
> internet address only as a code that changes daily, deleted the next day). Unpairing deletes everything there at once; a mailbox nobody uses for 12
> months is deleted automatically. Whoever has your pairing code can see your saved plans – do not share it.

## 13. Open decisions (owner)

1. *Decided:* all saved routes and imported GPX tracks sync (`TrackCode`); recorded tours stay phone-only.
2. **More than one browser / a second phone:** works already (every holder of the code joins the same mailbox);
   show "Show code again" in the app too? Recommended: yes, later.
3. **Tombstone clean-up and item limit** (1000 per mailbox): fine for phase 2; revisit with real numbers.
4. **Production mailbox:** separate D1 database and Access-free host when the planner goes public; the same code.
5. **Rate limit numbers** (300/min/IP since 2026-11-12, clients paced) and idle expiry (12 months) – defaults, adjust after the test.

## 14. Folders – one per phone, Save sends to the phone (owner order A-017, 2026-10-30)

Owner: "So wenige Fragen wie möglich." Before, the browser had one list, every change went to the phone at once and a
pairing uploaded everything that was in the browser – a friend's PC mixed its routes with yours.

### 14.1 Model

| Rule | Browser (web/app/src/sync.ts) |
| --- | --- |
| One folder per phone, key = the phone's device id (from its hello, role 1); plus "Without phone" (`none`) | directory `folders` = `{open, list:[{key, name, mailbox, pairedAt, seen}]}`; per folder `fach:<key>:ledger` (the shared `SyncLedger` text), `:marks` (`{id: new/changed}`), `:draft` (the open route: plan code, which saved route, which folder) |
| Pairing opens that phone's folder, only its routes are seen | `openFolder` after the phone answered (below); the open route swaps to that folder's draft (an empty map for a new folder) |
| Unpair closes the folder, no question, no DELETE | the code is forgotten, this browser's hello is written as deleted (one PUT, so the phone stops naming it), Without phone opens with its draft; the routes stay |
| The same phone again → its folder comes back with unsaved changes and marks | the phone (paired) redirects with JOIN to its one mailbox → the folder with that device id; its ledger is read again from `since = 0` (`syncRebase`: same mailbox → everything kept; a new mailbox → only the unsaved changes kept, with base 0, the rest comes back from the phone) |
| Phone → browser by itself | pull triggers §7 |
| Browser → phone only with Save | `round(pair, all)`: without Save only the own hello is pushed (`syncOutboxOf` with one id); Save → `sendAll` pushes the folder's outbox. Rename, delete, GPX import, saving a route only make the ledger dirty |
| Save dark (§14.6) | `status.pending` = the folder's dirty plans / tracks / tombstones (`syncState.unsaved`) > 0, or the shown route new / changed (`saveState`) |
| Planned without a phone → the next paired phone, waiting (§14.6 rule 2) | `adoptNone(key)` when a folder opens by pairing (and once on load for a store paired before §14.6): every route / track of Without phone goes into the phone's folder with the same id, unsent (`syncTake` – never stamped newer, a route already there with other content stays and the moved one is a copy; owner 2026-11-12), Without phone is emptied; its open route stays open (the draft moves along). Sent with the pairing's first round (owner 2026-11-12, §7 triggers) – no Save needed. (The A-017 "Copy to ‹phone›" is gone.) |
| A friend's PC | Pair phone always makes a new code; another phone opens its folder, the open one closes untouched (no DELETE); the friend's phone redirects (JOIN) or pairs directly later and its folder is back |
| Laptop + desktop | each pairs itself; the phone redirects the second (JOIN); each has its own copy of the folder |
| Marks | an item new or changed by a pull (not changed last by this browser – the phone's own and another browser's saves) → "New from the phone" / "Changed on the phone" until opened; the first fill of a folder (since = 0) is not marked |
| Conflict | `SyncMerge` (§6, owner 2026-11-12): both stay – the version in the mailbox keeps the route, the change the other side never saw is "… (copy)"; a stale delete is dropped – shown "… (Kopie)" in German (display only; a rename typed with "(Kopie)" stores " (copy)" again, like `SyncMerge.storedTitle`) |
| Delete | browser + Save → the phone's recycle bin (app); phone → gone here |
| Imported GPX | kept as a TRACK item (`TrackCode.fit`, the shared code) in the open folder, sent with Save; opened from My routes it shows like an imported file (`syncTrackGpx` → the app's GpxWriter → the import) |
| 410 / 403 (Unpair on the phone) | the folder closes like Unpair, quiet line "The connection was ended on the phone." / "Die Verbindung wurde am Handy getrennt." |
| 507 | Save amber, its tooltip "Mailbox full – too many saved routes. Delete some on the phone, then save again."; everything stays unsaved in the folder |
| Two phones with the same name | "Pixel 8 · paired 30 Oct" / "Pixel 8 · verbunden 30. Okt." |

### 14.2 Pairing in the browser

1. **Pair phone** (also "Pair another phone" while paired): a new code B, its mailbox claimed (`POST`), kept as
   `pending`; the open folder stays open meanwhile. The code shown before is deleted (never scanned).
2. Every 3 s (and on every pull) the page reads B: its own hello goes in (role 2, the phone shows "Paired with Chrome on
   Linux"); then
   - a **JOIN** (§5.1, `SyncJoin.secretOf`) → adopt the phone's code P, `DELETE` B, open the folder of the JOIN's
     device, read P from `since = 0`; the check digits stayed B's (both screens showed them);
   - a **hello with role 1** (an unpaired phone scanned B; or, from an app before the role, a hello with no role that
     is not ours) → B is the phone's mailbox; open the folder of that device.
3. The folder's name comes from the phone's hello in its mailbox (role 1).

A store from before the folders moves once (`migrate`): not paired → Without phone; paired → the folder of the newest
other hello (or `mb:<mailbox>` until the phone says hello, then re-keyed).

### 14.3 Engine calls (WebSync.kt, the shared com.onpath.app.sync)

`syncHelloAs` (hello with role), `syncOutboxOf` (only some ids), `syncPeek` (a page's JOIN and hellos with roles),
`syncJoinBlob` (the JOIN a phone writes – for tests and as the reference), `syncHelloId`, `syncRebase`,
`syncSaveTrack`, `syncTrackFit`, `syncTrackGpx`; `syncList` gives `kind`, `track`, `device`, `dirty` (not in the mailbox in
this version – bold) and `onPhone` (a version is in the mailbox – 📱); `syncDevices` the device
id; `syncState` `unsaved`. The JOIN / role format is main's shared `SyncItem.pairCode` / `role` and `SyncJoin`
(f94b5050) – the web has no copy of it. JVM test `web/engine/src/test/.../WebSyncJoinTest.kt` pins the bytes of §5.1.

### 14.4 Tests

`web/app/test/sync-smoke.mjs` (rewritten for §14.6 – 85 checks: Save "Save" / "Save to phone", dark / light ✓ / amber,
no hint; the Save field: the same name overwrites, a new name adds a route and the old stays, Enter / Escape / a click
beside it, only waiting changes → no field; a fresh browser's two routes join the phone waiting (bold, 🖥, Save dark,
nothing sent) → one click → 🖥 📱; the phone's routes 📱 without marks; ⋮ Rename / Export GPX / Delete; another phone's
folder invisible, Save not dark; the Phone window small. The A-017 description below is kept for the machinery.)
Before: desktop A, laptop L and fake phones: the app's shared sync code in the Wasm engine of
an idle page, driven from Node with the real crypto against the host's mailbox (hello role 1, routes, rename, delete,
JOIN redirect, "Unpair?" = DELETE). 67 checks: Without phone → pairing opens the phone's folder, nothing uploaded;
the Phone window (no unpair question, no Show code again, three states); unsaved edits survive a reload, a pull sends
nothing, Save sends, the hint goes; "New from the phone" / "Changed on the phone" until opened; conflict "(copy)";
delete both ways; GPX as TRACK with Save; Copy to Pixel 8; the laptop via JOIN (since 0, transitional mailbox 410); a
friend's phone (two folders, same name + date, the first untouched); Unpair without a question + "Remove routes of …";
the same phone again with its unsaved change; 507 amber + nothing lost; D1 holds nothing readable; Unpair on the
phone → both browsers close the folder with the quiet line; the new-mailbox cap. `web/host/test/sync.test.js`
unchanged.

### 14.5 Open (owner)

- **Phone reinstalled:** a new device id ⇒ a new folder; the old one stays closed, its unsaved changes reachable only
  by removing it. Proposal: the device id into the Android backup (A-017 app point 6), or allow "Copy to ‹phone›" from
  a closed folder too.
- ~~"Copy to ‹phone›"~~ – gone with §14.6 rule 2 (Without phone joins the next paired phone, tracks too).

### 14.6 What the page shows – the owner's display rules (2026-10-30, final; replaces the A-017 UI wording)

The machinery of §14.1–14.3 stays; the page no longer shows it ("überladen", owner). No new dialogs.

**The plan bar** (owner 2026-11-06, A – replaces "Header, right: two real buttons"; web-planner.md §21): Save and the
phone sit in ONE group on the left with + Neu and Meine Touren; at phone width all of it is behind "Plan ▾".
- **Speichern** (`#menuSavePlan`): always "Speichern" / "Save" – not paired it saves in this browser, paired it saves and
  sends. **Dark** (filled app green) while anything is to save: the open route new or changed, a rename, a delete, a GPX
  import, routes waiting for the phone (below); otherwise **light with ✓** ("✓ Gespeichert" / "✓ Saved"); **greyed**
  when there is nothing at all; **amber** when the mailbox is full (507, nothing lost) or a NEW tour would be the 251st
  (250 per phone, see §8 "250 tours per phone"). One click asks the name (the
  app's rule since 2026-10-31) and sends everything waiting. ▾ = Speichern unter · GPX exportieren.
- **Paired, Save goes to the phone too** (owner 2026-11-06): the Save button carries a small 📱 on its icon, its label stays
  „Speichern“, its tooltip „Speichern – auch aufs Handy (‹phone›)“.
- **Aufs Handy** (`#syncBadge`): not paired „📱 Aufs Handy“ → the pairing window at once; once paired and closed the open
  plan follows (Save); ▾ → the Phone window. **Paired** it is no second Save but the phone's status, big enough to see
  (owner 2026-11-07): „📱 Pixel 8 🟢“ and below „abgeglichen vor 2 Min.“ (🟡 + „zuletzt vor 3 Tagen“ when the phone was
  away > 24 h); a click opens the Phone window (no ▾). Narrower headers drop the second line, then the name (icon + dot
  stay). Phone width: a 📱 with the dot stays in the header beside Plan ▾ (`#phoneMini`), and Plan ▾ shows the phone's
  name with the dot in its place (no second Phone entry).

**My routes – one plain list** (title, rows, Close):
```
 (🔵)  Haus Witt → Dorothea-Erxleben-Str.     🖥 📱   ⋮
       Geplant · 30.10.2026
```
- Left: kind symbol in a circle as in the app (🔵 route icon blue = planned, 📄 file icon GPX colour = imported track).
- Name (one line, …), below it kind + date as in the app ("Geplant · 30.10.2026" / "GPX · …"). Distance / ascent /
  time: unchanged for now (later decision).
- Right: where it lies – 🖥 = saved in this browser, 📱 = on the phone, both when both. No grey symbols. Then ⋮ with
  Rename, Export GPX, Delete (as in the app; no ✎ / 🗑 in the row).
- **Bold** = changed here and not yet saved / not yet on the phone (incl. routes waiting for the phone). No red
  (red is for errors). The marks "Neu vom Handy" / "Am Handy geändert" are dropped – 📱 already says where it came from.
- The open route: light green background. Click on a row opens it.
- Gone from the dialog: the "Deine geplanten Routen · …" heading, the "✓ Gespeichert als …" box, "Routen von ‹Handy›
  … entfernen" (→ phone window), the in-row ✎ and 🗑.

**Saving rules**
1. A route from the phone shows 📱; change it and "Aufs Handy sichern" sends the change back → 🖥 📱.
2. **Routes planned while no phone was paired belong to the next phone that is paired:** they join its folder as
   *waiting* and go up with the pairing's first round – no click (owner field 2026-11-12, replaces "nothing goes
   without that click" and A-017 rule 8 "not uploaded on pairing"). A browser that never paired: all its routes. A
   friend's PC that was paired before: his routes are in his phone's folder and **not visible at all** for my phone –
   a new pairing shows only my phone's folder; his folder comes back when he pairs again. (Rare edge: routes he
   planned after unpairing join my phone and go up with the pairing.)
3. Delete of a route with 📱 → on the next save it goes to the phone's recycle bin.
4. Reload / closing the tab never loses anything unsaved.
5. **Save at once** (owner 2026-10-31, the app's Save – replaces the field of 2026-10-30 below): a click on Save / "Aufs
   Handy sichern" (or sheet ⋯ → "Save route") saves at once, no field, no question – the open saved route is overwritten
   (its name stays), else a new route under the app's proposal (`RouteRules.newRouteName`, mirrored in `plans.ts`: the
   link's title while its points are unchanged, else the place proposal "Vellau → Leiteralm", else "Route 31 Oct,
   10:12"; a taken name gets " (2)"). A rename is a click on "Saved as ‚Name‘ ✎" (the name field in place; Enter
   renames, Escape keeps it). Sheet ⋯ → "Save as new route" makes a copy. Paired, Save also sends everything waiting.
   *Before (2026-10-30, replaced):* **Save as in Word**: a click on Save / "Aufs Handy sichern" opens a small field right under the
   button (a popover, no dialog): the name – the open saved route's, or the proposal Start → Destination – selected,
   and one button "Speichern" / "Aufs Handy sichern". Enter confirms, Escape or a click beside it cancels. **Same
   name:** overwrites the open saved route. **New route:** a new entry with that name. **A saved route under a changed
   name:** like "Save as" – a NEW route with the new name, the old one stays unchanged; the new one is the open route
   from then on. Never a question "overwrite or new". **Nothing new for the open route, only waiting changes** (routes
   from before pairing, a rename, a delete, a GPX import): the click sends at once, no field. Rename without saving:
   ⋮ in My routes. The sheet's ⋯ → Save route opens the same field (no Save / Save as new dialog, no name dialog).

**Phone window – small:** state with dot + one sentence; not paired: "Handy verbinden" → QR code, 3 steps, check
number; paired: "Jetzt abgleichen", "Trennen" (no question). "Wie funktioniert das?" expands the explanation and the
privacy line in place. At the bottom, small: "Anderes Handy verbinden", "Routen von ‹Handy› aus diesem Browser
entfernen" (closed folders).

**Built (cloud, 2026-10-30):** `main.ts` `saveEntry` / `headerSave` / `syncBadge` (header right, `#headActs`),
`plans.ts` `myPlansDialog` (one list; `.waiting` = paired + `dirty`, 🖥 = not paired or `mine`, 📱 = paired + `onPhone`,
`.current` = the open route; ⋮ menu placed fixed at its button), `phoneDialog`, `phonePill`, `savePopover` (rule 5),
`appDate` (the app's `common_date` pattern, "30. Okt 2026"); `sync.ts` `adoptNone` (rule 2); engine `syncList` +
`dirty`, `onPhone` (`WebSyncJoinTest`). Light green of the open route `--current`, GPX purple `--gpx` (the app's
`OnPathColors.Gpx`). The marks (`fach:<key>:marks`) are shown again since 2026-10-31 as the app's tags – "New" / "Changed" ("Neu" / "Geändert", app keys `routes_tag_*`) after the name, light blue pill (`--tag-bg` / `--tag-fg` = `TagContainer` / `TagInk`), gone when the route is opened; bold still means "waiting". Delete in the ⋮ menu is
not red (red only for errors). Two choices not in the rules: the light ✓ Save opens the field too when nothing waits (a
"Save as" of an unchanged route); the ⋮ → Export GPX of a route opens it and exports once it is planned (a track
downloads at once, named as the app's `GpxWriter.fileName`).
