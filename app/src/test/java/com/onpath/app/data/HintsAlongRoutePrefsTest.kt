package com.onpath.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Chriss 2026-12-10 („Hinweise entlang der Route“): „Warnen nach“ and „Vibrieren abseits der Route“ are no settings any
 * more – whoever changed them before must not keep a hidden value: the defaults (40 m, vibrate) are read.
 */
class HintsAlongRoutePrefsTest {
    private val dir = File(System.getProperty("java.io.tmpdir"))

    @Test fun oldOffRouteValuesAreNotReadAnyMoreAndStoredSettingsReadAndWriteBackKeyForKey() {
        val store = MapPrefs()
        store.edit().putBoolean("offRouteVibrate", false).putInt("offRouteM", 75).commit()
        val s = Prefs(store, dir).settings
        assertTrue("vibrate off the route: the default", s.offRouteVibrate)
        assertEquals("warn after: the default", 40, s.offRouteM)

        // Class 1 (users' stored settings): every stored key and value is read as before and written back byte for byte
        val current = mutableMapOf<String, Any?>(
            "poiHidden" to hashSetOf("shop"), "poiKnown" to com.onpath.app.poi.PoiKinds.all.map { it.key }.toHashSet(), "poiDefaultsVer" to 3, "contours" to false, "hillshade" to false,
            "offRouteOn" to false, "offRouteVibrate" to true, "autoReplan" to true, "junctionVibration" to "LOCKED",
            "offRouteM" to 40, "planVibrate" to false, "keepScreenOn" to false, "bikeScreen" to "ALWAYS",
            "junctionGuide" to "VIBRATION", "positionOnRoute" to false, "navHoldMs" to 1500, "navHoldVer" to 2, "mapTheme" to "dark",
            "navHeadingUp" to false, "hikePaceLevel" to "EASY", "bikePaceLevel" to "FIT", "mapsWifiOnly" to true, "mapsKeepFresh" to false,
            "markedTrails" to 2)
        val seed = current.toMap()
        val p = Prefs(MapPrefs(current), dir)
        val cs = p.settings
        assertEquals(JunctionVibration.LOCKED, cs.junctionVibration)
        assertEquals(JunctionGuide.VIBRATION, cs.junctionGuide)
        assertEquals(1500, cs.navHoldMs); assertTrue(cs.mapsWifiOnly); assertFalse(cs.mapsKeepFresh); assertTrue("on for everyone after the update", s.mapsKeepFresh); assertEquals(2, cs.markedTrails)
        assertEquals(com.onpath.app.time.Pace.FIT, cs.bikePace)
        p.settings = cs
        assertEquals("written back: the same keys, the same values", seed, current)

        // an old install: junctionVibrate / voiceBike / voiceHike / navLock / hikePace / bikePace are read, then moved on
        val old = mutableMapOf<String, Any?>("junctionVibrate" to false, "voiceBike" to false, "voiceHike" to false,
            "navLock" to false, "hikePace" to "FIT", "bikePace" to "RELAXED", "keepScreenOn" to false)
        val o = Prefs(MapPrefs(old), dir)
        val os = o.settings
        assertEquals(JunctionVibration.OFF, os.junctionVibration)
        assertEquals(JunctionGuide.OFF, os.junctionGuide)
        assertEquals(0, os.navHoldMs)
        assertEquals(com.onpath.app.time.Pace.VERY_FIT, os.hikePace)
        assertEquals(com.onpath.app.time.Pace.RELAXED, os.bikePace)
        assertEquals(BikeScreen.PHONE, os.bikeScreen)
        o.settings = os
        assertEquals("OFF", old["junctionVibration"])
        assertEquals(emptyList<String>(), listOf("junctionVibrate", "navLock", "hikePace", "bikePace").filter { it in old })
        assertEquals("VERY_FIT", old["hikePaceLevel"]); assertEquals("RELAXED", old["bikePaceLevel"])
        assertEquals(0, old["navHoldMs"])

        // the hold time's default went from 1 s to 0,5 s (Chriss 2026-12-26): every install stored the old default with its
        // first changed setting, so a stored 1 s becomes 0,5 s once; every other value stays, and 1 s chosen after that too
        for ((stored, now) in listOf(null to 500, 1_000 to 500, 0 to 0, 500 to 500, 1_500 to 1_500, 2_000 to 2_000)) {
            val before = mutableMapOf<String, Any?>().apply { if (stored != null) put("navHoldMs", stored) }
            assertEquals("stored before the update: $stored", now, Prefs(MapPrefs(before), dir).settings.navHoldMs)
        }
        val held = mutableMapOf<String, Any?>("navHoldMs" to 1_000)
        Prefs(MapPrefs(held), dir).run { settings = settings.copy(contours = false) }
        assertEquals("another setting changed: 0,5 s is stored", 500, held["navHoldMs"])
        Prefs(MapPrefs(held), dir).run { settings = settings.copy(navHoldMs = 1_000) }
        assertEquals("1 s chosen after the update stays", 1_000, Prefs(MapPrefs(held), dir).settings.navHoldMs)
        // not touched by the settings write: they stay for the file's older readers
        assertEquals(false, old["voiceBike"]); assertEquals(false, old["voiceHike"])

        // the single values (plan, tour and recording state, phone check, developer switches ...): the same keys and types,
        // read as before and written back byte for byte
        val pts = TourJson.waypointsToJson(listOf(com.onpath.app.gpx.GpxWaypoint(51.5, 6.9, null), com.onpath.app.gpx.GpxWaypoint(51.6, 7.0, null)))
        val pin = TourJson.waypointsToJson(listOf(com.onpath.app.gpx.GpxWaypoint(51.7, 7.1, null)))
        val fix = com.onpath.app.setup.VoiceSetup.Fix("pkg", "Eng", true, "Def", false, true)
        val values = mutableMapOf<String, Any?>(
            "updateCheck" to 111L, "holdsDone" to 3, "batterySaveMark" to 42L, "crashShownUntil" to 222L,
            "liveName" to "Chriss", "appLanguage" to "de", "routesSort" to "NAME", "zuletztId" to 7L, "zuletztTrimmed" to true,
            "lastIncomingIntent" to "fp", "plan" to pts, "planSavedName" to "Tour", "planSavedId" to 9L, "planSavedPoints" to pts,
            "planSavedAnchors" to "[]", "planSavedProfile" to "trekking", "planLinkCut" to true, "planAnchors" to "anch",
            "planMultiDay" to "md", "planDayFollow" to "df", "multiDayMapCells" to hashSetOf("c1", "c2"), "multiDayTripMaps" to "tm",
            "planLinkPoints" to pts, "planPinned" to pin, "reliefAutoOff" to true, "reliefByUser" to true,
            "voiceHeard" to "YES", "voiceStatus" to "READY", "voiceFix" to com.onpath.app.setup.VoiceSetup.encode(fix),
            "voiceDetail" to "detail", "vibrationFelt" to "NO", "brandStepsDone" to true, "brandAnswered" to true,
            "notificationsAnswered" to true, "setupWelcomeSeen" to true, "asks_location" to 2, "snooze_BRAND" to 1000L,
            "devToolsUnlocked" to true, "suggestTest" to false, "dayTableOneRow" to true, "waitWhyLong" to true,
            "internalUpdates" to true, "announceStreetNames" to false, "announceCrossings" to false,
            "diagnosticsSeenMs" to 333L, "routingDataCheckedAt" to 444L, "followIsTrack" to true)
        val seedValues = values.toMap()
        val v = Prefs(MapPrefs(values), dir)
        assertEquals(111L, v.updateCheckMs); assertEquals(3, v.holdsDone); assertEquals(42L, v.batterySaveMark)
        assertEquals("Chriss", v.liveName); assertEquals(2, v.planWaypoints.size); assertEquals(9L, v.planSavedId)
        assertEquals(setOf("c1", "c2"), v.multiDayMapCells); assertEquals(1, v.planPinned.size)
        assertEquals(com.onpath.app.map.ReliefAuto.State(autoOff = true, byUser = true), v.reliefAuto)
        assertEquals(com.onpath.app.setup.Felt.YES, v.voiceHeard); assertEquals(fix, v.voiceFix)
        assertEquals(2, v.asks("location")); assertTrue(com.onpath.app.setup.CheckId.BRAND in v.snoozed(1500L))
        assertEquals(false, v.suggestTest); assertEquals(false, v.announceCrossings)
        val out = mutableMapOf<String, Any?>()
        val w = Prefs(MapPrefs(out), dir)
        w.updateCheckMs = v.updateCheckMs; w.holdsDone = v.holdsDone; w.batterySaveMark = v.batterySaveMark
        w.crashShownUntil = v.crashShownUntil; w.liveName = v.liveName; w.appLanguage = v.appLanguage; w.routesSort = v.routesSort
        w.zuletztId = v.zuletztId; w.zuletztTrimmed = v.zuletztTrimmed; w.lastIncomingIntent = v.lastIncomingIntent
        w.planWaypoints = v.planWaypoints; w.planSavedName = v.planSavedName; w.planSavedId = v.planSavedId
        w.planSavedPoints = v.planSavedPoints; w.planSavedAnchors = v.planSavedAnchors; w.planSavedProfile = v.planSavedProfile
        w.planLinkCut = v.planLinkCut; w.planAnchors = v.planAnchors; w.planMultiDay = v.planMultiDay
        w.planDayFollow = v.planDayFollow; w.multiDayMapCells = v.multiDayMapCells; w.multiDayTripMaps = v.multiDayTripMaps
        w.planLinkPoints = v.planLinkPoints; w.planPinned = v.planPinned; w.reliefAuto = v.reliefAuto
        w.voiceHeard = v.voiceHeard; w.voiceStatus = v.voiceStatus; w.voiceFix = v.voiceFix; w.voiceDetail = v.voiceDetail
        w.vibrationFelt = v.vibrationFelt; w.brandStepsDone = v.brandStepsDone; w.brandAnswered = v.brandAnswered
        w.notificationsAnswered = v.notificationsAnswered; w.setupWelcomeSeen = v.setupWelcomeSeen
        w.countAsk("location"); w.countAsk("location"); w.snooze(com.onpath.app.setup.CheckId.BRAND, 1000L)
        w.devToolsUnlocked = v.devToolsUnlocked; w.suggestTest = v.suggestTest; w.dayTableOneRow = v.dayTableOneRow
        w.waitWhyLong = v.waitWhyLong; w.internalUpdates = v.internalUpdates; w.announceStreetNames = v.announceStreetNames
        w.announceCrossings = v.announceCrossings; w.diagnosticsSeenMs = v.diagnosticsSeenMs
        w.routingDataCheckedAt = v.routingDataCheckedAt; w.followIsTrack = v.followIsTrack
        assertEquals("written back: the same keys, the same values", seedValues, out)
        // the battery warnings of a tour hold over a restart (R-10): answered = not said again, switched off = not on again; a new tour is fresh
        val said = com.onpath.app.domain.tour.BatteryWarnings.State(com.onpath.app.domain.tour.BatteryWarnings.Stage.LOW, declined = true)
        val battery = mutableMapOf<String, Any?>()
        Prefs(MapPrefs(battery), dir).setBatteryWarnings(7L, said)
        val restarted = Prefs(MapPrefs(battery), dir)
        assertEquals(said, restarted.batteryWarnings(7L)); assertEquals(com.onpath.app.domain.tour.BatteryWarnings.State(), restarted.batteryWarnings(8L))
        fun atEight(tour: Long) = com.onpath.app.domain.tour.BatteryWarnings(restarted.batteryWarnings(tour)).update(8, false, null, 900.0, saving = false, arrived = false)
        assertEquals("the same tour: silent", com.onpath.app.domain.tour.BatteryWarnings.Step(), atEight(7L))
        assertEquals("a new tour: said, and it saves", com.onpath.app.domain.tour.BatteryWarnings.Step(com.onpath.app.domain.tour.BatteryWarnings.Stage.LOW, save = true), atEight(8L))
        // the camera and last seen (written in the background) are read from their keys; the old learned pace is dropped once
        val lazy = mutableMapOf<String, Any?>("camLat" to 51.5f, "camLon" to 6.5f, "camZoom" to 13f, "lastSeenAt" to 99L,
            "lastSeenOk" to "LOCATION,BRAND", "paceStore" to "x")
        val l = Prefs(MapPrefs(lazy), dir)
        assertEquals(Triple(51.5, 6.5, 13.0), l.camera)
        assertEquals(com.onpath.app.setup.LastSeen(setOf(com.onpath.app.setup.CheckId.LOCATION, com.onpath.app.setup.CheckId.BRAND), 99L), l.lastSeen)
        assertTrue(l.dropOldLearnedPace()); assertTrue("paceStore" !in lazy); assertTrue(!l.dropOldLearnedPace())
        // a fresh install: the defaults
        val d = Prefs(MapPrefs(), dir)
        assertEquals(true, d.suggestTest); assertEquals(true, d.announceStreetNames); assertEquals(true, d.announceCrossings)
        assertEquals(-1L, d.zuletztId); assertEquals(-1L, d.planSavedId); assertEquals(null, d.batterySaveMark)
        assertEquals("voice not checked yet", d.voiceDetail); assertEquals(null, d.camera); assertEquals(null, d.lastSeen)
        assertEquals(com.onpath.app.setup.Felt.UNKNOWN, d.voiceHeard)
    }
}
