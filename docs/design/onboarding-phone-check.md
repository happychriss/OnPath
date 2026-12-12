# Onboarding and "Phone check": permissions, location, vibration, battery

Status: **built in 0.13.0** (owner: yes to all four decisions of §12). Code: `setup/PhoneCheck.kt`, `setup/SetupGuide.kt` (pure rules), `ui/setup/` (reader, guide screen, Settings → Phone setup), `recording/Cues.kt` (vibration incl. test). Core feature C17.

Goal: an older hiker or cyclist sets OnPath up once, understands *why* each thing is needed, and can trust that on the
trail it still works – also after months without use, on any brand of phone and in English or German. The owner can
test only on a Pixel 8, so the design follows Android's documented behaviour and keeps every check a pure, unit-tested
rule (section 10).

## 1. Principles

1. **The app works without anything.** Map, planning, search and My routes need no permission. Nothing blocks the
   app; every request can be skipped ("Later") and asked again where it is needed. (CLAUDE.md "robust first".)
2. **Ask in context, one thing at a time** (Android: "wait until the user interacts with the feature" –
   [runtime permissions](https://developer.android.com/training/permissions/requesting)). Location is asked when the
   user taps ◎ or *Start*, not at the first screen. Never two system dialogs in one go.
3. **Explain first, in plain words, then show the system dialog.** Our own screen says what OnPath does with it and
   what the user gains ("So the map shows where you are and the tour is recorded"), and which choice to pick – never
   quoting system button text (it differs per Android version and language). Only where Android gives us the label
   (`getBackgroundPermissionOptionLabel()`) do we name it. **Exception (owner 2026-11-08 evening, his word wins):** the
   location step names Android's choice „Bei Nutzung der App“ / “While using the app” – picking it is the one thing
   that matters there.
4. **One step engine, three entry points:** (a) *Set up at home* after the first start (optional, ~1 minute),
   (b) *Before the tour* when Start is tapped (only what is missing and needed), (c) *Settings → Phone setup*
   (everything, with a traffic light). Same steps, same texts, same tests.
5. **Check again every time the app comes back** (`onResume`) – the phone, the user or Android may have taken
   something away. A step that the user fixed in system settings turns green by itself when they come back; no
   "Done" button needed.
6. **Say what happened, calmly, without blame:** "Your phone removed OnPath's location access because OnPath was not
   used for some months. That is normal – allow it again in one step."
7. **Older users:** one decision per screen, body text ≥ 16 (`OnPathType`), large buttons (≥ 56 dp), one primary
   button + "Later", a step counter ("Step 2 of 3"), a picture of what will happen, no jargon ("access to your
   location", not "permission"; "phone settings", not "system settings"), works at font scale 2.0 and with TalkBack.
8. **No Google Play services, no tricks:** only public Android / AndroidX APIs; no direct battery-exemption dialog
   (Play policy, section 9); no background location unless the owner decides so (section 9).

## 2. What OnPath needs from the phone

| # | Item | Why (user words) | Needed for | Check (API) | Fix (screen) | Can be taken away by |
| --- | --- | --- | --- | --- | --- | --- |
| L1 | Location access "while using the app" | the dot on the map, recording, guidance | Navigate, recording, ◎ | `checkSelfPermission(FINE/COARSE)` | system dialog; after 2 denials: App info → Permissions | user; **unused-app reset** |
| L2 | **Precise** location | the track and turn guidance need metres, not ~3 km² | recording, guidance | FINE granted (COARSE only = approximate) | ask FINE+COARSE again → "Change to precise" ([location permissions](https://developer.android.com/develop/sensors-and-location/location/permissions)) | user |
| L3 | Location switched on (phone) | without it the phone gives no position at all | as L1 | `LocationManager.isLocationEnabled` | `ACTION_LOCATION_SOURCE_SETTINGS` | user, quick settings tile |
| N1 | Notifications allowed | the recording notification: you see that it records and can pause; off-route question when the screen is off | recording, off-route question | `NotificationManagerCompat.areNotificationsEnabled()` + channel importance ≠ NONE for `recording`, `navigation`, `offroute-question` | API 33+: system dialog; else `ACTION_APP_NOTIFICATION_SETTINGS` / `ACTION_CHANNEL_NOTIFICATION_SETTINGS` | user; unused-app reset (API 33+) |
| V1 | Vibration felt | turn cues in the pocket (1× left, 2× right), off-route warning | junction / off-route vibration | `Vibrator.hasVibrator()`; **no API tells whether the user's settings mute it** → *Test vibration* + "Did you feel it?" | Pixel: Sound & vibration → Vibration & haptics → Alarm vibration on | user (vibration master switch, alarm vibration, intensity 0) |
| B1 | Battery: not "Restricted" | with "Restricted" Android may stop the recording in the background | recording with the screen off | `ActivityManager.isBackgroundRestricted()` (API 28) | App info → Battery → "Unrestricted"/"Optimized" (`ACTION_APPLICATION_DETAILS_SETTINGS`) | user; some brands do it by themselves |
| B2 | Brand battery killers (Samsung, Xiaomi, Huawei/Honor, OnePlus, Oppo/realme) | these phones close apps in the background more than Android itself | long recordings | `Build.MANUFACTURER` (+ B1, standby bucket) | brand page with steps (section 6) | brand power manager, OS updates (OnePlus: "reverted randomly") |
| B3 | Battery saver's location mode | some phones turn GPS off with the screen when battery saver is on | recording with battery saver | `PowerManager.isPowerSaveMode` + `getLocationPowerSaveMode()` (API 28) | Battery saver settings (`ACTION_BATTERY_SAVER_SETTINGS`) | user, automatic battery saver |
| H1 | Unused-app reset / hibernation | a seasonal app: after "a few months" unused, Android removes location (and on 12+ notification) access and pauses background work | season start | `PackageManagerCompat.getUnusedAppRestrictionsStatus` (androidx.core ≥ 1.7; we have 1.15) | `IntentCompat.createManageUnusedAppRestrictionsIntent` via `startActivityForResult` ([hibernation](https://developer.android.com/topic/performance/app-hibernation)) | Android (automatic) |
| U1 | Install updates (sideloaded builds only) | so OnPath can install its own updates | Settings → Updates | `packageManager.canRequestPackageInstalls()` | `ACTION_MANAGE_UNKNOWN_APP_SOURCES` | user; not in the Play version (A-003) |
| S1 | Storage (Android 8–9 only) | GPX backup copy in Documents | backups | as today | as today | – |

Not needed (and not asked): background location (section 9), exact alarms, full-screen intents (showing Navigate over
the lock screen uses `setShowWhenLocked`, no permission), Bluetooth, contacts, camera (QR pairing uses the system
camera app's link).

**Required vs recommended:** for *recording / Navigate*, L1 + L2 + L3 are **required** (without them the tour cannot
start – as today, but explained); N1, V1, B1–B3 are **recommended** (the tour starts, the step offers to fix it once
per tour start at most, "Later" always possible); H1 and U1 are **optional** (Settings only, plus the season-start
message).

## 3. What the app does today (gaps)

From the code inventory of 2026-10-29:
- The system dialog for location **and** notifications opens at the very first screen (`MainActivity.onCreate →
  requestLocation(false)`), combined, without our explanation – against principle 2 and Android's guidance; older
  users then decide before they know what the app is.
- Approximate-only location: the dialog comes back at every start (`hasLocation()` checks FINE), with no explanation;
  recording then fails with a long sentence about Settings → Apps.
- Notifications: never checked; when blocked, the recording notification and the off-route question silently do not
  appear (only Problems warnings).
- Battery, battery saver, standby bucket, hibernation, Do Not Disturb, vibration settings: never checked. Two static
  hints in Settings → Navigation.
- `ACCESS_BACKGROUND_LOCATION` is in the manifest but never requested – it is used only to continue a tour after a
  reboot (`TourInterruptedReceiver`). Its presence alone starts the Play declaration (section 9).
- Good already: USAGE_ALARM for navigation vibration (passes Do Not Disturb and silent mode on stock Android – it is
  an "alarm"), GPS-off and no-permission states on the ◎ button, the interrupted-tour notification, `failLoud`.

## 4. The system

### 4.1 Model (pure, `data/PhoneCheck.kt`, unit-tested)

```
data class PhoneState(            // read by a small Android adapter, PhoneStateReader
    sdk: Int, brand: String,
    location: Grant,              // NONE / APPROXIMATE / PRECISE
    locationOn: Boolean,
    canAskLocation: Boolean,      // false after 2 denials (shouldShowRequestPermissionRationale + our own count)
    notifications: Grant3,        // ON / OFF / CHANNEL_OFF
    hasVibrator: Boolean, vibrationFelt: Felt,   // UNKNOWN / YES / NO (user's answer, remembered)
    backgroundRestricted: Boolean, standbyBucket: Int?, powerSave: Boolean, locationPowerSaveMode: Int?,
    unusedAppReset: ResetStatus,  // ENABLED / DISABLED / NOT_AVAILABLE / UNKNOWN
    lastSeen: LastSeen,           // what was granted when the app was last open + when (Prefs)
)
enum class Need { REQUIRED, RECOMMENDED, OPTIONAL }
data class Check(val id: CheckId, val ok: Boolean, val need: Need, val taken: Taken?)   // taken = USER / RESET / UNKNOWN
object PhoneCheck {
    fun all(s: PhoneState): List<Check>                     // Settings page
    fun beforeTour(s: PhoneState, a: Activity, vib: JunctionVibration): List<Check>   // only missing + relevant
    fun firstSetup(s: PhoneState): List<Check>
    fun takenAway(prev: LastSeen, now: PhoneState, daysUnused: Int): List<Check>   // "your phone removed …"
}
```
- **Relevance:** vibration only if the user's setting is not OFF; B2 only for listed brands; B3 only while battery
  saver is on; U1 only in the sideload build.
- **"Taken away by the phone"**: granted at last use, missing now, `unusedAppReset == ENABLED` and ≥ 60 days since last
  use → `Taken.RESET` (the calm text of principle 6); otherwise `Taken.USER` ("Location access is off").
- `PhoneState` goes into the diagnostics export (one line per item) – testers with other phones send us what their
  phone says (section 10).

### 4.2 The guide (UI, `ui/setup/SetupGuide.kt`)

A full-screen sheet with one step per screen:
- **Header**: "Step 1 of 3" + a large icon (location pin, bell, vibrating phone, battery).
- **Why** (2 short sentences) + **what to do** ("On the next screen: choose “Precise” and “While using the app”.") – our words; the
  location step names Android's choice (owner 2026-11-08 evening, principle 3's exception).
- **One primary button** ("Continue" → system dialog or settings screen) and **"Later"**.
- Coming back (`onResume`) re-reads `PhoneState`: done → a green check "✓ Location allowed" for 1 s, next step; not
  done → the same step again with the *after-denial* text ("No problem. You can allow it later in Settings → Phone
  setup." / after 2 denials: "Android does not ask again. Tap Continue, then *Permissions → Location*.").
- **End**: a summary with traffic lights and "Done".

### 4.3 Entry points

1. **First start** (Chriss 2026-11-30, picture B; the welcome page before it is gone): the guide opens at once on the first
   missing step – location, location switched off, the voice only when its offline data is missing. Its first page carries the
   welcome and one sentence, then the step in bold. Nothing missing → no page (with the location allowed already none at all).
   Asked once, from the first answer on. The quiet voice check answers ~1 s later: a missing voice joins when the user goes on
   (`SetupGuide.joined`), so „Schritt 1 von N“ never changes under a page. The restore offer and the loading modal keep their
   order rules (`RestoreOfferRule`), waiting for the guide.
2. **Before the tour** – *Start navigation / Start recording* runs `beforeTour`: required items missing → the guide
   (the tour starts at its end, as `withLocation{}` does today); only recommended items missing → one quiet line in
   the plan sheet ("⚠ Vibration not tested · Battery may stop recording – Check") at most once per day, never blocks.
3. **Settings → Phone setup** (new first item of the "App" group, beside Privacy): the list from `PhoneCheck.all`
   with ✓ / ⚠ / ✗, each row: title, one line why, state, and **Fix** (opens the same step). Below: "What OnPath does
   with it" – links to Privacy for data, and per item what happens without it.
   In the Settings list (owner 2026-10-30, `SettingsSummary.phone` / `groups`): something a tour needs is missing →
   the row moves to the **top** of the list (no heading), red ✗, "1 item needed for tours", and the ☰ menu gets a red
   "⚠ Phone setup" as its first item (opens this page); only recommended items missing → its normal place, amber
   "2 recommended"; all fine → "Everything set up". The phone state is re-read on every return to the app.
4. **Locate ◎ / GPS states** stay as today, but the tap opens the guide's L-steps instead of the bare system dialog.
5. **Season start**: `takenAway(...)` non-empty at app start → one calm card at the next tour start (principle 6), not
   a modal at app open.

### 4.4 Texts (EN; DE in `strings_setup.xml`, reviewed via `tools/i18n`) – short texts approved by the owner 2026-11-08

| Step | Title | Why | What to do |
| --- | --- | --- | --- |
| L1 | Your location | For the dot on the map and your track. Your location and tours stay on your phone. | On the next screen: choose **“While using the app”**. (owner 2026-11-08 evening; precise location is the L2 step's) |
| L2 | Precise location | A tour needs your precise location – an approximate one is often a kilometer off. | On the next screen, change to **precise location**. |
| L3 | Location is off | When location is off on your phone, no app knows where you are – not even OnPath. | Tap Continue and switch location on. |
| N1 | Notifications | With them your lock screen shows the next turn (“Left in 300 m · arrive 13:00”) – and you know at once when you leave the route. Recording and buzzes work without them too. | Allow notifications. |
| V1 | Vibration | With the phone in your pocket OnPath buzzes before junctions: one = left, two = right, three long = off the route. The test shows whether you feel it. *No vibrator:* state “Not on this phone” (grey, no tick) + “This phone cannot vibrate. OnPath shows each turn on the screen and on the lock screen instead (“Left in 300 m”) – so keep notifications on.” | Tap **Test**. Did you feel it? **Yes** / **No** (No → “Your phone's vibration is low or off. Tap “Open sound settings” …” with the Pixel path, and that button). |
| B1 | Battery | If your phone limits OnPath's battery use, it can stop OnPath on the way – part of your track goes missing and the buzzes stop. | Tap Continue → Battery and choose **Unrestricted** – not Restricted. |
| B2 | [Brand] phones | [Brand] phones close apps in the background to save battery – sometimes in the middle of a tour. Then recording and buzzes stop. Here is how to prevent it: | numbered steps for that brand (section 6) |
| B3 | Battery saver | On this phone battery saver turns location off as soon as the screen goes off – then part of your track goes missing. *Row ✓ (GPS kept):* “Battery saver is on, but on this phone it keeps GPS running with the screen off – your track stays complete.” | Turn battery saver off for the tour – or keep the screen on. |
| H1 | When you don't use OnPath for a while | If you don't open OnPath for a few months, say over winter, Android takes back what you allowed it, like your location. At the first tour of the season OnPath then asks again – a few taps. With this switched off, everything simply keeps working after the break. | Tap Continue, then switch off **Pause app activity if unused** (wording varies by phone). |

The "why" texts read right next to a green ✓, an amber ⚠ and a red ✗ – the Settings row shows the same text in every state.

Rules: "you" form (DE "du", as the website), no word "permission" in titles, numbers in plain words, no system
button labels except from APIs.

## 5. Location in detail

- Request **FINE + COARSE together** (Android 12+: "don't request ACCESS_FINE_LOCATION by itself"). Result COARSE
  only → L2 step with its own explanation, then ask again (the system shows "Change to precise location").
- **Do not ask at every start.** Count our asks per item in Prefs; after the system stops asking
  (`shouldShowRequestPermissionRationale == false` after a denial) send to App info with exact steps.
- Approximate-only users can still plan and see an approximate circle; recording asks L2 at Start.
- Location services off (L3): today's `ACTION_LOCATION_SOURCE_SETTINGS`, explained.
- "Improve location accuracy" (Wi-Fi/Bluetooth scanning, Google's location accuracy): not checked – OnPath's track
  is GPS only; network fixes only help the dot when GPS is weak.

## 6. Battery and brands

- **Stock Android / Pixel**: a location foreground service started from the visible app keeps running in Doze and with
  battery "Optimized"; only **"Restricted"** (`isBackgroundRestricted`) is a problem → B1. Also show the standby
  bucket in Diagnostics (`UsageStatsManager.getAppStandbyBucket`, own app, no permission) – `RESTRICTED` explains a
  stopped background download.
- **No direct exemption dialog**: Play allows `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` only for chat/VoIP, safety, task
  automation and device-companion apps ([Doze](https://developer.android.com/training/monitoring-device-state/doze-standby));
  OnPath uses a foreground service instead and, if needed, the App info screen.
- **Brands** (ranking and paths from [dontkillmyapp.com](https://dontkillmyapp.com/): Huawei, Xiaomi, OnePlus,
  Samsung worst; Pixel best):

  | Brand (`Build.MANUFACTURER`) | Steps we show (short) |
  | --- | --- |
  | samsung | Settings → Battery → Background usage limits → *Never auto sleeping apps* (DE „Apps nie automatisch in Stand-by“, read from the S10's Device care, One UI 4.1; older: *Never sleeping apps*): + → OnPath. Then Apps → OnPath → Battery → **Unrestricted** – in this order: an app that is already unrestricted may be missing in the list. |
  | xiaomi, redmi, poco | App info → *Autostart* on; App info → Battery saver → **No restrictions**; in Recent apps pull OnPath down → lock 🔒. |
  | huawei, honor | Settings → Battery → *App launch* → OnPath → switch off *Manage automatically*, then all three switches on. |
  | oneplus, oppo, realme | Battery → Battery optimization → OnPath → **Don't optimize**; App info → *Allow background activity*; lock in Recent apps. |
  | others | App info → Battery → **Unrestricted** (or "Don't optimize"). |

  The steps stand in the app as numbered paths (captain / Chriss 2026-12-12, `ui/setup/BrandPage.kt`); the website's help
  is only a small „Mehr Infos ›“ under them. The button opens Samsung's never-sleeping list through its documented deep link
  ([Samsung](https://developer.samsung.com/mobile/app-management.html), `activity_type` 2) when the phone resolves it, else
  App info (`ACTION_APPLICATION_DETAILS_SETTINGS`) – the other brands document no such page. Pictures of another brand:
  debug builds read `files/debug-brand`. Texts
  are ours, inspired by dontkillmyapp (its API asks for contact + credit before reuse – we only link). Menu names
  change between OS versions: say "may be called differently on your phone".
- **Robustness stays in the app too**: START_STICKY restart, the interrupted-tour notification, "Continue" in the app.

## 7. Vibration

- Keep `USAGE_ALARM` for turn and off-route cues: on stock Android alarms pass Do Not Disturb (alarms are allowed by
  default) and silent mode, and background apps must use an "attentional" usage
  ([haptics APIs](https://developer.android.com/develop/ui/views/haptics/haptics-apis)). The user can still mute it:
  the vibration master switch, *Alarm vibration* (Pixel: Sound & vibration → Vibration & haptics), intensity 0, or an
  OEM setting. **No public API reads these** → the only honest check is a test the user feels.
- **Test vibration** button (step V1 and Settings → Navigation): plays the real cues through the same code path as the
  service (`RecordingService.vibrate` moved to a small `Cues` helper) – "left" (1×), pause, "right" (2×) – then asks
  *Did you feel it?* Yes → remembered (`vibrationFelt = YES`, cleared if the phone's vibration state changes, e.g.
  ringer mode); No → steps for this phone (Pixel path verified by the owner; others generic).
- `hasVibrator() == false` → V1 says "This phone cannot vibrate" and the setting shows it.
- The trace keeps "Junction cue … vibrated=…" (proves the app side, as the 2026-10-28 ride showed).

## 8. When OnPath is not used for months (hibernation)

- Android 11+ (and 6–10 with Play services): after "a few months" without opening OnPath, runtime permissions are
  reset; on 12+ the app also hibernates (no background work, cache cleared). Opening the app counts as use; a job
  does not.
- Effect on OnPath: location (and on 13+ notifications) must be allowed again. Maps, tracks and settings stay (not in
  the cache). Nothing breaks thanks to section 5 – the guide asks again at the next ◎ / Start, with the calm
  "your phone removed it" text.
- **Do not push users to switch it off** (it protects their privacy, and Android recommends asking only for apps that
  work mainly in the background). Offer it in Settings → Phone setup as an optional row with a clear explanation, for
  users who want "it simply works at the start of the season".
- Remember `lastSeen` (granted items + date) at every app stop; at the first start after a long pause run
  `takenAway`.

## 9. Google Play consequences (decide before the Play test)

- **Background location:** a location foreground service started from the visible app needs only "while using the
  app" ([FGS restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)).
  Just having `ACCESS_BACKGROUND_LOCATION` in the manifest triggers Play's declaration form + video, and Play treats
  location use outside the app ("passive tracking of routes") strictly
  ([Play background location](https://support.google.com/googleplay/android-developer/answer/9799150)). OnPath uses it
  only to continue a tour automatically after a phone restart. **Recommendation: remove it** – after a restart the
  existing notification says "open OnPath and tap Continue" (one tap; robust-first is kept because no point is lost
  before the restart). Remove the "Allow all the time" hint in Settings → Navigation with it.
- **Battery exemption:** settings screen only (section 6), never the direct dialog.
- **Install updates (U1):** Play version without the updater and `REQUEST_INSTALL_PACKAGES` (A-003).
- The Play listing's data-safety answers follow from section 2 (location on the phone only).

## 10. Testing with only a Pixel 8

- **Pure rules**: `PhoneCheckTest` – every row of section 2 × SDK 26 / 29 / 31 / 33 / 35 × brands × "taken away" cases;
  texts per item exist in EN + DE (`StringFilesTest`).
- **Screenshots**: Paparazzi for every step and the Settings page in EN + DE, at font scale 1.0 and 2.0, small phone
  (`DeviceConfig.NEXUS_5`).
- **Emulator (CI, `e2e.yml`)**: grant / deny / "don't ask again" with UiAutomator; approximate only (`pm grant` COARSE);
  notifications off (`cmd notification`/`pm revoke POST_NOTIFICATIONS`); restricted battery
  (`cmd appops set com.onpath.app RUN_ANY_IN_BACKGROUND ignore`); standby bucket
  (`am set-standby-bucket com.onpath.app restricted`); Doze (`dumpsys deviceidle force-idle`) during a recording;
  hibernation (`cmd app_hibernation set-state com.onpath.app true`) and permission reset; API 26 and 35 images.
- **On the Pixel (owner, 15 min)**: a checklist in this doc's appendix – first start, deny twice, approximate, vibration
  test with Alarm vibration on/off, battery Restricted, a 30-minute screen-off ride.
- **Other phones**: testers send *Diagnostics → Send problem report*; it now contains `PhoneState`. Brand texts are
  marked "not tested on this brand" until a tester confirms.

## 11. Build plan

1. `PhoneState` reader + `PhoneCheck` rules + tests + diagnostics line (no UI change) – small.
2. Guide UI + Settings → Phone setup + strings EN/DE + Paparazzi – medium.
3. Entry points: first-start card instead of the start-up dialog; Start → `beforeTour`; ◎ → guide; season-start card;
   approximate-location fix – medium; core feature tests (C-list) for "tour starts after the guide".
4. Vibration test + `Cues` helper – small.
5. Brand battery pages – small (texts), tester feedback later.
6. Play cleanup (background location out, updater out in the Play build) – with A-003.

## 12. Owner decisions (all four: yes, 2026-10-29)

1. **First start**: welcome card with *Set up now / Later* instead of today's immediate system dialog? (Recommended.) – replaced 2026-11-30: the first missing step is the first page (§4.3).
2. **Background location**: remove before the Play test (one tap on "Continue" after a phone restart)? (Recommended.)
3. **Hibernation**: only an optional row in Settings → Phone setup, no push? (Recommended.)
4. **Vibration test**: part of *Set up now* and offered once before the first tour with vibration on? (Recommended.)

## Appendix – Pixel 8 checklist (owner)

1. Fresh install → the location page, *Later* → the end page → map works, no system dialog.
2. ◎ → step L1 → deny → "No problem…" → ◎ again → deny again → step says "Android does not ask again" → Continue
   opens App info.
3. Allow *approximate* → Start → step L2 → precise → tour starts.
4. Notifications off in App info → Start → step N1 (recommended) → *Later* → tour starts; Settings → Phone setup shows ⚠.
5. Vibration test with Alarm vibration on (felt) and off (not felt → steps shown).
6. App info → Battery → Restricted → Phone setup shows ✗ B1 → fix → ✓ after coming back.
7. 30-minute ride with the screen off, battery saver on → B3 shown before the start; track complete.


## Addendum 2026-10-31: Voice (V2)
A recommended step "Spoken directions" after the vibration test (only while spoken directions are on for bike or
hike): the test sentence through the phone's offline voice → "Did you hear it?"; no offline voice for the app
language → "Load voice" (`TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA`); no speech output at all → a note, Continue.
The voice speaks on a tour only once the answer was yes (`docs/design/voice-guidance.md`).

## Addendum 2026-11-07: Voice on any engine (field report Samsung Galaxy S10)
Play internal test, SM-G973F, Android 12: the phone's engine was Samsung's (`com.samsung.SMT`) without an offline German
voice → "Load voice" → Samsung's language menu and back → every later tap on Test silent, no message. Cause (code + the
phone's log: one engine bind, "speech output MISSING", then nothing): the test reused the speaker that had found no
voice; `Speaker.start()` returned because the engine was bound, `say()` returned on NO_VOICE without a word.
Now (`setup/VoiceSetup` pure + `VoiceSetupTest`, `recording/Speaker`):
- Every tap answers on the screen, right above the buttons: "Checking …", then the sentence (→ "Did you hear it?"), or
  why not (no voice yet, media volume 0, a call, the engine's error code, or "took it but never spoke" after 6 s). A tap
  after "no voice" checks the engines again; so does coming back to the app while the voice step shows.
- Engine choice: the phone's default engine when it has an installed offline voice; else Google's speech services
  directly when installed (`TextToSpeech(ctx, l, "com.google.android.tts")` – no setting to change, its download works
  the same everywhere); else an installed voice that needs the internet (status ONLINE: it speaks, the step keeps asking
  for an offline voice, a tour vibrates when it fails without a network); else MISSING (load it – into Google's when
  installed) or NO_LANGUAGE (the engine does not speak it). A tour whose voice cannot speak vibrates the turns.
- The step names the engine ("Your phone speaks with “Samsung TTS” …") and offers Load voice, Speech Services by Google
  (Play Store, `market://` then https) and the speech output settings (`com.android.settings.TTS_SETTINGS`, else Settings).
- Manifest `<queries>` TTS_SERVICE (Android 11+ package visibility: without it the engines cannot be listed).
- Diagnostics: `voice` = engines, default, versions, per-language voice counts (offline / installed), the voice in use;
  the problem log has the same line at every check.

## Addendum 2026-12-12: the first start's voice page leads to the end (Chriss)
The offline voice is missing → the page right after the location: "Load voice" → back in the app the engines are checked
again → the voice is there: OnPath says the sample sentence by itself, once, and asks "Did you hear the sentence?".
Yes ends the step (`voiceHeard` YES). No, or not loaded, keeps the page with its hints; "Later" goes on. Before, the page
went away as soon as the voice was there, unheard. Rules: `SetupGuide.sampleDue` / `refresh`, test `FirstStartVoiceTest`.
