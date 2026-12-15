package com.onpath.app.data

import android.content.Context
import android.content.SharedPreferences
import com.onpath.app.debug.Problems
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.map.ReliefAuto
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.setup.CheckId
import com.onpath.app.setup.Felt
import com.onpath.app.setup.LastSeen
import com.onpath.app.setup.PhoneCheck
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

    /** When the automatic update check last ran (epoch ms; 0 = never). */
    var updateCheckMs: Long
        get() = store.getLong("updateCheck", 0)
        set(v) = store.edit().putLong("updateCheck", v).apply()

    /** Holds on the map that did something, up to [com.onpath.app.domain.HoldHint.LEARNED_HOLDS] (the „Halten“ pill stops then). */
    var holdsDone: Int
        get() = try { store.getInt("holdsDone", 0) } catch (e: ClassCastException) {
            Problems.warn("settings", "Setting holdsDone unreadable, counted from 0", e); 0
        }
        set(v) = store.edit().putInt("holdsDone", v).apply()

    /**
     * „Akku sparen“ for one tour (owner, R-10): null = off, [com.onpath.app.domain.tour.BatterySave.NEXT] =
     * the next tour, else that tour's id – kept across a restart (R-07); `recording/BatteryWatch` writes it.
     */
    var batterySaveMark: Long?
        get() = try { store.getLong("batterySaveMark", Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE } } catch (e: ClassCastException) {
            Problems.warn("settings", "Setting batterySaveMark unreadable, off", e); null
        }
        set(v) = store.edit().apply { if (v == null) remove("batterySaveMark") else putLong("batterySaveMark", v) }.apply()

    /** The newest crash already announced (Problems' time; the next one is said once). */
    var crashShownUntil: Long
        get() = store.getLong("crashShownUntil", 0)
        set(v) = store.edit().putLong("crashShownUntil", v).apply()

    /**
     * Live sharing: the name on the viewer page ("Tour von …"); null = never asked, "" = asked and left empty. In Android's
     * backup with the other settings (onpath.xml) – the user's own setting; the share's link secret is never backed up
     * (live/LiveFiles, not in backup_rules.xml).
     */
    var liveName: String?
        get() = try { store.getString("liveName", null) } catch (e: Exception) {
            Problems.warn("settings", "Setting liveName unreadable, asked again", e); null
        }
        set(v) = store.edit().putString("liveName", v).apply()

    /** The app language override (LanguageChoice name; null = the phone's). */
    var appLanguage: String?
        get() = store.getString("appLanguage", null)
        set(v) = store.edit().putString("appLanguage", v).apply()

    /** Fingerprint of the last share / open intent handled (IncomingIntent: not handled twice after a restart). */
    /** My routes' order as `RouteSort.encode` wrote it (owner); null = never chosen (newest first). */
    var routesSort: String?
        get() = try { store.getString("routesSort", null) } catch (e: Exception) {
            Problems.warn("settings", "Setting routesSort unreadable, newest first", e); null
        }
        set(v) = store.edit().putString("routesSort", v).apply()

    /**
     * The tour under My routes → Zuletzt while the map is empty (owner: exactly one plan there – the one
     * worked on last; RoutesState.recentId); -1 = none known.
     */
    var zuletztId: Long
        get() = store.getLong("zuletztId", -1L)
        set(v) = store.edit().putLong("zuletztId", v).apply()

    /** The one-time clean-up of older Zuletzt plans ran (RoutesState.trimDrafts): never again. */
    var zuletztTrimmed: Boolean
        get() = store.getBoolean("zuletztTrimmed", false)
        set(v) = store.edit().putBoolean("zuletztTrimmed", v).apply()

    var lastIncomingIntent: String?
        get() = store.getString("lastIncomingIntent", null)
        set(v) = store.edit().putString("lastIncomingIntent", v).apply()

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

    /** Writes that may lag (camera, last seen): background, coalesced, never waited for in onStop ([LazyPrefs]). */
    private val later = LazyPrefs.of(sp)

    /** Writes the lagging values now, on the background thread (the screen stops; the caller does not wait). */
    fun flushLazy() = later.flush()

    /** Last camera: lat, lon, zoom. Saved at every camera idle – through [later], not apply() (stalls at onStop). */
    var camera: Triple<Double, Double, Double>?
        get() {
            @Suppress("UNCHECKED_CAST")
            (later.peek("camera") as? Triple<Double, Double, Double>)?.let { return it }
            return if (!store.contains("camLat")) null else Triple(
                store.getFloat("camLat", 0f).toDouble(), store.getFloat("camLon", 0f).toDouble(), store.getFloat("camZoom", 12f).toDouble()
            )
        }
        set(v) {
            if (v == null) return
            later.put("camera", v) { e ->
                e.putFloat("camLat", v.first.toFloat()).putFloat("camLon", v.second.toFloat()).putFloat("camZoom", v.third.toFloat())
            }
        }

    var settings: AppSettings
        get() = StoredSettings.read(store)
        set(v) = StoredSettings.write(store, v)

    var planWaypoints: List<GeoPoint>
        get() = TourJson.jsonToWaypoints(store.getString("plan", null)).map { GeoPoint(it.lat, it.lon) }
        set(v) = store.edit().putString("plan", TourJson.waypointsToJson(v.map { GpxWaypoint(it.lat, it.lon, null) })).apply()

    /**
     * What the plan was last saved or loaded as (name, tour id, points): the plan counts as unsaved when its
     * points differ (RouteRules.isUnsaved). Null name = never saved / loaded.
     */
    var planSavedName: String?
        get() = store.getString("planSavedName", null)
        set(v) = store.edit().putString("planSavedName", v).apply()
    var planSavedId: Long
        get() = store.getLong("planSavedId", -1)
        set(v) = store.edit().putLong("planSavedId", v).apply()
    var planSavedPoints: List<GeoPoint>?
        get() = store.getString("planSavedPoints", null)?.let { s -> TourJson.jsonToWaypoints(s).map { GeoPoint(it.lat, it.lon) } }
        set(v) = store.edit().putString("planSavedPoints", v?.let { l -> TourJson.waypointsToJson(l.map { GpxWaypoint(it.lat, it.lon, null) }) }).apply()

    /** The detour points the plan's saved route had ([PlanStore.savedAnchorsJson]: "" = none, null = never written). */
    var planSavedAnchors: String?
        get() = store.getString("planSavedAnchors", null)
        set(v) = store.edit().putString("planSavedAnchors", v).apply()

    /** The profile the plan's saved route had ([PlanStore.savedProfile]); null = none written. */
    var planSavedProfile: String?
        get() = store.getString("planSavedProfile", null)
        set(v) = store.edit().putString("planSavedProfile", v).apply()
    /** The plan was emptied since it was saved / loaded: no longer that route (PlanStore.linkCut). */
    var planLinkCut: Boolean
        get() = store.getBoolean("planLinkCut", false)
        set(v) = store.edit().putBoolean("planLinkCut", v).apply()

    /** The open plan's hidden via points with their profile ([AnchorsJson.writeSet]); null = none. */
    var planAnchors: String?
        get() = store.getString("planAnchors", null)
        set(v) = store.edit().putString("planAnchors", v).apply()

    /**
     * Multi-day tours (stage 4, ui/MultiDayFlow): the open tour's days and night marks (JSON); null = a normal plan. Kept
     * like the plan's points, so a restart keeps them.
     */
    var planMultiDay: String?
        get() = store.getString("planMultiDay", null)
        set(v) = store.edit().putString("planMultiDay", v).apply()

    /** The day of a multi-day tour being followed as the plan (JSON, ui/MultiDayFlow); null = none. */
    var planDayFollow: String?
        get() = store.getString("planDayFollow", null)
        set(v) = store.edit().putString("planDayFollow", v).apply()

    /** Map areas of multi-day tours the user said "load" to (cell ids), kept beside every plan's corridor. */
    var multiDayMapCells: Set<String>
        get() = store.getStringSet("multiDayMapCells", null)?.toSet() ?: emptySet()
        set(v) = store.edit().putStringSet("multiDayMapCells", v).apply()

    /** The opened trip's map areas per day (the label top right, TripMaps). */
    var multiDayTripMaps: String?
        get() = store.getString("multiDayTripMaps", null)
        set(v) = store.edit().putString("multiDayTripMaps", v).apply()

    /** The plan's points as the last plan link brought them (snapped by the router); null = none (core feature C15). */
    var planLinkPoints: List<GeoPoint>?
        get() = store.getString("planLinkPoints", null)?.let { s -> TourJson.jsonToWaypoints(s).map { GeoPoint(it.lat, it.lon) } }
        set(v) = store.edit().putString("planLinkPoints", v?.let { l -> TourJson.waypointsToJson(l.map { GpxWaypoint(it.lat, it.lon, null) }) }).apply()

    /** Waypoints placed on a POI: passed exactly, never straightened by the router. */
    var planPinned: Set<GeoPoint>
        get() = TourJson.jsonToWaypoints(store.getString("planPinned", null)).map { GeoPoint(it.lat, it.lon) }.toSet()
        set(v) = store.edit().putString("planPinned", TourJson.waypointsToJson(v.map { GpxWaypoint(it.lat, it.lon, null) })).apply()

    /**
     * Removes the stored pace learned across tours ("paceStore") once – pace is learned per tour only (owner).
     * Returns true when there was one.
     */
    fun dropOldLearnedPace(): Boolean {
        if (!store.contains("paceStore")) return false
        store.edit().remove("paceStore").apply()
        return true
    }

    /**
     * Relief switched off by the app on a slow phone (map/ReliefAuto) – kept apart from the setting itself: "reliefAutoOff"
     * = the app did it once (never twice), "reliefByUser" = the user set Relief by hand in Settings → Map (always wins).
     */
    var reliefAuto: ReliefAuto.State
        get() = ReliefAuto.State(autoOff = store.getBoolean("reliefAutoOff", false),
            byUser = store.getBoolean("reliefByUser", false))
        set(v) = store.edit().putBoolean("reliefAutoOff", v.autoOff).putBoolean("reliefByUser", v.byUser).apply()

    // ---- Phone setup (docs/design/onboarding-phone-check.md) ----
    /** Phone setup: the voice's test sentence was heard (spoken directions start only then). */
    var voiceHeard: Felt
        get() = com.onpath.app.debug.enumOrNull<Felt>(store.getString("voiceHeard", null), "settings")
            ?: Felt.UNKNOWN
        set(v) = store.edit().putString("voiceHeard", v.name).apply()

    /** The speech output for the app language as last found (recording/Speaker). */
    var voiceStatus: VoiceStatus
        get() = com.onpath.app.debug.enumOrNull<VoiceStatus>(store.getString("voiceStatus", null), "settings")
            ?: VoiceStatus.UNKNOWN
        set(v) = store.edit().putString("voiceStatus", v.name).apply()

    /** Which engine lacks the voice and whether Google's is there (the voice step's text), as last found. */
    var voiceFix: VoiceSetup.Fix?
        get() = VoiceSetup.decode(store.getString("voiceFix", null))
        set(v) = store.edit().putString("voiceFix", VoiceSetup.encode(v)).apply()

    /** The last check of the speech engines as one line (diagnostics export: engine, version, voices). */
    var voiceDetail: String
        get() = store.getString("voiceDetail", null) ?: "voice not checked yet"
        set(v) = store.edit().putString("voiceDetail", v).apply()

    /** The user's answer to the vibration test ("Did you feel it?"). */
    var vibrationFelt: Felt
        get() = com.onpath.app.debug.enumOrNull<Felt>(store.getString("vibrationFelt", null), "settings")
            ?: Felt.UNKNOWN
        set(v) = store.edit().putString("vibrationFelt", v.name).apply()

    /** The user went through the steps for their phone brand ("Done"). */
    var brandStepsDone: Boolean
        get() = store.getBoolean("brandStepsDone", false)
        set(v) = store.edit().putBoolean("brandStepsDone", v).apply()

    /**
     * The brand page was answered once („Erledigt“ or „Später“, owner): it never comes before a tour again
     * (PhoneCheck.ONCE_BEFORE_TOUR) – only Settings → Phone setup keeps it.
     */
    var brandAnswered: Boolean
        get() = store.getBoolean("brandAnswered", false)
        set(v) = store.edit().putBoolean("brandAnswered", v).apply()

    /** Notifications were put off once („Später“, owner): never asked before a tour again – Settings keeps it. */
    var notificationsAnswered: Boolean
        get() = store.getBoolean("notificationsAnswered", false)
        set(v) = store.edit().putBoolean("notificationsAnswered", v).apply()

    /** The welcome ("Set up now / Later") was answered – it is shown once. */
    var setupWelcomeSeen: Boolean
        get() = store.getBoolean("setupWelcomeSeen", false)
        set(v) = store.edit().putBoolean("setupWelcomeSeen", v).apply()

    /** How often each system dialog was shown (location, notifications) – after a denial Android may stop showing it. */
    fun asks(what: String): Int = store.getInt("asks_$what", 0)
    fun countAsk(what: String) = store.edit().putInt("asks_$what", asks(what) + 1).apply()

    /** Recommended checks put off with "Later" before a tour: id → when (ms). */
    fun snoozed(now: Long): Set<CheckId> = CheckId.entries.filter {
        now - store.getLong("snooze_${it.name}", 0L) < PhoneCheck.SNOOZE_MS
    }.toSet()
    fun snooze(id: CheckId, now: Long) = store.edit().putLong("snooze_${id.name}", now).apply()

    /** What was fine when OnPath was last open, and when (for "your phone removed …"). */
    var lastSeen: LastSeen?
        get() {
            (later.peek("lastSeen") as? LastSeen)?.let { return it }
            val at = store.getLong("lastSeenAt", 0L).takeIf { it > 0 } ?: return null
            val ok = store.getString("lastSeenOk", "").orEmpty().split(',').filter { it.isNotEmpty() }.mapNotNull { n ->
                com.onpath.app.debug.enumOrNull<CheckId>(n, "settings") }.toSet()
            return LastSeen(ok, at)
        }
        // written in Activity.onStop – through [later], so onStop never waits for the disk
        set(v) { if (v != null) later.put("lastSeen", v) { e -> e.putLong("lastSeenAt", v.atMs).putString("lastSeenOk", v.ok.joinToString(",") { it.name }) } }

    /** Developer tools unlocked by 7 taps on the version in Settings → About (owner); stays. */
    var devToolsUnlocked: Boolean
        get() = store.getBoolean("devToolsUnlocked", false)
        set(v) = store.edit().putBoolean("devToolsUnlocked", v).apply()

    /**
     * Developer tools → „Tourvorschläge“ (docs/design/tour-suggestions.md stage 4): on by default
     * (owner: on for everyone with the card row); the switch stays as an off-switch.
     */
    var suggestTest: Boolean
        get() = store.getBoolean("suggestTest", true)
        set(v) = store.edit().putBoolean("suggestTest", v).apply()

    /**
     * Developer tools → „Day table: all columns in one row“ (night answers 27./28.11.): the multi-day day table with km · Σ km ·
     * ↑ m · time in one row as in the planner; off (default) = Σ km grey under the day's km (ui/DayTableLayout).
     */
    var dayTableOneRow: Boolean
        get() = store.getBoolean("dayTableOneRow", false)
        set(v) = store.edit().putBoolean("dayTableOneRow", v).apply()

    /** Developer tools → „Wait box: longer sentence“ (night answer): which sentence the map wait box says; the owner chooses. */
    var waitWhyLong: Boolean
        get() = store.getBoolean("waitWhyLong", false)
        set(v) = store.edit().putBoolean("waitWhyLong", v).apply()

    /**
     * Developer tools → „Interne Updates“ (captain): the updater also offers test builds (`test-…` pre-releases,
     * update/UpdateChoice); off (default) = only the released versions, as before.
     */
    var internalUpdates: Boolean
        get() = store.getBoolean("internalUpdates", false)
        set(v) = store.edit().putBoolean("internalUpdates", v).apply()

    /**
     * Developer tools → „Straßennamen ansagen“ (captain): a turn says the street it goes onto – "rechts in die
     * Laurinstraße" (navigation/StreetNames); on by default (owner), off = no names.
     */
    var announceStreetNames: Boolean
        get() = store.getBoolean("announceStreetNames", true)
        set(v) = store.edit().putBoolean("announceStreetNames", v).apply()

    /**
     * Developer tools → „Kreuzungen ansagen“ (captain): bike "Kreuzung überqueren, dann noch 2 Kilometer
     * weiter", on foot "Geradeaus" at a lone branch (navigation/CrossingCues); on by default (owner), off = none.
     */
    var announceCrossings: Boolean
        get() = store.getBoolean("announceCrossings", true)
        set(v) = store.edit().putBoolean("announceCrossings", v).apply()

    /** Last visit to Settings → Diagnostics (ms): newer serious problems colour its list line red (owner). */
    var diagnosticsSeenMs: Long
        get() = store.getLong("diagnosticsSeenMs", 0L)
        set(v) = store.edit().putLong("diagnosticsSeenMs", v).apply()

    /** Last check for newer routing data after a route (ms since epoch; AppViewModel.checkRoutingData). */
    var routingDataCheckedAt: Long
        get() = store.getLong("routingDataCheckedAt", 0L)
        set(v) = store.edit().putLong("routingDataCheckedAt", v).apply()

    /** The followed line is a shown/imported track, not the plan ("Continue navigation" then does not re-plan). */
    var followIsTrack: Boolean
        get() = store.getBoolean("followIsTrack", false)
        set(v) = store.edit().putBoolean("followIsTrack", v).apply()
}
