package com.onpath.app.data

import com.onpath.app.cells.CellId
import com.onpath.app.cells.NetworkStatus
import com.onpath.app.routing.Activity
import com.onpath.app.routing.BRouterEngine
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Rd5Parts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * CORE FEATURE "routing data on a fresh install": a fresh phone downloads routing data by itself and never shows a
 * file path. Which tiles a place needs, the plain notice, and the
 * loader: loads missing tiles by itself, respects "Maps only on Wi-Fi", waits offline, keeps partial files, and tells
 * the app when a tile arrived (the plan is then computed again).
 */
class RoutingDataAutoTest {

    // ---------------------------------------------------------------- which 1° parts

    @Test fun aPointNeedsOnePartAlsoWestAndSouth() {
        assertEquals(listOf("E10_N45.rd5:E11_N46"), RoutingTiles.forPoints(listOf(GeoPoint(46.67, 11.16))))
        assertEquals(listOf("W5_S35.rd5:W2_S34"), RoutingTiles.forPoints(listOf(GeoPoint(-33.9, -1.2))))
    }

    @Test fun routeAcrossATileEdgeNeedsPartsOfBoth() {
        // Bozen → Lake Constance area across lon 10 (straight leg, no points in between)
        val t = RoutingTiles.forLine(listOf(GeoPoint(46.5, 11.35), GeoPoint(47.6, 9.5)), 1_000.0)
        assertTrue(t.containsAll(listOf("E10_N45.rd5:E11_N46", "E10_N45.rd5:E10_N47", "E5_N45.rd5:E9_N47")))
        assertTrue(t.none { it.endsWith("E12_N46") || it.endsWith("E9_N45") }) // only along the line
    }

    @Test fun invalidPointsAreSkipped() {
        assertTrue(RoutingTiles.forPoints(listOf(GeoPoint(Double.NaN, 11.0))).isEmpty())
        assertTrue(RoutingTiles.forLine(listOf(GeoPoint(Double.NaN, 11.0)), null as Activity?).isEmpty())
    }

    /**
     * The corridor per activity (owner 2026-11-07, F-OFF-02): a route ~17 km south of the lat 47 part border needs the
     * part beyond it by bike (20 km), not on foot (10 km); an unknown activity gets the bike's corridor (robust first).
     */
    @Test fun corridorPartsFollowTheActivity() {
        val line = listOf(GeoPoint(46.85, 11.45), GeoPoint(46.85, 11.55))
        val north = "E10_N45.rd5:E11_N47"
        assertEquals(listOf("E10_N45.rd5:E11_N46"), RoutingTiles.forLine(line, Activity.HIKE))
        for (a in listOf(Activity.BIKE_TOURING, Activity.BIKE_TREKKING, Activity.EBIKE, Activity.MTB, Activity.EMTB, null))
            assertTrue("$a", north in RoutingTiles.forLine(line, a))
        // the web planner's call without an activity (Rd5Parts.forCorridor's default) gets the largest corridor too
        assertTrue(Rd5Parts.forCorridor(line).any { it.key == north })
    }

    @Test fun cellsNeedThePartsUnderThem() {
        val bozen = CellId.at(46.50, 11.35)!! // 11.25–11.60 E
        assertEquals(listOf("E10_N45.rd5:E11_N46"), RoutingTiles.forCells(listOf(bozen)))
        val meran = CellId.at(46.67, 11.16)!! // 10.90–11.25 E: on the 11°E line
        assertEquals(setOf("E10_N45.rd5:E10_N46", "E10_N45.rd5:E11_N46"), RoutingTiles.forCells(listOf(meran)).toSet())
        // a region on the lon-10 edge needs a part of each file
        val edge = CellId.at(46.5, 10.0)!!
        assertEquals(setOf("E5_N45.rd5:E9_N46", "E10_N45.rd5:E10_N46"), RoutingTiles.forCells(listOf(edge)).toSet())
    }

    /**
     * Field A-019: the map region north of Vellau (46.80–47.04°N, in a route's ~10 km corridor up the slope) reaches
     * over 47°N – its routing parts E10_N47 / E11_N47 are wanted with it, while every planned point lies in E11_N46.
     */
    @Test fun regionNorthOfMeranReachesThe47Parts() {
        val north = CellId(543, 360) // 10.90–11.25 E, 46.80–47.04 N
        assertEquals(setOf("E10_N45.rd5:E10_N46", "E10_N45.rd5:E11_N46", "E10_N45.rd5:E10_N47", "E10_N45.rd5:E11_N47"),
            RoutingTiles.forCells(listOf(north)).toSet())
    }

    @Test fun missingParts() {
        assertEquals(listOf("b"), RoutingTiles.missing(listOf("a", "b")) { it == "a" })
    }

    @Test fun deletingARegionFreesOnlyPartsNoOtherRegionNeeds() {
        val meran = CellId.at(46.67, 11.16)!! // parts 10°E + 11°E 46°N
        val bozen = CellId.at(46.50, 11.35)!! // part 11°E 46°N
        val ulten = CellId.at(46.55, 10.95)!! // parts 10°E + 11°E 46°N
        assertEquals(listOf("E10_N45.rd5:E10_N46"), RoutingTiles.unneeded(listOf(meran), listOf(bozen)))
        assertTrue(RoutingTiles.unneeded(listOf(ulten), listOf(meran)).isEmpty())
        assertEquals(setOf("E10_N45.rd5:E10_N46", "E10_N45.rd5:E11_N46"), RoutingTiles.unneeded(listOf(meran, bozen), emptyList()).toSet())
    }

    @Test fun sharedPartsCountOnceInOfflineMaps() {
        val meran = CellId.at(46.67, 11.16)!!
        val bozen = CellId.at(46.50, 11.35)!!
        val sizes = RoutingTiles.bytesPerCell(listOf(meran, bozen)) { if (it.endsWith("E11_N46")) 9L else 5L }
        assertEquals(mapOf(meran to 14L, bozen to 0L), sizes)
    }

    // ---------------------------------------------------------------- the notice (never a path)

    @Test fun noticeTextsArePlain() {
        for (s in listOf(RoutingDataNotice.LOADING, RoutingDataNotice.NOT_YET)) {
            assertFalse(s, s.contains(".rd5") || s.contains("/") || s.contains("segments"))
        }
        // owner: never "routing data" – it is all "the map for this area"
        assertEquals("Map loading – straight line for now", RoutingDataNotice.text(true))
        assertEquals("Map loads when online – straight line for now", RoutingDataNotice.text(false))
        for (s in listOf(RoutingDataNotice.LOADING, RoutingDataNotice.NOT_YET)) assertFalse(s, s.contains("routing", ignoreCase = true))
        assertFalse("the router's own message names no file", BRouterEngine.NO_DATA.contains(".rd5"))
    }

    @Test fun routerMessageWithAPathBecomesThePlainNotice() {
        val old = "No routing data for this area (missing E10_N45.rd5 in /storage/emulated/0/Android/data/x/segments). " +
            "Shown as a straight dashed line."
        assertEquals(RoutingDataNotice.LOADING, RoutingDataNotice.forRoute(old, missing = false, loading = true))
        assertEquals(RoutingDataNotice.NOT_YET, RoutingDataNotice.forRoute("Leg 1→2: ${BRouterEngine.NO_DATA}", false, false))
        assertEquals(RoutingDataNotice.NOT_YET, RoutingDataNotice.forRoute(null, missing = true, loading = false))
        assertEquals("No route found.", RoutingDataNotice.forRoute("No route found.", missing = false, loading = false))
        assertNull(RoutingDataNotice.forRoute(null, missing = false, loading = false))
    }

    // ---------------------------------------------------------------- the loader

    private class Net(var online: Boolean = true, var wifi: Boolean = false) : NetworkStatus {
        override fun connected() = online
        override fun unmetered() = online && wifi
    }

    private val dir: File = Files.createTempDirectory("seg").toFile()
    private val server = Rd5PartStoreTest.FakeRemote(
        com.onpath.app.routing.Rd5PartsTest.fakeRemoteFile(Files.createTempDirectory("srv").toFile(),
            com.onpath.app.routing.Rd5PartsTest.sizes()).first, "\"v1\"")
    private val store = Rd5PartStore(dir, server)
    private val meran = "E10_N45.rd5:E11_N46"

    private fun loader(net: Net, wifiOnly: Boolean = false, installed: MutableList<String> = mutableListOf(),
                       fail: Boolean = false, calls: MutableList<String> = mutableListOf()) =
        RoutingDataLoader(dir, net, { wifiOnly }, launch = { it() }, onInstalled = { installed += it }, store = store,
            download = { names, d, progress, cancelled ->
                calls += names.joinToString("+")
                if (fail) { server.breakAfter = 10; store.bytesToLoad(names.map { com.onpath.app.routing.Rd5Parts.Part.parse(it)!! }) }
                RoutingDataLoader.fetch(store, names, d, progress, cancelled)
            })

    @Test fun missingTileLoadsByItselfAndTheAppIsTold() {
        val got = mutableListOf<String>()
        val l = loader(Net(), installed = got)
        val miss = l.ensure(RoutingTiles.forPoints(listOf(GeoPoint(46.5, 11.35))))
        assertEquals(listOf(meran), miss)
        assertTrue(File(dir, "E10_N45.rd5").isFile)
        assertEquals(listOf(meran), got) // → the plan is computed again
        assertNull(l.status)
        assertTrue(l.missing(listOf(meran)).isEmpty())
        assertFalse(l.exists("E10_N45.rd5:E10_N46")) // only the part that was needed
        assertTrue(l.exists("E10_N45.rd5")) // a whole-file name: the file is there
    }

    @Test fun presentTileIsNotLoadedAgain() {
        server.file.copyTo(File(dir, "E10_N45.rd5")) // a whole file (old download): every part is there
        val calls = mutableListOf<String>()
        assertTrue(loader(Net(), calls = calls).ensure(listOf(meran, "E10_N45.rd5:E10_N46")).isEmpty())
        assertTrue(calls.isEmpty())
    }

    @Test fun mobileDataLoadsUnlessWifiOnly() {
        val calls = mutableListOf<String>()
        loader(Net(wifi = false), calls = calls).ensure(listOf(meran))
        assertEquals(1, calls.size) // owner: routing data on mobile data too

        store.remove(listOf(com.onpath.app.routing.Rd5Parts.Part.parse(meran)!!))
        val c2 = mutableListOf<String>()
        val l = loader(Net(wifi = false), wifiOnly = true, calls = c2)
        l.ensure(listOf(meran))
        assertTrue(c2.isEmpty())
        assertEquals(RoutingDataLoader.Phase.WIFI, l.status?.phase)
        // the explicit Diagnostics tap loads anyway
        l.ensure(listOf(meran), ignoreWifiOnly = true)
        assertEquals(1, c2.size)
    }

    @Test fun offlineWaitsAndLoadsWhenOnline() {
        val net = Net(online = false)
        val got = mutableListOf<String>()
        val l = loader(net, installed = got)
        l.ensure(listOf(meran))
        assertEquals(RoutingDataLoader.Phase.OFFLINE, l.status?.phase)
        assertFalse(l.loading)
        net.online = true
        l.retry()
        assertEquals(listOf(meran), got)
    }

    /**
     * W1 (Pixel 7, 2026-11-30): online, the part arrived – until the plan was computed again the sheet said „Karte lädt, sobald du
     * online bist“. No part open is no „offline“: the phone's network decides.
     */
    @Test fun theNoticeSaysWhenOnlineOnlyWhileTheLoadReallyWaits() {
        val net = Net()
        val l = loader(net)
        assertTrue("online, nothing asked yet", l.coming)
        l.ensure(listOf(meran))
        assertNull("the part is here, nothing is open any more", l.status)
        assertTrue("online after the load: never „when online“", l.coming)
        net.online = false
        assertFalse("no network", l.coming)
        val off = loader(Net(online = false)).also { it.ensure(listOf("E10_N45.rd5:E10_N46")) }
        assertEquals(RoutingDataLoader.Phase.OFFLINE, off.status?.phase)
        assertFalse("waiting for the network", off.coming)
        val wifi = loader(Net(wifi = false), wifiOnly = true).also { it.ensure(listOf("E10_N45.rd5:E10_N46")) }
        assertEquals(RoutingDataLoader.Phase.WIFI, wifi.status?.phase)
        assertFalse("waiting for Wi-Fi: not loading", wifi.coming)
    }

    @Test fun failureKeepsThePartialFileAndIsNotHammered() {
        val calls = mutableListOf<String>()
        val l = loader(Net(), fail = true, calls = calls)
        l.ensure(listOf(meran))
        assertEquals(RoutingDataLoader.Phase.FAILED, l.status?.phase)
        assertFalse(File(dir, "E10_N45.rd5").exists()) // never a half file in place
        assertEquals(10L, l.status?.doneBytes) // the partial part counts (resume)
        l.retry() // a network change right after: not again
        assertEquals(1, calls.size)
        l.retry(force = true) // "Try again"
        assertEquals(2, calls.size)
        l.retry(now = System.currentTimeMillis() + RoutingDataLoader.RETRY_AFTER_FAIL_MS + 1)
        assertEquals(3, calls.size)
    }

    @Test fun cancelStopsAndForgets() {
        val l = loader(Net(online = false))
        l.ensure(listOf(meran))
        l.cancel()
        assertNull(l.status)
    }

    @Test fun sizeEstimatedUntilKnown() {
        val l = loader(Net(online = false))
        l.ensure(listOf(meran))
        assertEquals(RoutingTiles.ESTIMATED_BYTES, l.status?.totalBytes)
    }

    @Test fun realSizesBeforeLoading() {
        // the modal's "about X MB": read from the server's index before the first byte of a part loads
        val sizes = mutableListOf<Long>()
        lateinit var l: RoutingDataLoader
        l = RoutingDataLoader(dir, Net(), { false }, launch = { it() }, store = store,
            download = { _, _, _, _ -> sizes += l.status!!.totalBytes; throw IllegalStateException("stop here") })
        val both = listOf(meran, "E10_N45.rd5:E10_N46")
        val idx = com.onpath.app.routing.Rd5Parts.readIndex(server.file)!!
        // a question before the load (captain 2026-12-27: „unter 165 MB“, 80 of it for 0.2 MB of routing data): the most it can be, then what the index says
        assertEquals(com.onpath.app.ui.LoadAmount(0, unknownRest = 2 * RoutingTiles.MAX_BYTES), l.amount(both))
        l.askSizes(both)
        assertEquals(com.onpath.app.ui.LoadAmount(idx.size(6) + idx.size(1)), l.amount(both))
        assertTrue("nothing loads for a question", sizes.isEmpty() && l.status == null)
        l.ensure(both)
        assertEquals(listOf(idx.size(6) + idx.size(1)), sizes)
    }

    /**
     * A whole rd5 on the phone without a parts list (an old download, adb push) holds every part: nothing counts as
     * missing, nothing loads (no mobile data), no "missing" line in the problem log – offline and online.
     */
    @Test fun wholeFileWithoutPartsListIsPresent() {
        server.file.copyTo(File(dir, "E10_N45.rd5"))
        val calls = mutableListOf<String>()
        com.onpath.app.debug.Problems.clear()
        for (online in listOf(false, true)) {
            val l = loader(Net(online = online), calls = calls)
            val keys = RoutingTiles.forCells(listOf(CellId.at(46.67, 11.16)!!, CellId(543, 360))) +
                RoutingTiles.forLine(listOf(GeoPoint(46.6956, 11.1094), GeoPoint(46.7061, 11.1113)), Activity.HIKE)
            assertTrue(l.ensure(keys).isEmpty())
            assertTrue(l.ensure(keys, corridor = true).isEmpty())
            assertNull(l.status)
        }
        assertTrue(calls.isEmpty())
        assertTrue(com.onpath.app.debug.Problems.snapshot().none { it.message.startsWith("Routing data missing") })
    }

    /** The wanted parts of one 5° file load in one batch – the local rd5 is written once. */
    @Test fun partsOfOneFileLoadTogether() {
        var rewrites = 0
        val own = Rd5PartStore(Files.createTempDirectory("seg2").toFile(), server, afterRd5Written = { rewrites++ })
        val got = mutableListOf<String>()
        val other = "E10_N45.rd5:E10_N46"
        val net = Net(online = false)
        val l = RoutingDataLoader(own.rd5("x").parentFile, net, { false }, launch = { it() }, onInstalled = { got += it }, store = own)
        l.ensure(listOf(meran))
        l.ensure(listOf(other))
        net.online = true
        l.retry()
        assertEquals(1, rewrites) // one rd5 rewrite for both parts
        assertEquals(setOf(meran, other), got.toSet())
        assertTrue(l.exists(meran) && l.exists(other))
        assertNull(l.status)
    }

    /** Routing parts loading for an older route's corridor, or for a place cancelled, are dropped; what something else needs stays. */
    @Test fun corridorPartsFollowThePlan() {
        val l = loader(Net(online = false))
        val other = "E10_N45.rd5:E10_N46"
        l.ensure(listOf(meran, other), corridor = true)
        l.ensure(listOf(meran)) // also the user's point
        assertEquals(listOf(other), l.keepCorridor(emptyList()))
        assertEquals(listOf(meran), l.status?.names)
        assertTrue(l.keepCorridor(emptyList()).isEmpty())

        // „Abbrechen“ at a searched place (captain 2026-12-26): only what its window alone asked for goes
        val east = "E10_N45.rd5:E11_N45"
        l.ensure(listOf(meran, other, east), place = true) // meran: the point above
        l.ensure(listOf(east)) // a browser tour opened meanwhile
        assertEquals(listOf(other), l.cancelPlace(keep = emptyList()))
        assertEquals(listOf(meran, east), l.status?.names)
        l.ensure(listOf(other), place = true)
        assertTrue("the own position needs it", l.cancelPlace(keep = listOf(other)).isEmpty())
        l.ensure(listOf(other), corridor = true) // „Los geht's“ meanwhile: the start waits for it
        assertTrue("the waiting start needs it", l.cancelPlace(keep = emptyList()).isEmpty())
        assertEquals(listOf(meran, east, other), l.status?.names)
    }

    /**
     * Owner 2026-12-25: the first map of the own area has the network for itself. Routing data nobody waits for comes after it, counted
     * and shown as loading meanwhile; a route asks for its parts at once; a map that is cancelled or fails sets them free too.
     */
    @Test fun routingDataComesAfterTheOwnAreasMapUnlessARouteNeedsIt() {
        val other = "E10_N45.rd5:E10_N46"
        var mapComing = true
        val calls = mutableListOf<String>()
        val l = RoutingDataLoader(dir, Net(), { false }, launch = { it() }, store = store, mapFirst = { mapComing },
            download = { names, d, p, c -> calls += names.joinToString("+"); RoutingDataLoader.fetch(store, names, d, p, c) })
        l.ensure(listOf(meran, other), afterMap = true)
        l.mapChanged() // the map's progress
        assertTrue("nothing loads beside the map: $calls", calls.isEmpty())
        assertTrue(l.waitsForMap && l.loading && l.coming)
        assertEquals("in the sum all the time", setOf(meran, other), l.status!!.names.toSet())
        l.ensure(listOf(meran), corridor = true) // a route needs it now
        assertEquals(listOf(meran), calls)
        assertTrue("the rest still waits", l.waitsForMap && l.exists(meran) && !l.exists(other))
        mapComing = false
        l.mapChanged()
        assertEquals(listOf(meran, other), calls)
        assertNull(l.status)
    }
}
