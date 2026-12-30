package com.onpath.app.cells

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Download client and the request → poll → download → join flow against a fake doorman. */
class CellDownloadTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: FakeDoorman
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val a = CellId(543, 361)
    private val b = CellId(544, 361)

    private class Net(@Volatile var connected: Boolean = true, @Volatile var unmetered: Boolean = true) : NetworkStatus {
        override fun connected() = connected
        override fun unmetered() = unmetered
    }

    @Before fun setUp() { server = FakeDoorman(tmp.newFolder("server")) }
    @After fun tearDown() { scope.cancel(); server.close() }

    private fun api(key: String = server.key) = CellApi(server.url, key, "0.8.0", 2000, 2000)

    private fun waitFor(what: String, timeoutMs: Long = 15_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > end) fail("timeout waiting for $what")
            Thread.sleep(20)
        }
    }

    // ------------------------------------------------------------------------------------------- CellApi

    @Test fun requestStatusManifest() {
        server.publish(a, "2026-10-19")
        val api = api()
        val r = api.request(listOf(a.id, b.id), "point")
        assertEquals("building", r.cells.first { it.id == a.id }.state)
        assertEquals("none", r.cells.first { it.id == b.id }.state)
        assertEquals(15, r.pollS)
        assertEquals("ready", api.status(listOf(a.id)).cells.single().state)
        val m = api.manifest(a)
        assertEquals(a, m.cell); assertEquals("2026-10-19", m.version); assertEquals(6, m.files.size)
        try { api.manifest(b); fail() } catch (e: CellApi.ApiException) { assertEquals(CellApi.Failure.NOT_READY, e.failure) }
        assertTrue(server.log.any { it.startsWith("POST /v1/cells/request") })
    }

    @Test fun wrongKeyAndOffline() {
        try { api("wrong").status(listOf(a.id)); fail() } catch (e: CellApi.ApiException) {
            assertEquals(CellApi.Failure.REFUSED, e.failure)
            assertEquals("Map server refused the request – update the app.", e.message)
        }
        val port = java.net.ServerSocket(0).use { it.localPort } // nothing listens there
        try { CellApi("http://127.0.0.1:$port/v1", "k", "0.8.0", 2000, 2000).status(listOf(a.id)); fail() }
        catch (e: CellApi.ApiException) { assertEquals(CellApi.Failure.UNREACHABLE, e.failure) }
        try { CellApi("http://no-such-host.invalid/v1", "k", "0.8.0", 2000, 2000).status(listOf(a.id)); fail() }
        catch (e: CellApi.ApiException) { assertTrue(e.failure == CellApi.Failure.OFFLINE || e.failure == CellApi.Failure.UNREACHABLE) }
    }

    @Test fun downloadResumesWithRange() {
        val m = server.publish(a, "v1")
        val f = m.files.first { it.name == "base.pmtiles" }
        val part = File(tmp.newFolder("dl"), "base.pmtiles.part")
        server.cutAfter = f.size / 3
        try { api().download(f, part); fail("expected a broken download") } catch (e: CellApi.ApiException) {
            assertEquals(CellApi.Failure.UNREACHABLE, e.failure)
        }
        assertTrue(part.length() in 1 until f.size)
        server.cutAfter = null
        api().download(f, part)
        assertEquals(f.size, part.length())
        assertEquals(f.sha256, com.onpath.app.net.HttpDownload.sha256Of(part))
        assertTrue(server.log.any { it.contains("Range:bytes=") })
    }

    @Test fun damagedDownloadIsDeleted() {
        val m = server.publish(a, "v1")
        val f = m.files.first { it.name == "overlays.pmtiles" }
        val part = File(tmp.newFolder("dl"), "x.part")
        server.corruptNext = true
        try { api().download(f, part); fail() } catch (e: CellApi.ChecksumException) { assertTrue(e.message!!.startsWith("Map download damaged")) }
        assertFalse(part.exists())
        api().download(f, part)
        assertEquals(f.sha256, com.onpath.app.net.HttpDownload.sha256Of(part))
    }

    // ------------------------------------------------------------------------------------------- MapCells

    private fun cells(net: NetworkStatus, data: File = tmp.newFolder("data"), packages: Boolean = false) =
        MapCells(CellStore(data), api(), net, scope, "0.8.0", pollDelayMs = { 30L }, backgroundPollMs = 30L, regionPackages = packages).also { it.start() }

    @Test fun requestPollDownloadInstall() {
        server.publish(a, "2026-10-19"); server.buildPolls = 2
        val mc = cells(Net())
        val gen0 = mc.generation.value
        assertEquals(listOf(a), mc.request(listOf(a), CellReason.POINT))
        assertEquals(emptyList<CellId>(), mc.request(listOf(a), CellReason.POINT)) // already queued
        waitFor("cell ready") { mc.state(a) is CellState.Ready }
        assertEquals(CellState.Ready("2026-10-19"), mc.state(a))
        assertEquals(listOf(a), mc.installed.value.map { it.id })
        assertTrue(mc.generation.value > gen0)
        val dir = mc.mapDir()!!
        assertTrue(File(dir, "base.pmtiles").isFile)
        assertTrue(File(mc.store.dataDir, "addresses/${a.id}.sqlite").isFile)
        assertFalse(File(mc.store.downloadDir, a.id).exists())
        assertTrue(server.log.any { it.startsWith("GET /v1/cells/status") })
        assertEquals(emptyList<CellId>(), mc.missing(listOf(a)))
        assertEquals(emptyList<CellId>(), mc.request(listOf(a), CellReason.NEAR)) // installed
    }

    /** Mobile data by default (owner) – own point, neighbours and refreshes; no question. */
    @Test fun mobileDataRule() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.buildPolls = 0
        val net = Net(unmetered = false)
        val mc = cells(net)
        mc.request(listOf(a), CellReason.POINT)
        mc.request(listOf(b), CellReason.NEAR, ownPoint = false)
        waitFor("own cell on mobile data") { mc.state(a) is CellState.Ready }
        waitFor("neighbour on mobile data") { mc.state(b) is CellState.Ready }
        assertEquals(emptyList<CellId>(), mc.waitingForMobileApproval().map { it.first })
        server.publish(a, "v2")
        mc.request(listOf(a), CellReason.REFRESH, ownPoint = false)
        waitFor("refresh on mobile data") { mc.state(a) == CellState.Ready("v2") }
    }

    /** "Maps only on Wi-Fi": neighbours wait, the user's yes loads them. */
    @Test fun wifiOnlyWaitsUnlessApproved() {
        server.publish(b, "v1"); server.buildPolls = 0
        val mc = cells(Net(unmetered = false))
        mc.wifiOnly = true
        mc.request(listOf(b), CellReason.NEAR, ownPoint = false)
        waitFor("neighbour waits") { mc.state(b) is CellState.WaitingForWifi }
        mc.approveMobile(listOf(b))
        waitFor("neighbour after yes") { mc.state(b) is CellState.Ready }
    }

    /**
     * A tour runs: a new area at the edge (T5) is on the map as soon as it is loaded (Chriss 2026-12-27); the newer version of an
     * installed one waits for the tour's end.
     */
    @Test fun aNewAreaIsJoinedDuringATourANewerVersionAfterIt() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.buildPolls = 0
        val mc = cells(Net())
        mc.request(listOf(a), CellReason.POINT)
        waitFor("installed") { mc.state(a) == CellState.Ready("v1") }
        val gen = mc.generation.value
        mc.holdUpdates = true
        server.publish(a, "v2")
        mc.request(listOf(a), CellReason.REFRESH, ownPoint = false)
        waitFor("update downloaded during the tour") { mc.state(a) == CellState.Downloaded }
        mc.request(listOf(b), CellReason.NEAR) // T5: a new area at the edge
        waitFor("new area on the map during the tour") { mc.state(b) == CellState.Ready("v1") }
        assertEquals("the new area's join leaves the waiting update as it is", CellState.Downloaded, mc.state(a))
        assertEquals("one switch, for the new area", gen + 1, mc.generation.value)
        assertEquals(mapOf(a to "v1", b to "v1"), mc.installed.value.associate { it.id to it.version })
        mc.holdUpdates = false
        waitFor("joined after the tour") { mc.state(a) == CellState.Ready("v2") && mc.state(b) == CellState.Ready("v1") }
        assertTrue(mc.generation.value > gen + 1)
        assertEquals(setOf(a, b), mc.installed.value.map { it.id }.toSet())
    }

    /** The app is not on screen: only a tour (recording service) sends and polls requests. */
    @Test fun inTheBackgroundOnlyATourAsks() {
        server.publish(a, "v1"); server.buildPolls = 1
        val mc = cells(Net())
        mc.setForeground(false)
        mc.request(listOf(a), CellReason.NEAR, ownPoint = true)
        Thread.sleep(600)
        assertFalse("no request without a tour", server.log.any { it.startsWith("POST /v1/cells/request") })
        mc.tourInBackground = true
        waitFor("built and loaded in the background") { mc.state(a) == CellState.Ready("v1") }
    }

    /** Opening the app loads quietly only what the server has built (owner) – the check starts no build. */
    @Test fun builtOnServerOnlyReadsTheStatus() {
        server.publish(a, "v1")
        val other = CellId(a.x + 7, a.y)
        val mc = cells(Net())
        assertEquals(setOf(a), mc.builtOnServer(listOf(a, other)))
        assertFalse("no build asked for", server.log.any { it.startsWith("POST /v1/cells/request") })
        assertEquals(null, cells(Net(connected = false), tmp.newFolder("data-offline")).builtOnServer(listOf(a)))
    }

    /** Phone put aside while the map loads: MapLoadService keeps the polling going. */
    @Test fun loadingServiceKeepsItGoingInTheBackground() {
        server.publish(a, "v1"); server.buildPolls = 1
        val mc = cells(Net())
        mc.setForeground(false)
        mc.request(listOf(a), CellReason.POINT, ownPoint = true)
        Thread.sleep(600)
        assertFalse("nothing asked while the app is away", server.log.any { it.startsWith("POST /v1/cells/request") })
        mc.loadInBackground = true
        waitFor("built and loaded with the screen off") { mc.state(a) == CellState.Ready("v1") }
    }

    @Test fun wifiOnlyWaitsUntilWifi() {
        server.publish(a, "v1"); server.buildPolls = 0
        val net = Net(unmetered = false)
        val mc = cells(net)
        mc.wifiOnly = true
        mc.request(listOf(a), CellReason.POINT)
        waitFor("waiting for wifi") { mc.state(a) is CellState.WaitingForWifi }
        net.unmetered = true; mc.networkChanged()
        waitFor("loaded on wifi") { mc.state(a) is CellState.Ready }
    }

    @Test fun offlineThenOnline() {
        server.publish(a, "v1"); server.buildPolls = 0
        val net = Net(connected = false)
        val mc = cells(net)
        mc.request(listOf(a), CellReason.POINT)
        waitFor("offline state") { mc.state(a) is CellState.Offline }
        net.connected = true; mc.networkChanged()
        waitFor("loaded when online") { mc.state(a) is CellState.Ready }
    }

    @Test fun serverFailureIsShownPlainly() {
        server.failing[a.id] = "Source data not available for this area yet"
        val mc = cells(Net())
        mc.request(listOf(a), CellReason.POINT)
        waitFor("failed") { mc.state(a) is CellState.Failed }
        // the server's reason goes to Diagnostics only; the user reads one plain sentence
        assertEquals("Map for this area failed",
            (mc.state(a) as CellState.Failed).message)
    }

    /**
     * A refresh downloads only a newer version and replaces the cell. „Karten im WLAN aktuell halten“ (F-OFF-04) does the same by
     * itself once a day with what lies finished on the server: the doorman is never asked (no build), an unchanged area loads
     * nothing, and the map on the phone stays until the newer one is there whole.
     */
    @Test fun refreshReplacesWithNewerVersion() {
        server.publish(a, "v1"); server.buildPolls = 0
        val mc = cells(Net())
        mc.request(listOf(a), CellReason.POINT)
        waitFor("v1") { mc.state(a) == CellState.Ready("v1") }
        // same version on the server: refresh ends without download
        mc.request(listOf(a), CellReason.REFRESH)
        waitFor("refresh checked") { mc.state(a) == CellState.Ready("v1") && !File(mc.store.root, "requests.json").readText().contains(a.id) }
        server.publish(a, "v2")
        mc.request(listOf(a), CellReason.REFRESH)
        waitFor("v2") { mc.state(a) == CellState.Ready("v2") }
        assertEquals("v2", mc.installed.value.single().version)
        newerComesByItselfOnWifiWithoutABuild()
        newerNeedsRoomForTheWholeStore()
    }

    /** Every join writes the whole map store once more: a phone with too little room for that keeps its maps, and nothing piles up on it. */
    private fun newerNeedsRoomForTheWholeStore() {
        val old = "2026-11-26-s5"; val new = "2026-12-30-s6"
        server.publish(a, old); server.publish(b, old)
        var later = 0L
        var free: (CellStore) -> Long = { Long.MAX_VALUE }
        lateinit var store: CellStore
        store = CellStore(tmp.newFolder("full"), freeSpace = { free(store) })
        val mc = MapCells(store, api(), Net(), scope, "0.8.0", pollDelayMs = { 30L }, backgroundPollMs = 30L,
            now = { System.currentTimeMillis() + later }, regionPackages = false, newerWanted = { true }, newerStartMs = 0).also { it.start() }
        mc.request(listOf(a, b), CellReason.POINT)
        waitFor("both on the phone") { mc.state(a) == CellState.Ready(old) && mc.state(b) == CellState.Ready(old) }
        val gen = mc.generation.value
        fun files() = store.downloadDir.walkTopDown().filter { it.isFile }.map { it.name }.toList()
        fun theOldMapsStay(why: String) {
            fun said() = "$why: ${mc.state(a)}, ${mc.state(b)}, downloads on the phone ${files()}"
            fun asBefore() = mc.state(a) == CellState.Ready(old) && mc.state(b) == CellState.Ready(old) && files().isEmpty() &&
                !File(store.root, "requests.json").readText().contains("newer", ignoreCase = true)
            val end = System.currentTimeMillis() + 15_000
            while (!asBefore() && System.currentTimeMillis() < end) Thread.sleep(20)
            assertTrue(said(), asBefore())
            Thread.sleep(300)
            assertTrue("and nothing begins again – ${said()}", asBefore())
            assertEquals(why, gen, mc.generation.value)
        }
        // room for the downloads, not for the store: nothing is loaded
        server.publish(a, new); server.publish(b, new); server.log.clear()
        free = { CellStore.MARGIN + 1 }; later += NewerMaps.DAY_MS + 60_000; mc.networkChanged()
        waitFor("compared") { server.log.count { it.endsWith("/current.json") } == 2 && server.log.any { it.contains("manifest") } }
        theOldMapsStay("too little room")
        assertFalse("no map file was loaded", server.log.any { it.contains("/$new/") && it.contains(".pmtiles") })
        // the room goes while it loads: the join fails
        free = { s -> if (File(s.downloadDir, "${a.id}/$new").exists() || File(s.downloadDir, "${b.id}/$new").exists()) 0L else Long.MAX_VALUE }
        server.log.clear(); later += NewerMaps.DAY_MS; mc.networkChanged()
        waitFor("loaded") { server.log.any { it.contains("/$new/") && it.contains(".pmtiles") } }
        theOldMapsStay("the join failed")
        // room again: the next day they come
        free = { Long.MAX_VALUE }; later += NewerMaps.DAY_MS; mc.networkChanged()
        waitFor("both newer") { mc.installed.value.size == 2 && mc.installed.value.all { it.version == new } }
        // the server's file of one area is broken: left out that day, the others are compared and loaded
        val next = "2027-01-15-s6"
        server.publish(a, next); server.publish(b, next); server.brokenCurrent = a; server.log.clear()
        later += NewerMaps.DAY_MS; mc.networkChanged()
        waitFor("the other area is newer") { mc.state(b) == CellState.Ready(next) }
        assertEquals("the broken one stays", CellState.Ready(new), mc.state(a))
        assertEquals("and is asked once that day", 1, server.log.count { it.contains("/${a.path}/current.json") })
        server.brokenCurrent = null
        // a join that is stopped, not failed: what was downloaded stays
        val newest = "2027-02-04-s6"; val whole = File(store.downloadDir, "${b.id}/$newest")
        var stopped = false
        server.publish(b, newest)
        free = { if (whole.exists()) { stopped = true; throw PoiTilesJoin.Stopped() } else Long.MAX_VALUE }
        later += NewerMaps.DAY_MS; mc.networkChanged()
        waitFor("the join was stopped") { stopped }
        Thread.sleep(300)
        assertTrue("the download is still there", File(whole, "base.pmtiles").isFile)
    }

    private fun newerComesByItselfOnWifiWithoutABuild() {
        val old = "2026-11-26-s5"; val new = "2026-12-30-s6"
        server.publish(a, old); server.publish(b, old)
        val net = Net()
        var later = 0L
        var wanted = true // the setting, the battery
        val mc = MapCells(CellStore(tmp.newFolder("fresh")), api(), net, scope, "0.8.0", pollDelayMs = { 30L }, backgroundPollMs = 30L,
            now = { System.currentTimeMillis() + later }, regionPackages = false, newerWanted = { wanted }, newerStartMs = 0).also { it.start() }
        mc.request(listOf(a, b), CellReason.POINT)
        waitFor("both on the phone") { mc.state(a) == CellState.Ready(old) && mc.state(b) == CellState.Ready(old) }
        fun current() = server.log.filter { it.endsWith("/current.json") }
        fun asked() = server.log.filter { it.contains("/cells/request") || it.contains("/cells/status") }

        server.publish(a, new); server.log.clear(); later = NewerMaps.DAY_MS + 60_000
        fun nothing(why: String) { mc.networkChanged(); Thread.sleep(300); assertEquals(why, emptyList<String>(), server.log.toList()) }
        net.unmetered = false; nothing("not on mobile data")
        net.unmetered = true; mc.holdUpdates = true; nothing("not while a tour runs")
        wanted = false; mc.holdUpdates = false; nothing("not when switched off or the battery is low")

        // the connection breaks in the middle of the newer map: the old one is there, nothing waits or fails on screen
        wanted = true; server.cutAfter = 200; mc.networkChanged()
        waitFor("the newer map began and broke") { server.log.any { it.contains("/$new/") } && mc.state(a) == CellState.Ready(old) }
        assertEquals(old, mc.installed.value.single { it.id == a }.version)
        assertTrue(File(mc.mapDir()!!, "base.pmtiles").isFile)
        server.cutAfter = null; later += NewerMaps.RETRY_MS + 1_000; mc.networkChanged()
        waitFor("the newer map whole") { mc.state(a) == CellState.Ready(new) }
        assertEquals(mapOf(a to new, b to old), mc.installed.value.associate { it.id to it.version })
        assertEquals("the doorman was not asked: no build", emptyList<String>(), asked())
        assertFalse("nothing of the unchanged area", server.log.any { it.contains("/cells/${b.path}/manifest") || it.contains("/${b.path}/$old/") })
        assertEquals("each area compared once that day", 2, current().size)

        server.log.clear(); later += NewerMaps.DAY_MS; mc.networkChanged()
        waitFor("compared again the next day") { current().size == 2 }
        Thread.sleep(200)
        assertEquals("the same versions: only the two small files", current(), server.log.toList())

        // it waits as a newer one (a tour runs meanwhile) and the user plans there: then the doorman is asked as ever
        val newest = "2027-02-04-s6"
        server.publish(a, newest); server.publish(b, newest); server.slowMs = 400
        later += NewerMaps.DAY_MS; mc.networkChanged()
        waitFor("a newer map loads") { server.log.any { it.contains("/$newest/") } && mc.states.value.values.any { it is CellState.Downloading } }
        assertFalse("nobody waits for it: no loading service, no wake lock", mc.loadingForUser())
        mc.tourInBackground = true
        waitFor("the tour stops it, the installed maps show") { mc.state(a) == CellState.Ready(new) && mc.state(b) == CellState.Ready(old) }
        assertEquals(emptyList<String>(), asked())
        server.slowMs = 0
        mc.request(listOf(a), CellReason.REFRESH, ownPoint = false)
        waitFor("asked for by the user") { mc.state(a) is CellState.Ready && server.requestReasons.any { (r, ids) -> r == "refresh" && a.id in ids } }
        mc.tourInBackground = false; mc.networkChanged()
        waitFor("both newest after the tour") { mc.installed.value.all { it.version == newest } }

        assertFalse(NewerMaps.isNewer(old, new)); assertFalse(NewerMaps.isNewer(null, old)); assertFalse(NewerMaps.isNewer("2026-12-30-s2", old))
        assertFalse("a developer build stays", NewerMaps.isNewer(new, "2026-10-25-dev10261201-s6"))
        assertTrue("built again on the same data", NewerMaps.isNewer("2026-11-26.2-s5", old)); assertTrue(NewerMaps.isNewer("2026-11-26-s6", "2026-11-26.3-s5"))
        assertTrue(NewerMaps.phoneAllows(on = true, saver = false, level = 30)); assertFalse(NewerMaps.phoneAllows(on = true, saver = false, level = 29))
        assertFalse(NewerMaps.phoneAllows(on = true, saver = true, level = 90)); assertFalse(NewerMaps.phoneAllows(on = false, saver = false, level = 90))
    }

    /**
     * The server answers a refresh "ready + updating" while it rebuilds the cells: an updating cell is polled at the
     * server's pace (not after the 15-minute idle time) and the new version loads right after the rebuild.
     */
    @Test fun updatingCellIsPolledUntilTheRebuildIsDone() {
        server.publish(a, "2026-10-20-s5"); server.buildPolls = 0
        val mc = cells(Net())
        mc.request(listOf(a), CellReason.POINT)
        waitFor("s5") { mc.state(a) == CellState.Ready("2026-10-20-s5") }
        server.updating += a.id
        mc.request(listOf(a), CellReason.REFRESH)
        val polls = server.log.count { it.startsWith("GET /v1/cells/status") }
        waitFor("polled while updating") { server.log.count { it.startsWith("GET /v1/cells/status") } >= polls + 3 }
        assertEquals(CellState.Ready("2026-10-20-s5"), mc.state(a)) // the old map stays meanwhile
        server.publish(a, "2026-10-20-s6"); server.updating -= a.id
        waitFor("s6 right after the rebuild", 5_000) { mc.state(a) == CellState.Ready("2026-10-20-s6") }
        // done: no more polling for it
        waitFor("request finished") { !File(mc.store.root, "requests.json").readText().contains(a.id) }
    }

    /**
     * tools/dev/push_cell.sh puts a developer build on the phone as a complete download; it is joined at start and a
     * refresh (the restored plan's route asks at every start) does not replace it for a day – after that it does.
     */
    @Test fun developerCellIsKeptForADay() {
        assertTrue(CellApi.isDevVersion("2026-10-25-dev10261201-s6"))
        assertFalse(CellApi.isDevVersion("2026-10-20-s6"))
        assertEquals(6, CellApi.schemaOf("2026-10-25-dev10261201-s6"))
        server.publish(a, "2026-10-20-s6"); server.buildPolls = 0
        val data = tmp.newFolder("dev")
        val dev = "2026-10-25-dev10261201-s6"
        CellFixtures.cell(File(File(CellStore(data).downloadDir, a.id), dev), a, dev)
        var later = 0L
        val mc = MapCells(CellStore(data), api(), Net(), scope, "0.8.0", pollDelayMs = { 30L }, backgroundPollMs = 30L,
            now = { System.currentTimeMillis() + later }, regionPackages = false).also { it.start() }
        waitFor("dev cell joined at start") { mc.installed.value.any { it.version == dev } }
        mc.request(listOf(a), CellReason.REFRESH)
        waitFor("refresh answered") { !File(mc.store.root, "requests.json").readText().contains(a.id) }
        assertEquals(dev, mc.installed.value.single().version)
        assertFalse(server.log.any { it.contains("/manifest") })
        later = MapCells.DEV_KEEP_MS + 60_000
        mc.request(listOf(a), CellReason.REFRESH)
        waitFor("server version after a day") { mc.state(a) == CellState.Ready("2026-10-20-s6") }
    }

    /**
     * Cells built before the "streets" overlay (content schema 1, version = OSM date) are found
     * as outdated and loaded again as soon as the server has the schema-2 build – also on mobile data.
     */
    @Test fun outdatedSchemaIsLoadedAgain() {
        assertEquals(1, CellApi.schemaOf("2026-10-20")); assertEquals(2, CellApi.schemaOf("2026-10-20-s2"))
        assertEquals(3, CellApi.CELL_SCHEMA)
        server.publish(a, "2026-10-20"); server.buildPolls = 0
        val mc = cells(Net(unmetered = false))
        mc.request(listOf(a), CellReason.POINT)   // own point: allowed on mobile data
        waitFor("old") { mc.state(a) == CellState.Ready("2026-10-20") }
        assertEquals(listOf(a), mc.outdated())
        server.publish(a, "2026-10-20-s3")
        mc.request(mc.outdated(), CellReason.UPDATE, ownPoint = true)
        waitFor("schema 3") { mc.state(a) == CellState.Ready("2026-10-20-s3") }
        assertEquals(emptyList<CellId>(), mc.outdated())
    }

    /**
     * Fresh-install simulation: empty phone → own point → the server builds → download over mobile
     * data (own point) → map installed; "Clear all" deletes everything → asked again → installed again, same version.
     */
    @Test fun freshInstallAndResetLoadTheMapAgain() {
        server.publish(a, "2026-10-21-s3"); server.buildPolls = 2
        val mc = cells(Net(unmetered = false))
        assertEquals(null, mc.mapDir())
        mc.request(listOf(a), CellReason.POINT)
        waitFor("built + downloaded") { mc.state(a) == CellState.Ready("2026-10-21-s3") }
        assertTrue(File(mc.mapDir()!!, "base.pmtiles").isFile)
        assertEquals(emptyList<CellId>(), mc.outdated())
        // Settings → Offline maps → Clear all
        assertEquals(listOf(a), mc.clearAll())
        waitFor("deleted") { mc.installed.value.isEmpty() }
        assertEquals(listOf(a), mc.missing(listOf(a)))
        mc.request(listOf(a), CellReason.POINT)
        waitFor("loaded again") { mc.state(a) == CellState.Ready("2026-10-21-s3") && mc.installed.value.size == 1 }
    }

    /**
     * Modal → Cancel (owner: "Cancel = stop"): a cell still being built is dropped – no more polling, no
     * download, no state – even when the server finishes it; asking again (a point / search there) loads it.
     */
    @Test fun cancelStopsLoadingAndAskingAgainLoads() {
        server.publish(a, "v1"); server.buildPolls = 1_000_000
        val mc = cells(Net())
        mc.request(listOf(a), CellReason.POINT)
        waitFor("building") { mc.state(a) is CellState.Building }
        mc.cancel(listOf(a))
        assertEquals(CellState.None, mc.state(a))
        server.buildPolls = 0 // the server finishes its build anyway
        val polls = server.log.size
        Thread.sleep(400)
        assertEquals(CellState.None, mc.state(a))
        assertTrue(mc.installed.value.isEmpty())
        assertFalse(server.log.drop(polls).any { it.contains("/files/") || it.contains("/manifest") })
        assertEquals(listOf(a), mc.missing(listOf(a)))
        assertEquals(listOf(a), mc.request(listOf(a), CellReason.POINT))
        waitFor("loaded after asking again") { mc.state(a) == CellState.Ready("v1") }
    }

    /** Requests survive a restart; a complete download not yet joined is joined at start. */
    @Test fun resumeAfterRestart() {
        server.publish(a, "v1"); server.buildPolls = 0
        val data = tmp.newFolder("data2")
        // run 1: offline, the request is saved
        val first = MapCells(CellStore(data), api(), Net(connected = false), scope, "0.8.0", pollDelayMs = { 30L }, regionPackages = false).also { it.start() }
        first.request(listOf(a), CellReason.POINT)
        waitFor("offline") { first.state(a) is CellState.Offline }
        // a verified download of b lies on disk (the app died before joining it)
        val store = CellStore(data)
        CellFixtures.cell(File(File(store.downloadDir, b.id), "v1"), b, "v1")
        // run 2: online
        val second = MapCells(CellStore(data), api(), Net(), scope, "0.8.0", pollDelayMs = { 30L }, regionPackages = false).also { it.start() }
        waitFor("b joined at start") { second.installed.value.any { it.id == b } }
        waitFor("a loaded after restart") { second.state(a) is CellState.Ready }
        assertNotNull(second.mapDir())
    }

    /** Two screens at start – the older ViewModel, cleared last, must not remove the newer one's relevance. */
    @Test fun olderScreenDoesNotClearNewerRelevance() {
        val mc = cells(Net())
        fun rel() = object : MapCells.Relevance {
            override fun waiting(): Set<CellId> = emptySet()
            override fun stillNear(c: CellId) = true
        }
        val older = rel(); val newer = rel()
        mc.relevance = older
        mc.relevance = newer
        mc.releaseRelevance(older)
        assertSame(newer, mc.relevance)
        mc.releaseRelevance(newer)
        assertNull(mc.relevance)
    }

    @Test fun deleteCell() {
        server.publish(a, "v1"); server.buildPolls = 0
        server.publish(b, "v1")
        var free = Long.MAX_VALUE
        val store = CellStore(tmp.newFolder("data"), freeSpace = { free })
        val mc = MapCells(store, api(), Net(), scope, "0.8.0", pollDelayMs = { 30L }, backgroundPollMs = 30L, regionPackages = false).also { it.start() }
        mc.request(listOf(a, b), CellReason.POINT)
        waitFor("ready") { mc.state(a) is CellState.Ready && mc.state(b) is CellState.Ready }
        // a full phone: the room for what stays is enough, and deleting the last one needs none
        val gen = store.current()!!
        free = CellStore.MARGIN + gen.files.values.sum() - gen.cell(b)!!.bytes.values.sum()
        mc.delete(listOf(b))
        waitFor("b deleted") { mc.installed.value.map { it.id } == listOf(a) }
        free = 0
        mc.delete(listOf(a))
        waitFor("deleted") { mc.installed.value.isEmpty() }
        assertEquals(CellState.None, mc.state(a))
        assertEquals(null, mc.mapDir())
    }

    /**
     * Clean up / Clear all: removal goes through the store generation path – batched into one
     * generation, not while the map is dragged, not during a tour.
     */
    @Test fun removalWaitsForTheTourAndTheGestureAndIsBatched() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.buildPolls = 0
        val mc = cells(Net())
        mc.request(listOf(a, b), CellReason.POINT)
        waitFor("both installed") { mc.installed.value.size == 2 }
        val gen = mc.generation.value
        mc.holdUpdates = true
        mc.delete(listOf(a), "clean up")
        Thread.sleep(300)
        assertEquals("nothing removed during the tour", gen, mc.generation.value)
        assertEquals(setOf(a), mc.removing())
        mc.userBusy = true
        mc.delete(listOf(b), "clean up")
        mc.holdUpdates = false
        Thread.sleep(300)
        assertEquals("nothing removed while dragging", gen, mc.generation.value)
        mc.userBusy = false
        waitFor("removed") { mc.installed.value.isEmpty() }
        assertEquals("one generation for both", gen + 1, mc.generation.value)
        assertEquals(emptySet<CellId>(), mc.removing())
    }

    /**
     * A camera fly (MapLibre reports app camera moves like a gesture → userBusy) and the app left before the camera
     * came to rest: no "camera idle" ever comes. Downloaded areas must not wait unjoined until the app is opened again –
     * nobody drags a map that is not on screen.
     */
    @Test fun leavingTheAppEndsAStuckGesture() {
        server.publish(a, "v1"); server.buildPolls = 0
        val mc = cells(Net())
        val gen = mc.generation.value
        mc.userBusy = true
        mc.request(listOf(a), CellReason.POINT)
        waitFor("downloaded") { mc.state(a) == CellState.Installing }
        Thread.sleep(300)
        assertEquals("not joined while dragging", gen, mc.generation.value)
        mc.setForeground(false)
        assertEquals(false, mc.userBusy)
        waitFor("joined after the app was left") { mc.installed.value.size == 1 }
    }

    @Test fun clearAllRemovesEveryAreaAndEveryRequest() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.buildPolls = 0
        val mc = cells(Net())
        mc.request(listOf(a), CellReason.POINT)
        waitFor("installed") { mc.installed.value.size == 1 }
        server.buildPolls = 1_000_000
        mc.request(listOf(b), CellReason.NEAR)
        waitFor("b asked") { mc.state(b) != CellState.None }
        assertEquals(listOf(a), mc.clearAll())
        waitFor("cleared") { mc.installed.value.isEmpty() }
        assertEquals(CellState.None, mc.state(a)); assertEquals(CellState.None, mc.state(b))
        assertEquals(0, mc.waiting().regions)
        assertEquals(null, mc.mapDir())
        assertEquals(listOf(a), mc.missing(listOf(a))) // loads again when needed
    }

    // ------------------------------------------------------------------------------------------- region packages

    /** a = 10-543-361 lies in 7-67-45 and on its east edge (x 543 = 67·8 + 7) → also 7-68-45 (map-cells.md). */
    private val pa = CellId(67, 45, 7)
    private val pe = CellId(68, 45, 7)

    /**
     * Region packages come quietly with the cells: asked for in calls of their own (reason refresh), downloaded after
     * the cell, joined into the map – never in the states / installed lists the card, the modal and Settings show.
     */
    @Test fun regionPackagesComeQuietlyWithTheCells() {
        server.publish(a, "v1"); server.publishPackage(pa, "p1"); server.publishPackage(pe, "p1"); server.buildPolls = 0
        val mc = cells(Net(), packages = true)
        mc.request(listOf(a), CellReason.POINT)
        waitFor("cell ready") { mc.state(a) is CellState.Ready }
        waitFor("packages joined") { mc.packages.value.map { it.id }.toSet() == setOf(pa, pe) }
        assertEquals(listOf(a), mc.installed.value.map { it.id })
        assertTrue(mc.states.value.keys.none { it.isPackage })
        assertEquals(CellState.Ready("p1"), mc.state(pa))
        assertEquals(0, mc.waiting().regions)
        assertEquals(setOf(pa.bbox.toList(), pe.bbox.toList()), mc.packageAreas().map { it.toList() }.toSet())
        // own calls: never a cell and a package in one request
        assertTrue(server.requestCalls.any { ids -> ids.toSet() == setOf(pa.id, pe.id) })
        assertTrue(server.requestCalls.none { ids -> ids.any { it.startsWith("7-") } && ids.any { it.startsWith("10-") } })
        val dir = mc.mapDir()!!
        PmTiles.Reader(File(dir, "hillshade.pmtiles")).use { assertEquals(7, it.header.minZoom) }
        PmTiles.Reader(File(dir, "base.pmtiles")).use { assertEquals(7, it.header.minZoom) }
        // installed and fresh: not asked again
        assertEquals(emptyList<CellId>(), mc.ensurePackages())
    }

    /**
     * Every generation rewrites the whole store (field, Galaxy S10: 495 MB, 20 s): packages that are ready on the server
     * when the cell finishes join the cell's generation – not one more generation right after it.
     */
    @Test fun readyPackagesJoinTheCellsGeneration() {
        server.publish(a, "v1"); server.publishPackage(pa, "p1"); server.publishPackage(pe, "p1"); server.buildPolls = 0
        val mc = cells(Net(), packages = true)
        mc.request(listOf(a), CellReason.POINT)
        waitFor("cell + packages joined") { mc.state(a) is CellState.Ready && mc.packages.value.size == 2 }
        assertEquals("one store generation for the cell and its packages", 1, mc.generation.value)
        assertEquals(setOf(a, pa, pe), mc.store.current()!!.cellIds)
    }

    /** A doorman without packages (400 for z7 ids) must not hold up the cells; the packages are dropped quietly. */
    @Test fun serverWithoutPackagesStillDeliversTheCells() {
        server.publish(a, "v1"); server.buildPolls = 1; server.rejectPackages = true
        val mc = cells(Net(), packages = true)
        mc.request(listOf(a), CellReason.POINT)
        waitFor("cell ready") { mc.state(a) is CellState.Ready }
        waitFor("packages dropped") { mc.state(pa) is CellState.Failed }
        assertFalse(File(mc.store.root, "requests.json").readText().contains(pa.id))
        assertTrue(mc.packages.value.isEmpty())
        assertTrue(mc.states.value.keys.none { it.isPackage })
        // not asked again in this run (every join would ask: a 400 each time)
        assertEquals(emptyList<CellId>(), mc.ensurePackages())
    }

    /**
     * A package the server failed to build (field 2026-11-18/19, the owner's log: 7-63-42 „Build step 'shade' failed“ 15×):
     * the cells come without it, and it is not asked for again in this run – before, every trigger asked again and logged
     * the same line again. The next app start asks once more (the server may have it by then).
     */
    @Test fun aPackageFailedOnTheServerIsNotAskedForAgainInThisRun() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.publishPackage(pe, "p1"); server.buildPolls = 0
        server.failing[pa.id] = "Build step 'shade' failed"
        val mc = cells(Net(), packages = true)
        mc.request(listOf(a), CellReason.POINT)
        waitFor("cell ready") { mc.state(a) is CellState.Ready }
        waitFor("the failed package seen") { mc.state(pa) is CellState.Failed }
        waitFor("the other package joined") { mc.packages.value.map { it.id } == listOf(pe) }
        val asked = server.requestCalls.count { pa.id in it }
        // every later trigger: a join (ensurePackages()), another request in the same package's area
        assertEquals(emptyList<CellId>(), mc.ensurePackages())
        mc.request(listOf(b), CellReason.POINT)
        waitFor("b ready") { mc.state(b) is CellState.Ready }
        assertEquals(emptyList<CellId>(), mc.ensurePackages(listOf(a, b)))
        assertEquals("not asked for again: ${server.requestCalls}", asked, server.requestCalls.count { pa.id in it })
        assertTrue(mc.packages.value.none { it.id == pa })
    }

    /** Packages belong to the cells: when the cells' request goes (plan changed), theirs goes too; deleting the last
     *  cell under a package removes the package. */
    @Test fun packagesFollowTheirCells() {
        server.publish(a, "v1"); server.publishPackage(pa, "p1"); server.publishPackage(pe, "p1"); server.buildPolls = 1_000_000
        val mc = cells(Net(), packages = true)
        mc.request(listOf(b), CellReason.CORRIDOR, ownPoint = false) // b = 10-544-361 → 7-68-45 (+ 7-67-45 across the edge)
        waitFor("packages asked") { mc.state(pe) != CellState.None }
        mc.keepCorridor(emptyList()) // the plan has no route any more
        waitFor("packages dropped with the corridor") { !File(mc.store.root, "requests.json").readText().contains("\"7-") }

        server.buildPolls = 0
        mc.request(listOf(a), CellReason.POINT)
        waitFor("cell + packages") { mc.state(a) is CellState.Ready && mc.packages.value.size == 2 }
        mc.delete(listOf(a))
        waitFor("packages removed with the last cell") { mc.packages.value.isEmpty() && mc.installed.value.isEmpty() }
    }

    /** The saved requests are replaced atomically: a reader (the next app start, a test) never finds no file. Flaky
     *  packagesFollowTheirCells: `File.renameTo` on JDK 25 deletes the target before the rename. */
    @Test fun requestsFileIsNeverMissingWhileItIsRewritten() {
        val mc = cells(Net(connected = false))
        mc.request(listOf(a), CellReason.POINT)
        val f = File(mc.store.root, "requests.json")
        assertTrue(f.isFile)
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val writer = Thread { try { repeat(300) { mc.approveMobile(listOf(a)) } } finally { done.set(true) } }.apply { start() }
        var reads = 0; var missing = 0
        while (!done.get()) {
            // expected while the bug is there: the file gone between delete and rename – counted, asserted below
            try { f.readText(); reads++ } catch (e: java.io.FileNotFoundException) { missing++ }
        }
        writer.join()
        assertEquals("requests.json missing in $missing of ${reads + missing} reads", 0, missing)
    }
}
