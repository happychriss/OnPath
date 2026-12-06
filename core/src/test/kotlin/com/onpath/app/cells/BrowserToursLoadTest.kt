package com.onpath.app.cells

import com.onpath.app.cells.BrowserToursLoad.Net
import com.onpath.app.cells.BrowserToursLoad.Offline
import com.onpath.app.cells.BrowserToursLoad.Wait
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Browser tours load their maps by themselves, step 2 (owner + captain 2026-12-06): the queue's rules, pure – Wi-Fi only,
 * a tour of 300 MB or more only on Wi-Fi unless tapped, 2 GB stay free, at most 40 areas a day, and a row's ✓ / ⟳ / ⚠.
 */
class BrowserToursLoadTest {
    private val areas = (0 until 60).map { CellId.at(GeoPoint(46.0 + it * 0.3, 11.0))!! }.distinct()
    private fun some(n: Int) = areas.take(n)
    private val each = TourCorridor.CELL_BYTES
    private val bytes: (List<CellId>) -> Long = { it.size * each }
    private val wifi = Net(wifiOnly = false, unmetered = true)
    private val mobile = Net(wifiOnly = false, unmetered = false)
    private val mobileWifiOnly = Net(wifiOnly = true, unmetered = false)
    private val plenty = 50L * 1024 * 1_048_576

    private fun go(missing: List<CellId>, net: Net, tapped: Boolean = false, free: Long? = plenty, left: Int = 40) =
        BrowserToursLoad.decide(missing, bytes(missing), bytes, tapped, net, free, left)

    @Test fun nothingMissingNothingToDo() = assertEquals(BrowserToursLoad.Go(emptyList(), null), go(emptyList(), mobileWifiOnly))

    @Test fun theSettingWifiOnlyHoldsTheBackgroundLoadOffWifi() {
        assertEquals(BrowserToursLoad.Go(emptyList(), Wait.WIFI_SETTING), go(some(3), mobileWifiOnly))
        assertEquals("on Wi-Fi it loads", some(3), go(some(3), Net(wifiOnly = true, unmetered = true)).load)
        assertEquals("the setting off: mobile data is fine for a small tour", some(3), go(some(3), mobile).load)
    }

    @Test fun aTapLoadsAtOnceOnAnyNetworkTheSettingAllows() {
        assertEquals(some(30), go(some(30), mobile, tapped = true).load)
        assertEquals(some(3), go(some(3), Net(wifiOnly = true, unmetered = true), tapped = true).load)
    }

    /** „nur WLAN“ and no Wi-Fi: a tap cannot load either – nothing is asked for, the row says it waits for Wi-Fi (no ⟳ „0 von 5“). */
    @Test fun underWifiOnlyWithoutWifiATapWaitsForWifiToo() {
        assertEquals(BrowserToursLoad.Go(emptyList(), Wait.WIFI_SETTING), go(some(3), mobileWifiOnly, tapped = true))
        assertEquals(BrowserToursLoad.TourMaps(Offline.MISSING, waitsWifi = true), BrowserToursLoad.stateOf(5, 3, 3, Wait.WIFI_SETTING))
        assertEquals("a big tour on mobile data with the setting off: a tap loads, so the row says „Karten fehlen“",
            BrowserToursLoad.TourMaps(Offline.MISSING), BrowserToursLoad.stateOf(5, 3, 3, Wait.WIFI))
    }

    @Test fun aTourOf300MbOrMoreLoadsByItselfOnlyOnWifi() {
        val big = some((CellTriggers.ASK_BYTES / each + 1).toInt()) // 26 × 12.5 MB > 300 MiB
        val small = some((CellTriggers.ASK_BYTES / each - 1).toInt())
        assertEquals("big, mobile data, setting off", Wait.WIFI, go(big, mobile).wait)
        assertEquals(emptyList<CellId>(), go(big, mobile).load)
        assertEquals("big on Wi-Fi", big, go(big, wifi).load)
        assertEquals("big, tapped: at once on mobile data", big, go(big, mobile, tapped = true).load)
        assertEquals("below 300 MB on mobile data", small, go(small, mobile).load)
    }

    @Test fun twoGigabytesStayFree() {
        val reserve = BrowserToursLoad.RESERVE_BYTES
        assertEquals("exactly 2 GB left after it: loads", some(4), go(some(4), wifi, free = reserve + 4 * each).load)
        assertEquals(BrowserToursLoad.Go(emptyList(), Wait.STORAGE), go(some(4), wifi, free = reserve + 4 * each - 1))
        assertEquals("a tap too", Wait.STORAGE, go(some(4), wifi, tapped = true, free = reserve).wait)
        assertEquals("unknown free space: no check", some(4), go(some(4), wifi, free = null).load)
        assertEquals("the part the day allows is what must fit", some(2), go(some(4), wifi, free = reserve + 2 * each, left = 2).load)
    }

    @Test fun atMostFortyAreasADayTheRestTheNextDay() {
        val g = go(some(50), wifi, left = 40)
        assertEquals(some(40), g.load)
        assertEquals(Wait.DAY, g.wait)
        assertEquals(BrowserToursLoad.Go(emptyList(), Wait.DAY), go(some(5), wifi, left = 0))
        assertEquals("a tap is not held by the day", some(50), go(some(50), wifi, tapped = true, left = 0).load)
    }

    @Test fun theDaysCountIsKeptPerDay() {
        assertEquals(0, BrowserToursLoad.usedOn(null, "2026-12-06"))
        val s = BrowserToursLoad.add(BrowserToursLoad.add(null, "2026-12-06", 25), "2026-12-06", 10)
        assertEquals("2026-12-06|35", s)
        assertEquals(5, BrowserToursLoad.leftToday(s, "2026-12-06"))
        assertEquals("a new day starts at 40", 40, BrowserToursLoad.leftToday(s, "2026-12-07"))
        assertEquals("2026-12-07|3", BrowserToursLoad.add(s, "2026-12-07", 3))
        assertEquals("unreadable = nothing used", 40, BrowserToursLoad.leftToday("rubbish", "2026-12-06"))
        assertEquals(0, BrowserToursLoad.leftToday("2026-12-06|99", "2026-12-06"))
    }

    @Test fun whatANetworkChangeOpens() {
        assertTrue("Wi-Fi came", BrowserToursLoad.opened(mobileWifiOnly, mobileWifiOnly.copy(unmetered = true)))
        assertTrue("the setting went off", BrowserToursLoad.opened(mobileWifiOnly, mobile))
        assertTrue("first look", BrowserToursLoad.opened(null, wifi))
        assertFalse("the same", BrowserToursLoad.opened(mobileWifiOnly, mobileWifiOnly))
        assertFalse("Wi-Fi gone", BrowserToursLoad.opened(wifi, mobile))
    }

    @Test fun aRowsSign() {
        assertNull("no corridor: no sign", BrowserToursLoad.stateOf(0, 0, 0, null))
        assertEquals(Offline.READY, BrowserToursLoad.stateOf(5, 0, 0, null)!!.offline)
        assertEquals(Offline.LOADING, BrowserToursLoad.stateOf(5, 3, 0, null)!!.offline)
        assertEquals(BrowserToursLoad.TourMaps(Offline.MISSING), BrowserToursLoad.stateOf(5, 3, 2, Wait.WIFI))
        assertEquals(BrowserToursLoad.TourMaps(Offline.MISSING, lowStorage = true), BrowserToursLoad.stateOf(5, 3, 3, Wait.STORAGE))
    }
}
