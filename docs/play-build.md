# Google Play build (A-003)

The Play build is build type `play` in `app/build.gradle.kts`: the same app as the GitHub APK (test map server, same
`com.onpath.app`, same version), but **no own updater** (`BuildConfig.SELF_UPDATE = false`, no Settings → Updates, no
GitHub row in Settings → Privacy, `src/play/AndroidManifest.xml` drops `REQUEST_INSTALL_PACKAGES`), **not
debuggable**, **unminified** (R8 could strip what MapLibre / BRouter reach by reflection; shrinking is a later step
with its own test), signed with the **upload key**. All debug task names (`assembleDebug`, `installDebug`, …) are
unchanged. `PlayBuildTest` guards it. Built on the owner's machine and uploaded by hand – not in `release.yml`.

## Make a bundle
```bash
tools/dev/play_bundle.sh               # bundlePlay through a Gradle slot, checks, → dist/onpath-<version>.aab
SKIP_BUILD=1 tools/dev/play_bundle.sh  # check + copy the bundle already built
```
The version is the default `appVersion` in `app/build.gradle.kts` (versionCode = major*10000 + minor*100 + patch):
Play refuses a versionCode it has seen on any track, so a new upload needs a new release version.
The script checks the built files, not the source: signed with the upload key (its SHA-256 fingerprint is shown – Play
shows the same under *App integrity → Upload key certificate*), not debuggable, versionCode / versionName, targetSdk ≥ 36
(Play minimum since 2026-08-31), no `REQUEST_INSTALL_PACKAGES`, arm64 native libraries, the assets (style, BRouter,
fonts, sprites, licences, overview map – `onpath.overviewAssets`) and a map key (`onpath.mapKey.test`).

## The upload key
`.secrets/upload-keystore.jks` + `.secrets/upload-keystore.properties` (`storeFile` relative to `.secrets/`,
`storePassword`, `keyAlias`, `keyPassword`) – only on the owner's machine, gitignored, never printed.
`ONPATH_SECRETS=<dir>` points elsewhere (a worktree uses the main checkout's folder; tests use a throwaway key).
Without it `bundlePlay` builds **unsigned** (Gradle warns) and the script stops. It is the *upload* key: Play App
Signing holds the key the app ships under and re-signs every upload. A lost upload key can be reset through Play
support (slow) – back up the two files somewhere that is not this disk.

## Upload (by hand, Play Console)
1. First upload only: *Testing → Internal testing → Create new release*, accept **Play App Signing** with a
   Google-generated key, upload `dist/onpath-<version>.aab`, release notes, save, roll out.
2. *Internal testing → Testers*: an e-mail list (up to 100), copy the **opt-in link** for the testers.
3. *App content* declarations before the first rollout: privacy policy https://onpath.earth/privacy/, data safety,
   app access (pairing with the browser needs no login), ads: none, content rating questionnaire, target audience.
   *Monetize → App pricing*: free.

**A phone with a GitHub / debug build cannot update to the Play build** (same `com.onpath.app`, other signature):
uninstall first – that deletes the phone's tours and maps, so back up (Settings → Backup) before. Later Play builds
update in place.

## Two apps on one phone: „OnPath Test“ and the Play app (owner 2026-12-06)

The debug build – the GitHub APK with the in-app updater and the switch „Interne Updates“ – is **„OnPath Test“**: its
own application id `com.onpath.app.test`, so it installs next to the Play app (`com.onpath.app`) instead of over it.
Per build (`app/build.gradle.kts`):

| | Play app (`play`) | OnPath Test (`debug`) |
| --- | --- | --- |
| application id | `com.onpath.app` | `com.onpath.app.test` |
| name on the phone | OnPath | OnPath Test |
| backup folder | `Documents/OnPath` | `Documents/OnPath Test` (`BACKUP_FOLDER`) |
| planner (App Links, plan links, sync mailbox, live page) | `plan.onpath.earth` | `plan-test.onpath.earth` (`PLANNER_HOST`, manifest `plannerHost`) |
| own updater | no (`SELF_UPDATE=false`) | yes |

App Links verify only when each planner host serves `/.well-known/assetlinks.json` for its app: `plan-test` with
`com.onpath.app.test` + the test key's SHA-256, `plan.onpath.earth` with `com.onpath.app` + the Play app-signing key's
SHA-256 (Play Console → Test and release → App integrity). Scripts take the package from `ONPATH_PKG`
(default `com.onpath.app.test`); the instrumentation runner is `com.onpath.app.test.test`.

A phone with the old debug build (`com.onpath.app`, test key) keeps it as a separate app: the new GitHub APK installs
as „OnPath Test“ beside it, empty. The Play app cannot install while that old build is there (same id, other key) –
it has to be uninstalled first, which wipes its database; tours come back from `Documents/OnPath` (Settings → Backup →
restore). No device check by us for this switch (owner 2026-12-06 19:23 UTC): the owner tests it himself.
