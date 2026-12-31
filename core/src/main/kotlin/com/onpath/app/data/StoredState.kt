package com.onpath.app.data

import com.onpath.app.debug.Problems
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.map.ReliefAuto
import com.onpath.app.routing.GeoPoint
import com.onpath.app.setup.CheckId
import com.onpath.app.setup.Felt
import com.onpath.app.setup.LastSeen
import com.onpath.app.setup.PhoneCheck
import com.onpath.app.setup.VoiceSetup
import com.onpath.app.setup.VoiceStatus

/**
 * The stored names of the single values (plan, tour and recording state, phone check, developer switches ...) – users'
 * stored values: a name never changes. The settings' names are [SettingKeys].
 */
object StateKeys {
    const val UPDATE_CHECK = "updateCheck"
    const val HOLDS_DONE = "holdsDone"
    const val BATTERY_SAVE_MARK = "batterySaveMark"
    const val BATTERY_WARNINGS = "batteryWarnings"
    const val CRASH_SHOWN_UNTIL = "crashShownUntil"
    const val LIVE_NAME = "liveName"
    const val APP_LANGUAGE = "appLanguage"
    const val ROUTES_SORT = "routesSort"
    const val ZULETZT_ID = "zuletztId"
    const val ZULETZT_TRIMMED = "zuletztTrimmed"
    const val LAST_INCOMING_INTENT = "lastIncomingIntent"
    const val CAM_LAT = "camLat"
    const val CAM_LON = "camLon"
    const val CAM_ZOOM = "camZoom"
    const val PLAN = "plan"
    const val PLAN_SAVED_NAME = "planSavedName"
    const val PLAN_SAVED_ID = "planSavedId"
    const val PLAN_SAVED_POINTS = "planSavedPoints"
    const val PLAN_SAVED_ANCHORS = "planSavedAnchors"
    const val PLAN_SAVED_PROFILE = "planSavedProfile"
    const val PLAN_LINK_CUT = "planLinkCut"
    const val PLAN_ANCHORS = "planAnchors"
    const val PLAN_MULTI_DAY = "planMultiDay"
    const val PLAN_DAY_FOLLOW = "planDayFollow"
    const val MULTI_DAY_MAP_CELLS = "multiDayMapCells"
    const val MULTI_DAY_TRIP_MAPS = "multiDayTripMaps"
    const val PLAN_LINK_POINTS = "planLinkPoints"
    const val PLAN_PINNED = "planPinned"
    const val PACE_STORE = "paceStore"
    const val RELIEF_AUTO_OFF = "reliefAutoOff"
    const val RELIEF_BY_USER = "reliefByUser"
    const val VOICE_HEARD = "voiceHeard"
    const val VOICE_STATUS = "voiceStatus"
    const val VOICE_FIX = "voiceFix"
    const val VOICE_DETAIL = "voiceDetail"
    const val VIBRATION_FELT = "vibrationFelt"
    const val WELCOME_PAGE_SEEN = "welcomePageSeen"
    const val BRAND_STEPS_DONE = "brandStepsDone"
    const val BRAND_ANSWERED = "brandAnswered"
    const val NOTIFICATIONS_ANSWERED = "notificationsAnswered"
    const val SETUP_WELCOME_SEEN = "setupWelcomeSeen"
    const val FIRST_MAP_WHY_SEEN = "firstMapWhySeen"
    const val FIRST_MAP_STOPPED = "firstMapStopped"
    const val LAST_SEEN_AT = "lastSeenAt"
    const val LAST_SEEN_OK = "lastSeenOk"
    const val DEV_TOOLS_UNLOCKED = "devToolsUnlocked"
    const val SUGGEST_TEST = "suggestTest"
    const val DAY_TABLE_ONE_ROW = "dayTableOneRow"
    const val WAIT_WHY_LONG = "waitWhyLong"
    const val INTERNAL_UPDATES = "internalUpdates"
    const val ANNOUNCE_STREET_NAMES = "announceStreetNames"
    const val ANNOUNCE_CROSSINGS = "announceCrossings"
    const val DIAGNOSTICS_SEEN_MS = "diagnosticsSeenMs"
    const val ROUTING_DATA_CHECKED_AT = "routingDataCheckedAt"
    const val FOLLOW_IS_TRACK = "followIsTrack"

    /** How often the system dialog [what] was shown. */
    fun asks(what: String) = "asks_$what"

    /** When the recommended check [id] was put off with "Later". */
    fun snooze(id: CheckId) = "snooze_${id.name}"
}

/** Reads and writes the single stored values in a [KeyValueStore]; no Android in it. The lagging writes stay with the app's `LazyPrefs`. */
object StoredState {
    private fun points(json: String?): List<GeoPoint> = TourJson.jsonToWaypoints(json).map { GeoPoint(it.lat, it.lon) }
    private fun json(l: List<GeoPoint>): String = TourJson.waypointsToJson(l.map { GpxWaypoint(it.lat, it.lon, null) })
    private fun KeyValueStore.putStr(key: String, v: String?) = edit().putString(key, v).apply()
    private fun KeyValueStore.putBool(key: String, v: Boolean) = edit().putBoolean(key, v).apply()
    private fun KeyValueStore.putLng(key: String, v: Long) = edit().putLong(key, v).apply()

    fun updateCheckMs(s: KeyValueStore): Long = s.getLong(StateKeys.UPDATE_CHECK, 0)
    fun setUpdateCheckMs(s: KeyValueStore, v: Long) = s.putLng(StateKeys.UPDATE_CHECK, v)

    fun holdsDone(s: KeyValueStore): Int = try { s.getInt(StateKeys.HOLDS_DONE, 0) } catch (e: ClassCastException) {
        Problems.warn("settings", "Setting holdsDone unreadable, counted from 0", e); 0
    }
    fun setHoldsDone(s: KeyValueStore, v: Int) = s.edit().putInt(StateKeys.HOLDS_DONE, v).apply()

    fun batterySaveMark(s: KeyValueStore): Long? =
        try { s.getLong(StateKeys.BATTERY_SAVE_MARK, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE } } catch (e: ClassCastException) {
            Problems.warn("settings", "Setting batterySaveMark unreadable, off", e); null
        }
    fun setBatterySaveMark(s: KeyValueStore, v: Long?) =
        s.edit().apply { if (v == null) remove(StateKeys.BATTERY_SAVE_MARK) else putLong(StateKeys.BATTERY_SAVE_MARK, v) }.apply()

    /** The battery warnings of a tour (`BatteryWarnings.State.encode`). */
    fun batteryWarnings(s: KeyValueStore): String? = try { s.getString(StateKeys.BATTERY_WARNINGS, null) } catch (e: ClassCastException) {
        Problems.warn("settings", "Setting batteryWarnings unreadable, none", e); null
    }
    fun setBatteryWarnings(s: KeyValueStore, v: String) = s.edit().putString(StateKeys.BATTERY_WARNINGS, v).apply()

    fun crashShownUntil(s: KeyValueStore): Long = s.getLong(StateKeys.CRASH_SHOWN_UNTIL, 0)
    fun setCrashShownUntil(s: KeyValueStore, v: Long) = s.putLng(StateKeys.CRASH_SHOWN_UNTIL, v)

    fun liveName(s: KeyValueStore): String? = try { s.getString(StateKeys.LIVE_NAME, null) } catch (e: Exception) {
        Problems.warn("settings", "Setting liveName unreadable, asked again", e); null
    }
    fun setLiveName(s: KeyValueStore, v: String?) = s.putStr(StateKeys.LIVE_NAME, v)

    fun appLanguage(s: KeyValueStore): String? = s.getString(StateKeys.APP_LANGUAGE, null)
    fun setAppLanguage(s: KeyValueStore, v: String?) = s.putStr(StateKeys.APP_LANGUAGE, v)

    fun routesSort(s: KeyValueStore): String? = try { s.getString(StateKeys.ROUTES_SORT, null) } catch (e: Exception) {
        Problems.warn("settings", "Setting routesSort unreadable, newest first", e); null
    }
    fun setRoutesSort(s: KeyValueStore, v: String?) = s.putStr(StateKeys.ROUTES_SORT, v)

    fun zuletztId(s: KeyValueStore): Long = s.getLong(StateKeys.ZULETZT_ID, -1L)
    fun setZuletztId(s: KeyValueStore, v: Long) = s.putLng(StateKeys.ZULETZT_ID, v)

    fun zuletztTrimmed(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.ZULETZT_TRIMMED, false)
    fun setZuletztTrimmed(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.ZULETZT_TRIMMED, v)

    fun lastIncomingIntent(s: KeyValueStore): String? = s.getString(StateKeys.LAST_INCOMING_INTENT, null)
    fun setLastIncomingIntent(s: KeyValueStore, v: String?) = s.putStr(StateKeys.LAST_INCOMING_INTENT, v)

    /** The stored camera (lat, lon, zoom); null = none. The app's background writer puts the three floats. */
    fun camera(s: KeyValueStore): Triple<Double, Double, Double>? =
        if (!s.contains(StateKeys.CAM_LAT)) null else Triple(
            s.getFloat(StateKeys.CAM_LAT, 0f).toDouble(), s.getFloat(StateKeys.CAM_LON, 0f).toDouble(), s.getFloat(StateKeys.CAM_ZOOM, 12f).toDouble())

    fun planWaypoints(s: KeyValueStore): List<GeoPoint> = points(s.getString(StateKeys.PLAN, null))
    fun setPlanWaypoints(s: KeyValueStore, v: List<GeoPoint>) = s.putStr(StateKeys.PLAN, json(v))

    fun planSavedName(s: KeyValueStore): String? = s.getString(StateKeys.PLAN_SAVED_NAME, null)
    fun setPlanSavedName(s: KeyValueStore, v: String?) = s.putStr(StateKeys.PLAN_SAVED_NAME, v)
    fun planSavedId(s: KeyValueStore): Long = s.getLong(StateKeys.PLAN_SAVED_ID, -1)
    fun setPlanSavedId(s: KeyValueStore, v: Long) = s.putLng(StateKeys.PLAN_SAVED_ID, v)
    fun planSavedPoints(s: KeyValueStore): List<GeoPoint>? = s.getString(StateKeys.PLAN_SAVED_POINTS, null)?.let { points(it) }
    fun setPlanSavedPoints(s: KeyValueStore, v: List<GeoPoint>?) = s.putStr(StateKeys.PLAN_SAVED_POINTS, v?.let { json(it) })
    fun planSavedAnchors(s: KeyValueStore): String? = s.getString(StateKeys.PLAN_SAVED_ANCHORS, null)
    fun setPlanSavedAnchors(s: KeyValueStore, v: String?) = s.putStr(StateKeys.PLAN_SAVED_ANCHORS, v)
    fun planSavedProfile(s: KeyValueStore): String? = s.getString(StateKeys.PLAN_SAVED_PROFILE, null)
    fun setPlanSavedProfile(s: KeyValueStore, v: String?) = s.putStr(StateKeys.PLAN_SAVED_PROFILE, v)
    fun planLinkCut(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.PLAN_LINK_CUT, false)
    fun setPlanLinkCut(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.PLAN_LINK_CUT, v)
    fun planAnchors(s: KeyValueStore): String? = s.getString(StateKeys.PLAN_ANCHORS, null)
    fun setPlanAnchors(s: KeyValueStore, v: String?) = s.putStr(StateKeys.PLAN_ANCHORS, v)
    fun planMultiDay(s: KeyValueStore): String? = s.getString(StateKeys.PLAN_MULTI_DAY, null)
    fun setPlanMultiDay(s: KeyValueStore, v: String?) = s.putStr(StateKeys.PLAN_MULTI_DAY, v)
    fun planDayFollow(s: KeyValueStore): String? = s.getString(StateKeys.PLAN_DAY_FOLLOW, null)
    fun setPlanDayFollow(s: KeyValueStore, v: String?) = s.putStr(StateKeys.PLAN_DAY_FOLLOW, v)

    fun multiDayMapCells(s: KeyValueStore): Set<String> = s.getStringSet(StateKeys.MULTI_DAY_MAP_CELLS, null)?.toSet() ?: emptySet()
    fun setMultiDayMapCells(s: KeyValueStore, v: Set<String>) = s.edit().putStringSet(StateKeys.MULTI_DAY_MAP_CELLS, v).apply()
    fun multiDayTripMaps(s: KeyValueStore): String? = s.getString(StateKeys.MULTI_DAY_TRIP_MAPS, null)
    fun setMultiDayTripMaps(s: KeyValueStore, v: String?) = s.putStr(StateKeys.MULTI_DAY_TRIP_MAPS, v)

    fun planLinkPoints(s: KeyValueStore): List<GeoPoint>? = s.getString(StateKeys.PLAN_LINK_POINTS, null)?.let { points(it) }
    fun setPlanLinkPoints(s: KeyValueStore, v: List<GeoPoint>?) = s.putStr(StateKeys.PLAN_LINK_POINTS, v?.let { json(it) })
    fun planPinned(s: KeyValueStore): Set<GeoPoint> = points(s.getString(StateKeys.PLAN_PINNED, null)).toSet()
    fun setPlanPinned(s: KeyValueStore, v: Set<GeoPoint>) = s.putStr(StateKeys.PLAN_PINNED, json(v.toList()))

    /** Removes the stored pace learned across tours once; true when there was one. */
    fun dropOldLearnedPace(s: KeyValueStore): Boolean {
        if (!s.contains(StateKeys.PACE_STORE)) return false
        s.edit().remove(StateKeys.PACE_STORE).apply()
        return true
    }

    fun reliefAuto(s: KeyValueStore): ReliefAuto.State = ReliefAuto.State(autoOff = s.getBoolean(StateKeys.RELIEF_AUTO_OFF, false),
        byUser = s.getBoolean(StateKeys.RELIEF_BY_USER, false))
    fun setReliefAuto(s: KeyValueStore, v: ReliefAuto.State) =
        s.edit().putBoolean(StateKeys.RELIEF_AUTO_OFF, v.autoOff).putBoolean(StateKeys.RELIEF_BY_USER, v.byUser).apply()

    fun voiceHeard(s: KeyValueStore): Felt = com.onpath.app.debug.enumOrNull<Felt>(s.getString(StateKeys.VOICE_HEARD, null), "settings") ?: Felt.UNKNOWN
    fun setVoiceHeard(s: KeyValueStore, v: Felt) = s.putStr(StateKeys.VOICE_HEARD, v.name)
    fun voiceStatus(s: KeyValueStore): VoiceStatus =
        com.onpath.app.debug.enumOrNull<VoiceStatus>(s.getString(StateKeys.VOICE_STATUS, null), "settings") ?: VoiceStatus.UNKNOWN
    fun setVoiceStatus(s: KeyValueStore, v: VoiceStatus) = s.putStr(StateKeys.VOICE_STATUS, v.name)
    fun voiceFix(s: KeyValueStore): VoiceSetup.Fix? = VoiceSetup.decode(s.getString(StateKeys.VOICE_FIX, null))
    fun setVoiceFix(s: KeyValueStore, v: VoiceSetup.Fix?) = s.putStr(StateKeys.VOICE_FIX, VoiceSetup.encode(v))
    fun voiceDetail(s: KeyValueStore): String = s.getString(StateKeys.VOICE_DETAIL, null) ?: "voice not checked yet"
    fun setVoiceDetail(s: KeyValueStore, v: String) = s.putStr(StateKeys.VOICE_DETAIL, v)
    fun vibrationFelt(s: KeyValueStore): Felt = com.onpath.app.debug.enumOrNull<Felt>(s.getString(StateKeys.VIBRATION_FELT, null), "settings") ?: Felt.UNKNOWN
    fun setVibrationFelt(s: KeyValueStore, v: Felt) = s.putStr(StateKeys.VIBRATION_FELT, v.name)

    fun welcomePageSeen(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.WELCOME_PAGE_SEEN, false)
    fun setWelcomePageSeen(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.WELCOME_PAGE_SEEN, v)

    fun brandStepsDone(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.BRAND_STEPS_DONE, false)
    fun setBrandStepsDone(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.BRAND_STEPS_DONE, v)
    fun brandAnswered(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.BRAND_ANSWERED, false)
    fun setBrandAnswered(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.BRAND_ANSWERED, v)
    fun notificationsAnswered(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.NOTIFICATIONS_ANSWERED, false)
    fun setNotificationsAnswered(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.NOTIFICATIONS_ANSWERED, v)
    fun setupWelcomeSeen(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.SETUP_WELCOME_SEEN, false)
    fun setSetupWelcomeSeen(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.SETUP_WELCOME_SEEN, v)
    fun firstMapWhySeen(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.FIRST_MAP_WHY_SEEN, false)
    fun setFirstMapWhySeen(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.FIRST_MAP_WHY_SEEN, v)
    fun firstMapStopped(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.FIRST_MAP_STOPPED, false)
    fun setFirstMapStopped(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.FIRST_MAP_STOPPED, v)

    fun asks(s: KeyValueStore, what: String): Int = s.getInt(StateKeys.asks(what), 0)
    fun countAsk(s: KeyValueStore, what: String) = s.edit().putInt(StateKeys.asks(what), asks(s, what) + 1).apply()

    fun snoozed(s: KeyValueStore, now: Long): Set<CheckId> = CheckId.entries.filter {
        now - s.getLong(StateKeys.snooze(it), 0L) < PhoneCheck.SNOOZE_MS
    }.toSet()
    fun snooze(s: KeyValueStore, id: CheckId, now: Long) = s.putLng(StateKeys.snooze(id), now)

    /** What was stored of the last seen checks; null = none. The app's background writer puts it. */
    fun lastSeen(s: KeyValueStore): LastSeen? {
        val at = s.getLong(StateKeys.LAST_SEEN_AT, 0L).takeIf { it > 0 } ?: return null
        val ok = s.getString(StateKeys.LAST_SEEN_OK, "").orEmpty().split(',').filter { it.isNotEmpty() }.mapNotNull { n ->
            com.onpath.app.debug.enumOrNull<CheckId>(n, "settings") }.toSet()
        return LastSeen(ok, at)
    }

    fun devToolsUnlocked(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.DEV_TOOLS_UNLOCKED, false)
    fun setDevToolsUnlocked(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.DEV_TOOLS_UNLOCKED, v)
    fun suggestTest(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.SUGGEST_TEST, true)
    fun setSuggestTest(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.SUGGEST_TEST, v)
    fun dayTableOneRow(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.DAY_TABLE_ONE_ROW, false)
    fun setDayTableOneRow(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.DAY_TABLE_ONE_ROW, v)
    fun waitWhyLong(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.WAIT_WHY_LONG, false)
    fun setWaitWhyLong(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.WAIT_WHY_LONG, v)
    fun internalUpdates(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.INTERNAL_UPDATES, false)
    fun setInternalUpdates(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.INTERNAL_UPDATES, v)
    fun announceStreetNames(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.ANNOUNCE_STREET_NAMES, true)
    fun setAnnounceStreetNames(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.ANNOUNCE_STREET_NAMES, v)
    fun announceCrossings(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.ANNOUNCE_CROSSINGS, true)
    fun setAnnounceCrossings(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.ANNOUNCE_CROSSINGS, v)
    fun diagnosticsSeenMs(s: KeyValueStore): Long = s.getLong(StateKeys.DIAGNOSTICS_SEEN_MS, 0L)
    fun setDiagnosticsSeenMs(s: KeyValueStore, v: Long) = s.putLng(StateKeys.DIAGNOSTICS_SEEN_MS, v)
    fun routingDataCheckedAt(s: KeyValueStore): Long = s.getLong(StateKeys.ROUTING_DATA_CHECKED_AT, 0L)
    fun setRoutingDataCheckedAt(s: KeyValueStore, v: Long) = s.putLng(StateKeys.ROUTING_DATA_CHECKED_AT, v)
    fun followIsTrack(s: KeyValueStore): Boolean = s.getBoolean(StateKeys.FOLLOW_IS_TRACK, false)
    fun setFollowIsTrack(s: KeyValueStore, v: Boolean) = s.putBool(StateKeys.FOLLOW_IS_TRACK, v)
}
