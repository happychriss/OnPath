package com.onpath.app.data

import android.content.Context
import android.content.SharedPreferences
import com.onpath.app.map.ReliefAuto
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.setup.CheckId
import com.onpath.app.setup.Felt
import com.onpath.app.setup.LastSeen
import com.onpath.app.setup.VoiceSetup
import com.onpath.app.setup.VoiceStatus
import java.io.File

/** Small persisted settings and the auto-saved current plan (R-08). */
class Prefs internal constructor(private val sp: SharedPreferences, filesDir: File) {
    /** The port the settings logic ([StoredSettings]) works on; [sp] stays for the lazy writer ([LazyPrefs]). */
    private val store: KeyValueStore = SharedPrefsStore(sp)

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("onpath", Context.MODE_PRIVATE), context.applicationContext.filesDir)

    // ---- small app state, all in this one place ----

    /**
     * Settings → Plan → „Markierten Wegen folgen“ alone (the same key as [settings]' markedTrails): what every routing
     * engine reads at each route (routing/EngineProvider). A value of the wrong type never crashes: Standard, reported.
     */
    val markedTrails: Int get() = StoredSettings.markedTrails(store)
    /** Settings → Offline maps → „Karten im WLAN aktuell halten“ alone (cells/AppCells). */
    val mapsKeepFresh: Boolean get() = StoredSettings.mapsKeepFresh(store)

    /** When the automatic update check last ran (epoch ms; 0 = never). */
    var updateCheckMs: Long
        get() = StoredState.updateCheckMs(store)
        set(v) = StoredState.setUpdateCheckMs(store, v)

    /** Holds on the map that did something, up to [com.onpath.app.domain.HoldHint.LEARNED_HOLDS] (the „Halten“ pill stops then). */
    var holdsDone: Int
        get() = StoredState.holdsDone(store)
        set(v) = StoredState.setHoldsDone(store, v)

    /**
     * „Akku sparen“ for one tour (owner, R-10): null = off, [com.onpath.app.domain.tour.BatterySave.NEXT] =
     * the next tour, else that tour's id – kept across a restart (R-07); `recording/BatteryWatch` writes it.
     */
    var batterySaveMark: Long?
        get() = StoredState.batterySaveMark(store)
        set(v) = StoredState.setBatterySaveMark(store, v)

    /** What tour [tour] keeps of its battery warnings over a restart (R-10); `recording/BatteryWatch` writes it. */
    fun batteryWarnings(tour: Long) = com.onpath.app.domain.tour.BatteryWarnings.State.decode(StoredState.batteryWarnings(store), tour)
    fun setBatteryWarnings(tour: Long, state: com.onpath.app.domain.tour.BatteryWarnings.State) = StoredState.setBatteryWarnings(store, state.encode(tour))

    /** The newest crash already announced (Problems' time; the next one is said once). */
    var crashShownUntil: Long
        get() = StoredState.crashShownUntil(store)
        set(v) = StoredState.setCrashShownUntil(store, v)

    /**
     * Live sharing: the name on the viewer page ("Tour von …"); null = never asked, "" = asked and left empty. In Android's
     * backup with the other settings (onpath.xml) – the user's own setting; the share's link secret is never backed up
     * (live/LiveFiles, not in backup_rules.xml).
     */
    var liveName: String?
        get() = StoredState.liveName(store)
        set(v) = StoredState.setLiveName(store, v)

    /** The app language override (LanguageChoice name; null = the phone's). */
    var appLanguage: String?
        get() = StoredState.appLanguage(store)
        set(v) = StoredState.setAppLanguage(store, v)

    /** Fingerprint of the last share / open intent handled (IncomingIntent: not handled twice after a restart). */
    /** My routes' order as `RouteSort.encode` wrote it (owner); null = never chosen (newest first). */
    var routesSort: String?
        get() = StoredState.routesSort(store)
        set(v) = StoredState.setRoutesSort(store, v)

    /**
     * The tour under My routes → Zuletzt while the map is empty (owner: exactly one plan there – the one
     * worked on last; RoutesState.recentId); -1 = none known.
     */
    var zuletztId: Long
        get() = StoredState.zuletztId(store)
        set(v) = StoredState.setZuletztId(store, v)

    /** The one-time clean-up of older Zuletzt plans ran (RoutesState.trimDrafts): never again. */
    var zuletztTrimmed: Boolean
        get() = StoredState.zuletztTrimmed(store)
        set(v) = StoredState.setZuletztTrimmed(store, v)

    var lastIncomingIntent: String?
        get() = StoredState.lastIncomingIntent(store)
        set(v) = StoredState.setLastIncomingIntent(store, v)

    /**
     * Last chosen activity (owner: the app always starts with it; fresh install → Hike). Older installs:
     * the activity the old app started with ([LastActivity] – Settings default before the stale key activity).
     */
    var activity: Activity
        get() = StoredSettings.activity(store)
        set(v) = StoredSettings.setActivity(store, v)

    /** Last chosen hiking difficulty (SAC T1–T5; fresh install T2, older installs keep the level they started with). */
    var sac: Int
        get() = StoredSettings.sac(store)
        set(v) = StoredSettings.setSac(store, v)

    /** The open plan's own marked-trails level; null = none (the setting counts). */
    var planTrails: Int?
        get() = StoredSettings.planTrails(store)
        set(v) = StoredSettings.setPlanTrails(store, v)

    /** The T level the open plan was routed with; null = none written (a plan from before: [sac] counts). */
    var planSac: Int?
        get() = StoredSettings.planSac(store)
        set(v) = StoredSettings.setPlanSac(store, v)

    /** Writes that may lag (camera, last seen): background, coalesced, never waited for in onStop ([LazyPrefs]). */
    private val later = LazyPrefs.of(sp)

    /** Writes the lagging values now, on the background thread (the screen stops; the caller does not wait). */
    fun flushLazy() = later.flush()

    /** Last camera: lat, lon, zoom. Saved at every camera idle – through [later], not apply() (stalls at onStop). */
    var camera: Triple<Double, Double, Double>?
        get() {
            @Suppress("UNCHECKED_CAST")
            (later.peek("camera") as? Triple<Double, Double, Double>)?.let { return it }
            return StoredState.camera(store)
        }
        set(v) {
            if (v == null) return
            later.put("camera", v) { e ->
                e.putFloat(StateKeys.CAM_LAT, v.first.toFloat()).putFloat(StateKeys.CAM_LON, v.second.toFloat()).putFloat(StateKeys.CAM_ZOOM, v.third.toFloat())
            }
        }

    var settings: AppSettings
        get() = StoredSettings.read(store)
        set(v) = StoredSettings.write(store, v)

    var planWaypoints: List<GeoPoint>
        get() = StoredState.planWaypoints(store)
        set(v) = StoredState.setPlanWaypoints(store, v)

    /**
     * What the plan was last saved or loaded as (name, tour id, points): the plan counts as unsaved when its
     * points differ (RouteRules.isUnsaved). Null name = never saved / loaded.
     */
    var planSavedName: String?
        get() = StoredState.planSavedName(store)
        set(v) = StoredState.setPlanSavedName(store, v)
    var planSavedId: Long
        get() = StoredState.planSavedId(store)
        set(v) = StoredState.setPlanSavedId(store, v)
    var planSavedPoints: List<GeoPoint>?
        get() = StoredState.planSavedPoints(store)
        set(v) = StoredState.setPlanSavedPoints(store, v)

    /** The detour points the plan's saved route had ([PlanStore.savedAnchorsJson]: "" = none, null = never written). */
    var planSavedAnchors: String?
        get() = StoredState.planSavedAnchors(store)
        set(v) = StoredState.setPlanSavedAnchors(store, v)

    /** The profile the plan's saved route had ([PlanStore.savedProfile]); null = none written. */
    var planSavedProfile: String?
        get() = StoredState.planSavedProfile(store)
        set(v) = StoredState.setPlanSavedProfile(store, v)
    /** The plan was emptied since it was saved / loaded: no longer that route (PlanStore.linkCut). */
    var planLinkCut: Boolean
        get() = StoredState.planLinkCut(store)
        set(v) = StoredState.setPlanLinkCut(store, v)

    /** The open plan's hidden via points with their profile ([AnchorsJson.writeSet]); null = none. */
    var planAnchors: String?
        get() = StoredState.planAnchors(store)
        set(v) = StoredState.setPlanAnchors(store, v)

    /**
     * Multi-day tours (stage 4, ui/MultiDayFlow): the open tour's days and night marks (JSON); null = a normal plan. Kept
     * like the plan's points, so a restart keeps them.
     */
    var planMultiDay: String?
        get() = StoredState.planMultiDay(store)
        set(v) = StoredState.setPlanMultiDay(store, v)

    /** The day of a multi-day tour being followed as the plan (JSON, ui/MultiDayFlow); null = none. */
    var planDayFollow: String?
        get() = StoredState.planDayFollow(store)
        set(v) = StoredState.setPlanDayFollow(store, v)

    /** Map areas of multi-day tours the user said "load" to (cell ids), kept beside every plan's corridor. */
    var multiDayMapCells: Set<String>
        get() = StoredState.multiDayMapCells(store)
        set(v) = StoredState.setMultiDayMapCells(store, v)

    /** The opened trip's map areas per day (the label top right, TripMaps). */
    var multiDayTripMaps: String?
        get() = StoredState.multiDayTripMaps(store)
        set(v) = StoredState.setMultiDayTripMaps(store, v)

    /** The plan's points as the last plan link brought them (snapped by the router); null = none (core feature C15). */
    var planLinkPoints: List<GeoPoint>?
        get() = StoredState.planLinkPoints(store)
        set(v) = StoredState.setPlanLinkPoints(store, v)

    /** Waypoints placed on a POI: passed exactly, never straightened by the router. */
    var planPinned: Set<GeoPoint>
        get() = StoredState.planPinned(store)
        set(v) = StoredState.setPlanPinned(store, v)

    /**
     * Removes the stored pace learned across tours ("paceStore") once – pace is learned per tour only (owner).
     * Returns true when there was one.
     */
    fun dropOldLearnedPace(): Boolean = StoredState.dropOldLearnedPace(store)

    /**
     * Relief switched off by the app on a slow phone (map/ReliefAuto) – kept apart from the setting itself: "reliefAutoOff"
     * = the app did it once (never twice), "reliefByUser" = the user set Relief by hand in Settings → Map (always wins).
     */
    var reliefAuto: ReliefAuto.State
        get() = StoredState.reliefAuto(store)
        set(v) = StoredState.setReliefAuto(store, v)

    // ---- Phone setup (docs/design/onboarding-phone-check.md) ----
    /** Phone setup: the voice's test sentence was heard (spoken directions start only then). */
    var voiceHeard: Felt
        get() = StoredState.voiceHeard(store)
        set(v) = StoredState.setVoiceHeard(store, v)

    /** The speech output for the app language as last found (recording/Speaker). */
    var voiceStatus: VoiceStatus
        get() = StoredState.voiceStatus(store)
        set(v) = StoredState.setVoiceStatus(store, v)

    /** Which engine lacks the voice and whether Google's is there (the voice step's text), as last found. */
    var voiceFix: VoiceSetup.Fix?
        get() = StoredState.voiceFix(store)
        set(v) = StoredState.setVoiceFix(store, v)

    /** The last check of the speech engines as one line (diagnostics export: engine, version, voices). */
    var voiceDetail: String
        get() = StoredState.voiceDetail(store)
        set(v) = StoredState.setVoiceDetail(store, v)

    /** The user's answer to the vibration test ("Did you feel it?"). */
    var vibrationFelt: Felt
        get() = StoredState.vibrationFelt(store)
        set(v) = StoredState.setVibrationFelt(store, v)

    /** The user went through the steps for their phone brand ("Done"). */
    var brandStepsDone: Boolean
        get() = StoredState.brandStepsDone(store)
        set(v) = StoredState.setBrandStepsDone(store, v)

    /**
     * The brand page was answered once („Erledigt“ or „Später“, owner): it never comes before a tour again
     * (PhoneCheck.ONCE_BEFORE_TOUR) – only Settings → Phone setup keeps it.
     */
    var brandAnswered: Boolean
        get() = StoredState.brandAnswered(store)
        set(v) = StoredState.setBrandAnswered(store, v)

    /** Notifications were put off once („Später“, owner): never asked before a tour again – Settings keeps it. */
    var notificationsAnswered: Boolean
        get() = StoredState.notificationsAnswered(store)
        set(v) = StoredState.setNotificationsAnswered(store, v)

    /** „Los geht's“ on the welcome page ([com.onpath.app.ui.setup.WelcomePage]) was tapped – it is shown once. */
    var welcomePageSeen: Boolean
        get() = StoredState.welcomePageSeen(store)
        set(v) = StoredState.setWelcomePageSeen(store, v)

    /** The first start's guide was answered – it is shown once. */
    var setupWelcomeSeen: Boolean
        get() = StoredState.setupWelcomeSeen(store)
        set(v) = StoredState.setSetupWelcomeSeen(store, v)

    /** The first map's window with its reason ([com.onpath.app.ui.progress.FirstMapWhy]) was closed – it is shown once. */
    var firstMapWhySeen: Boolean
        get() = StoredState.firstMapWhySeen(store)
        set(v) = StoredState.setFirstMapWhySeen(store, v)

    /** „Abbrechen“ on the first map: no map for here by itself until the user asks for one ([com.onpath.app.ui.FirstMapReason]). */
    var firstMapStopped: Boolean
        get() = StoredState.firstMapStopped(store)
        set(v) = StoredState.setFirstMapStopped(store, v)

    /** How often each system dialog was shown (location, notifications) – after a denial Android may stop showing it. */
    fun asks(what: String): Int = StoredState.asks(store, what)
    fun countAsk(what: String) = StoredState.countAsk(store, what)

    /** Recommended checks put off with "Later" before a tour: id → when (ms). */
    fun snoozed(now: Long): Set<CheckId> = StoredState.snoozed(store, now)
    fun snooze(id: CheckId, now: Long) = StoredState.snooze(store, id, now)

    /** What was fine when OnPath was last open, and when (for "your phone removed …"). */
    var lastSeen: LastSeen?
        get() {
            (later.peek("lastSeen") as? LastSeen)?.let { return it }
            return StoredState.lastSeen(store)
        }
        // written in Activity.onStop – through [later], so onStop never waits for the disk
        set(v) { if (v != null) later.put("lastSeen", v) { e -> e.putLong(StateKeys.LAST_SEEN_AT, v.atMs).putString(StateKeys.LAST_SEEN_OK, v.ok.joinToString(",") { it.name }) } }

    /** Developer tools unlocked by 7 taps on the version in Settings → About (owner); stays. */
    var devToolsUnlocked: Boolean
        get() = StoredState.devToolsUnlocked(store)
        set(v) = StoredState.setDevToolsUnlocked(store, v)

    /**
     * Developer tools → „Tourvorschläge“ (docs/design/tour-suggestions.md stage 4): on by default
     * (owner: on for everyone with the card row); the switch stays as an off-switch.
     */
    var suggestTest: Boolean
        get() = StoredState.suggestTest(store)
        set(v) = StoredState.setSuggestTest(store, v)

    /**
     * Developer tools → „Day table: all columns in one row“ (night answers 27./28.11.): the multi-day day table with km · Σ km ·
     * ↑ m · time in one row as in the planner; off (default) = Σ km grey under the day's km (ui/DayTableLayout).
     */
    var dayTableOneRow: Boolean
        get() = StoredState.dayTableOneRow(store)
        set(v) = StoredState.setDayTableOneRow(store, v)

    /** Developer tools → „Wait box: longer sentence“ (night answer): which sentence the map wait box says; the owner chooses. */
    var waitWhyLong: Boolean
        get() = StoredState.waitWhyLong(store)
        set(v) = StoredState.setWaitWhyLong(store, v)

    /**
     * Developer tools → „Interne Updates“ (captain): the updater also offers test builds (`test-…` pre-releases,
     * update/UpdateChoice); off (default) = only the released versions. A test build looks for them always.
     */
    var internalUpdates: Boolean
        get() = StoredState.internalUpdates(store)
        set(v) = StoredState.setInternalUpdates(store, v)

    /**
     * Developer tools → „Straßennamen ansagen“ (captain): a turn says the street it goes onto – "rechts in die
     * Laurinstraße" (navigation/StreetNames); on by default (owner), off = no names.
     */
    var announceStreetNames: Boolean
        get() = StoredState.announceStreetNames(store)
        set(v) = StoredState.setAnnounceStreetNames(store, v)

    /**
     * Developer tools → „Kreuzungen ansagen“ (captain): bike "Kreuzung überqueren, dann noch 2 Kilometer
     * weiter", on foot "Geradeaus" at a lone branch (navigation/CrossingCues); on by default (owner), off = none.
     */
    var announceCrossings: Boolean
        get() = StoredState.announceCrossings(store)
        set(v) = StoredState.setAnnounceCrossings(store, v)

    /** Last visit to Settings → Diagnostics (ms): newer serious problems colour its list line red (owner). */
    var diagnosticsSeenMs: Long
        get() = StoredState.diagnosticsSeenMs(store)
        set(v) = StoredState.setDiagnosticsSeenMs(store, v)

    /** Last check for newer routing data after a route (ms since epoch; AppViewModel.checkRoutingData). */
    var routingDataCheckedAt: Long
        get() = StoredState.routingDataCheckedAt(store)
        set(v) = StoredState.setRoutingDataCheckedAt(store, v)

    /** The followed line is a shown/imported track, not the plan ("Continue navigation" then does not re-plan). */
    var followIsTrack: Boolean
        get() = StoredState.followIsTrack(store)
        set(v) = StoredState.setFollowIsTrack(store, v)
}
