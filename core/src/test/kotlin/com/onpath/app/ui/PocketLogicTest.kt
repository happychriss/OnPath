package com.onpath.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.onpath.app.domain.tour.PocketLogic

/**
 * When the proximity sensor turns the screen off while navigating (owner 2026-10-30): on foot at once, on the bike only
 * after 5 s covered (a hand reaching for the handlebar phone is ignored); 60 s covered = the phone sleeps as usual.
 */
class PocketLogicTest {
    private val on = PocketLogic.Out(lock = false, keepOn = true)
    private val off = PocketLogic.Out(lock = true, keepOn = true) // the lock held: covered = screen off
    private val asleep = PocketLogic.Out(lock = false, keepOn = false)

    // ---- on foot: unchanged ----

    @Test fun hikeHoldsTheLockAllTheTime() {
        val p = PocketLogic(armMs = 0)
        assertEquals(off, p.at(0))
        assertEquals(off, p.sensor(true, 1_000)) // covered: the system turns the screen off at once
        assertEquals(off, p.sensor(false, 2_000)) // uncovered: on again (the lock stays)
        assertNull(p.nextChangeInMs(2_000))
    }

    @Test fun hikeSleepsAfterAMinuteInThePocket() {
        val p = PocketLogic(armMs = 0)
        p.sensor(true, 10_000)
        assertEquals(60_000L, p.nextChangeInMs(10_000))
        assertEquals(off, p.at(69_999))
        assertEquals(asleep, p.at(70_000))
        assertNull("nothing more to time", p.nextChangeInMs(70_000))
        // taken out: keep-on and the lock again
        assertEquals(off, p.sensor(false, 200_000))
    }

    // ---- on the bike ----

    @Test fun bikeIgnoresAHandOnTheScreen() {
        val p = PocketLogic(PocketLogic.BIKE_ARM_MS)
        assertEquals(on, p.at(0))
        assertEquals(on, p.sensor(true, 1_000)) // a hand over the sensor
        assertEquals(4_000L, p.nextChangeInMs(2_000))
        assertEquals(on, p.at(5_999))
        assertEquals(on, p.sensor(false, 5_999)) // gone after 4.999 s: nothing happened
        assertNull(p.nextChangeInMs(6_000))
        // short covers one after the other do not add up
        p.sensor(true, 7_000); p.sensor(false, 10_000); p.sensor(true, 10_500)
        assertEquals(on, p.at(14_000))
    }

    @Test fun bikeInAPocketAfterFiveSeconds() {
        val p = PocketLogic(PocketLogic.BIKE_ARM_MS)
        p.sensor(true, 1_000)
        assertEquals(off, p.at(6_000)) // covered 5 s: screen off
        assertEquals(55_000L, p.nextChangeInMs(6_000))
        // out of the pocket: screen on, the sensor no longer counts at once
        assertEquals(on, p.sensor(false, 20_000))
        assertEquals(on, p.sensor(true, 21_000))
        assertEquals(off, p.at(26_000))
    }

    @Test fun bikeSleepsAfterAMinuteInThePocket() {
        val p = PocketLogic(PocketLogic.BIKE_ARM_MS)
        p.sensor(true, 0)
        assertEquals(off, p.at(59_999))
        assertEquals(asleep, p.at(60_000))
        // taken out: keep-on again, sensor waits for the next long cover
        assertEquals(on, p.sensor(false, 90_000))
    }

    @Test fun repeatedReportsKeepTheStartOfTheCover() {
        val p = PocketLogic(PocketLogic.BIKE_ARM_MS)
        p.sensor(true, 0); p.sensor(true, 3_000); p.sensor(true, 4_000)
        assertEquals(off, p.at(5_000))
    }

    // ---- in the pocket = the screen is off by the sensor (owner 2026-11-07 10:45: the unlock window shuts on it) ----

    @Test fun onFootCoveredIsInThePocketAtOnceUncoveredIsNot() {
        val p = PocketLogic(0)
        org.junit.Assert.assertFalse(p.inPocket(0))
        p.sensor(true, 1_000)
        org.junit.Assert.assertTrue("Pause pressed, then into the pocket: in the pocket at once", p.inPocket(1_000))
        p.sensor(false, 4_000)
        org.junit.Assert.assertFalse("taken out again", p.inPocket(4_000))
    }

    @Test fun onTheBikeAHandReachingIsNotThePocketFiveSecondsCoveredIs() {
        val p = PocketLogic(PocketLogic.BIKE_ARM_MS)
        p.sensor(true, 0)
        org.junit.Assert.assertFalse("a hand reaching for the handlebar phone", p.inPocket(2_000))
        org.junit.Assert.assertTrue("5 s covered: pocket / bag", p.inPocket(5_000))
    }

    /**
     * Chriss 2026-11-29 20:20 (C), measured on the Pixel 8 that evening: seven hands covered the sensor for 0.1–0.8 s each – on foot
     * 2 s count, like a phone put into the pocket.
     */
    @Test fun onFootAHandNearTheSensorIsNotThePocketTwoSecondsAre() {
        assertEquals(2_000L, PocketLogic.HIKE_ARM_MS)
        val p = PocketLogic(PocketLogic.HIKE_ARM_MS)
        assertEquals("uncovered in the hand: no lock", on, p.at(0))
        var t = 10_000L
        for (hand in listOf(430L, 420L, 780L, 680L, 130L, 430L, 220L)) {
            assertEquals(on, p.sensor(true, t)); assertEquals(on, p.at(t + hand)); assertEquals(on, p.sensor(false, t + hand))
            t += 1_000 + hand
        }
        // into the pocket
        assertEquals(on, p.sensor(true, t)); assertEquals(2_000L, p.nextChangeInMs(t))
        assertEquals(on, p.at(t + 1_999)); assertEquals(off, p.at(t + 2_000))
        org.junit.Assert.assertTrue(p.inPocket(t + 2_000))
        assertEquals("asleep after a minute", asleep, p.at(t + 60_000))
        assertEquals("taken out", on, p.sensor(false, t + 70_000))
    }

    /** C: the guard is for Navigate's map only – a page of OnPath over it (Standort teilen, Einstellungen, Meine Touren, Einrichtung) has none. */
    @Test fun aPageOverNavigateHasNoGuard() {
        assertFalse(PocketLogic.guards(on = true, resumed = true, page = true))
        assertFalse(PocketLogic.guards(on = true, resumed = false, page = true))
        assertTrue("in the pocket already: it stays", PocketLogic.guards(on = true, resumed = true, inPocket = true, page = true))
        assertTrue(PocketLogic.guards(on = true, resumed = true, page = false))
    }

    /**
     * Owner's Pixel 2026-11-28 (a tour running, the phone in the hand, „Link teilen“): the screen went black – the share sheet
     * is another activity in front, OnPath stays started, and the proximity lock (on foot held at once) turned the screen off
     * at a finger near the sensor. The pocket guard holds only while OnPath itself is in front (resumed); in the pocket with
     * OnPath in front it guards as before.
     */
    @Test fun thePocketGuardHoldsOnlyWhileOnPathIsInFront() {
        assertFalse("the share sheet / another app in front: no lock", com.onpath.app.domain.tour.PocketLogic.guards(on = true, resumed = false))
        assertTrue("OnPath in front while navigating: the guard as before", com.onpath.app.domain.tour.PocketLogic.guards(on = true, resumed = true))
        assertFalse("not navigating: none", com.onpath.app.domain.tour.PocketLogic.guards(on = false, resumed = true))
        assertTrue("already in the pocket (screen off by the sensor): it stays, so taking the phone out turns it on",
            com.onpath.app.domain.tour.PocketLogic.guards(on = true, resumed = false, inPocket = true))
    }
}
