package com.onpath.app.flows

import com.onpath.app.cells.CellApi
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellJob
import com.onpath.app.cells.CellReason
import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellStore
import com.onpath.app.cells.CellTriggers
import com.onpath.app.cells.FakeDoorman
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.NetworkKind
import com.onpath.app.cells.NetworkStatus
import com.onpath.app.cells.label
import com.onpath.app.debug.Problems
import com.onpath.app.domain.OfflineReady
import com.onpath.app.testkit.FlakyLink
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.ui.CellCardUi
import com.onpath.app.ui.CellCards
import com.onpath.app.ui.MapBackground
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.mb
import com.onpath.app.ui.progress.OneWait
import com.onpath.strings.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Flow 7 of the test review 2026-12-05 („Tests auf das Wesentliche“, class 2 „the user's ways“): Settings → „Karten nur im
 * WLAN“ (`AppSettings.mapsWifiOnly` → [MapCells.wifiOnly], F-OFF-03: no map area on mobile data, not even the own one).
 * As the user lives it: he plans into an area without a map on mobile data, Wi-Fi comes and goes, the setting goes off.
 *
 * The real slices: [CellTriggers.pointSet] (a planned point asks for its areas), [MapCells] with its worker, [CellApi] and
 * the download over a real socket to [FakeDoorman] (the map server) through a [FlakyLink] (the radio that breaks); the network
 * kind is [Net] – the fake of the app's AndroidNetworkStatus, with [MapCells.networkChanged] as the phone's network callback
 * (AppCells wires `net.listen { cells.networkChanged() }`). What the user sees comes from the state's pure composers on the
 * real cell states: the map card ([CellCards]), the top-right sign ([MapBackground]), the window's line ([MapLoadUi]) and the
 * one owner of the wait sign ([OneWait]). Texts are compared with the existing `Res.string.*` via [Txt] – no new wording.
 *
 * Time: [MapCells] runs its worker on a real dispatcher with blocking socket IO, so this flow waits on the wall clock with
 * short server delays (a few seconds in all), not on a virtual clock. The seeded random (flapping) is deterministic in what
 * it does; each step waits until the worker has settled before the next network change.
 *
 * Not reachable here (Android / app code): which [MapLoadUi.Kind] the app's map window picks from the cell states
 * (app MapLoad.kt:150-163 – [waitPicture] below mirrors only its Wi-Fi / offline / loading branches to feed [OneWait]); the
 * phone's network callback (app cells/AndroidNetworkStatus.kt:22-33, AppCells.kt:34); the Settings switch
 * (app OfflineMapsSection.kt:182, MainActivity.kt:332) and its way into [MapCells.wifiOnly] (app MapDataFlow.kt:114,
 * AppViewModel.kt:319); routing data's own Wi-Fi rule (app RoutingDataLoader.kt:253); the composables that draw card, sign
 * and window (app MapLoad.kt:323, PlanWait.kt:93, MapBackgroundUi.kt:120).
 */
class MapsOnlyOnWifiFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val problems = ProblemsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val doorman by lazy { FakeDoorman(tmp.newFolder("server"), buildPolls = 0) }
    private val link by lazy { FlakyLink(doorman.url.substringAfterLast(':').substringBefore('/').toInt()) }
    private val net = Net()

    /** Areas of the flow: a row of map cells in Hesse (made-up places, none of the owner's). */
    private val areas = (0 until 8).map { CellId(540 + it, 361) }

    enum class Kind { WIFI, MOBILE, NONE, UNKNOWN, BROKEN, VPN_WIFI, VPN_HOTSPOT, VPN_MOBILE }

    /**
     * The network as AndroidNetworkStatus reports it: Wi-Fi = connected + unmetered, mobile = connected + metered, none =
     * neither; UNKNOWN = the capabilities unreadable (AndroidNetworkStatus then says „not connected, metered“); BROKEN = the
     * network service itself throws (outside its contract – the app must still not crash).
     * [flip]: checked at every unmetered() on Wi-Fi; true → the Wi-Fi is gone right after this answer (the radio drops
     * between the worker's decision and its next file).
     */
    private inner class Net : NetworkStatus {
        @Volatile var kind = Kind.MOBILE
        @Volatile var flip: (() -> Boolean)? = null
        @Volatile var flippedAt = -1
        override fun connected(): Boolean = when (kind) {
            Kind.WIFI, Kind.MOBILE, Kind.VPN_WIFI, Kind.VPN_HOTSPOT, Kind.VPN_MOBILE -> true
            Kind.NONE, Kind.UNKNOWN -> false
            Kind.BROKEN -> throw IllegalStateException("network service not answering")
        }
        override fun unmetered(): Boolean = when (kind) {
            Kind.WIFI -> true.also { if (flip?.invoke() == true) { flip = null; flippedAt = doorman.log.size; kind = Kind.MOBILE } }
            Kind.MOBILE, Kind.NONE, Kind.UNKNOWN -> false
            // the app's own rule on what Android says: a VPN app counts as metered unless it says otherwise, whatever it runs over
            Kind.VPN_WIFI -> vpn(NetworkKind(true, wifi = true), NetworkKind(false, wifi = true, vpn = true))
            Kind.VPN_HOTSPOT -> vpn(NetworkKind(false, wifi = true), NetworkKind(false, wifi = true, vpn = true))
            Kind.VPN_MOBILE -> vpn(NetworkKind(false, cellular = true), NetworkKind(false, cellular = true, vpn = true), NetworkKind(true, wifi = true))
            Kind.BROKEN -> throw IllegalStateException("network service not answering")
        }
    }

    private fun vpn(under: NetworkKind, vpn: NetworkKind, vararg beside: NetworkKind) = NetworkKind.unmetered(vpn) { listOf(under, vpn, *beside) }

    /** Where the server log stood at each network change, and the kind from then on. */
    private val phases = ArrayList<Pair<Int, Kind>>()

    /** The network becomes [k]; the phone's callback tells the cells at once. */
    private fun network(mc: MapCells, k: Kind) {
        net.kind = k
        phases += doorman.log.size to k
        mc.networkChanged()
    }

    @After fun tearDown() { scope.cancel(); link.close(); doorman.close() }

    private fun cells(wifiOnly: Boolean) = MapCells(CellStore(tmp.newFolder()),
        CellApi("http://127.0.0.1:${link.port}/v1", doorman.key, "0.8.0", 2000, 5000), net, scope, "0.8.0",
        pollDelayMs = { 30L }, backgroundPollMs = 30L, batchMs = 30L, maxBatchMs = 300L, regionPackages = false)
        .also { it.wifiOnly = wifiOnly; it.start() }

    private fun waitFor(what: String, timeoutMs: Long = 8_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > end) fail("timeout waiting for $what")
            Thread.sleep(10)
        }
    }

    /** The user plans a point in the middle of [c] (T1): the real trigger asks for what is missing there. */
    private fun plan(mc: MapCells, c: CellId): CellJob? = CellTriggers(mc).pointSet(c.center)

    /** A download act in a server log line: a manifest or a file of a map area. */
    private fun isDownload(line: String) = line.startsWith("GET /v1/files/") || (line.startsWith("GET /v1/cells/") && line.contains("/manifest?"))

    /** Download lines of the server log from [from] on (optionally only of [c]). */
    private fun downloads(from: Int = 0, c: CellId? = null) = doorman.log.drop(from).filter { isDownload(it) && (c == null || it.contains("/${c.path}/")) }

    /** Every download line that reached the server while the network was mobile / none – with the setting on, none may. */
    private fun downloadsOffWifi(): List<String> {
        val log = doorman.log.toList()
        return phases.mapIndexedNotNull { i, (start, k) ->
            if (k == Kind.WIFI) null else log.subList(start, phases.getOrNull(i + 1)?.first ?: log.size).filter(::isDownload).takeIf { it.isNotEmpty() }?.let { "$k: $it" }
        }
    }

    private fun card(mc: MapCells, job: CellJob, wifiOnly: Boolean = true) = CellCards.build(job, mc.states.value,
        mc.installed.value.associate { it.id to it.totalBytes }, available = true, wifiOnly = wifiOnly, mobileDeclined = false)

    private fun onPhone(mc: MapCells, c: CellId) = mc.installed.value.any { it.id == c }
    private fun sign(mc: MapCells, cs: Collection<CellId>) = MapBackground.sign(cs.toSet(), mc::state) { onPhone(mc, it) }

    /**
     * The map window's picture for [OneWait] from the cell states – a MIRROR of the app's rule (MapLoad.kt:150-163: offline
     * first, Wi-Fi when nothing else runs, else loading; null when every area is there), not the app's code itself.
     */
    private fun waitPicture(mc: MapCells, cs: Collection<CellId>): MapLoadUi? {
        val open = cs.filterNot { onPhone(mc, it) }.map(mc::state)
        if (open.isEmpty()) return null
        val kind = when {
            open.any { it is CellState.Offline && !it.serverSide } -> MapLoadUi.Kind.OFFLINE
            open.all { it is CellState.WaitingForWifi || it is CellState.Ready } -> MapLoadUi.Kind.WIFI
            else -> MapLoadUi.Kind.LOADING
        }
        return MapLoadUi(kind, 0, null, regions = cs.size, here = false, asked = true)
    }

    /** One tick of the screen: at most ONE wait sign – the box / pill, or the top-right sign when it is not silenced. */
    private fun oneSign(w: OneWait, mc: MapCells, cs: Collection<CellId>, now: Long): String? {
        val s = w.next(OneWait.In(map = waitPicture(mc, cs)), now)
        val chip = MapBackground.label(null, sign(mc, cs), trip = false, notice = s.sign != OneWait.Sign.NONE)
        val count = (if (s.sign != OneWait.Sign.NONE) 1 else 0) + (if (!s.chipSilent && chip != null) 1 else 0)
        return if (count > 1) "two wait signs at $now ms: $s and the top-right „${chip?.text}“" else null
    }

    // ------------------------------------------------------------------------------------------------------------- cases

    /**
     * 1 + 2. Setting on, on mobile data, the user plans into an area without a map: nothing is downloaded and everything he
     * sees says plainly that the map waits for Wi-Fi – one sign at a time. Wi-Fi comes: the areas load by themselves (no tap,
     * no „Load now“), the sign goes when they are there.
     */
    @Test fun onMobileItWaitsForWifi_andWifiLoadsItWithoutATap() {
        val home = areas[0]
        doorman.publish(home, "v1")
        val mc = cells(wifiOnly = true)
        network(mc, Kind.MOBILE)
        val planned = plan(mc, home)
        assertNotNull("planning where no map is asks for it", planned)
        val job = planned!!
        assertEquals(listOf(home), job.cells)
        waitFor("the area waits for Wi-Fi") { mc.state(home) is CellState.WaitingForWifi }
        Thread.sleep(300) // the worker had time to do more – it must not

        assertEquals("nothing downloaded on mobile data", emptyList<String>(), downloads())
        assertFalse(onPhone(mc, home))
        // the map card: „ready to download“, the plain Wi-Fi note, no mobile-data question (Settings decided)
        val bytes = (mc.state(home) as CellState.WaitingForWifi).bytes
        val c = card(mc, job) as CellCardUi.Working
        assertEquals(Txt.s(Res.string.maps_card_ready_to_download), c.title)
        assertNull("no question – the setting answered it", c.question)
        assertEquals(if (bytes == null) Txt.p(Res.plurals.maps_card_wait_wifi, 1, 1) else Txt.p(Res.plurals.maps_card_wait_wifi_mb, 1, 1, mb(bytes)), c.wifiNote)
        assertEquals(if (bytes == null) Txt.s(Res.string.maps_state_wifi) else Txt.s(Res.string.maps_state_wifi_mb, bytes / 1_048_576), mc.state(home).label())
        // the top-right sign and the window's line
        assertEquals(MapBackground.Sign.WIFI, sign(mc, job.cells))
        assertEquals(Txt.s(Res.string.maps_sign_wifi), MapBackground.label(null, MapBackground.Sign.WIFI, trip = false, notice = false)!!.text)
        val pic = waitPicture(mc, job.cells)!!
        assertEquals(Txt.s(Res.string.maps_wifi_text), pic.line)
        assertTrue("the bar stands while it waits", pic.paused)
        // a minute of the screen: never two signs; the box, once open, says the Wi-Fi line
        val w = OneWait()
        var now = 0L
        val broken = ArrayList<String>()
        var boxLine: String? = null
        repeat(120) {
            now += 500
            oneSign(w, mc, job.cells, now)?.let { broken += it }
            w.next(OneWait.In(map = waitPicture(mc, job.cells)), now).window?.let { boxLine = it.line }
        }
        assertTrue(broken.joinToString("\n"), broken.isEmpty())
        assertEquals(Txt.s(Res.string.maps_wifi_text), boxLine)

        // Wi-Fi comes – only the phone's callback, no tap, no approveMobile
        network(mc, Kind.WIFI)
        waitFor("loaded on Wi-Fi") { mc.state(home) == CellState.Ready("v1") }
        assertTrue(onPhone(mc, home))
        assertEquals(emptyList<String>(), downloadsOffWifi())
        assertTrue("downloaded once", downloads(c = home).count { it.contains("/manifest?") } == 1)
        assertTrue(card(mc, job) is CellCardUi.Done)
        assertEquals(MapBackground.Sign.DONE, sign(mc, job.cells))
        assertNull("no wait picture once the area is there", waitPicture(mc, job.cells))
        // the sign goes: after the gap no box / pill any more
        var last = w.next(OneWait.In(map = null), now + 100)
        repeat(40) { now += 500; last = w.next(OneWait.In(map = null), now) }
        assertEquals(OneWait.Sign.NONE, last.sign)

        // the tour starts; the map beside the route comes while it runs: it is joined, and no sign goes on turning – neither
        // „Umgebung lädt …“ nor, in its place, the route's own „Offline: lädt …“ (Chriss 2026-12-27: it stood until the tour's end)
        val beside = areas[1]
        val line = listOf(home.center, home.center.copy(lat = home.center.lat + 0.01))
        fun route() = OfflineReady.of(line, listOf(home, beside).associateWith { OfflineReady.cell(mc.state(it), onPhone(mc, it)) }, emptyList(), { true }, emptySet())!!
        fun label() = route().let { r -> MapBackground.label(r.state, sign(mc, listOf(home, beside)), trip = false, notice = false, loads = r.loads) }
        doorman.held[beside.id] = "hour" to null
        doorman.publish(beside, "v1")
        mc.holdUpdates = true
        mc.request(listOf(beside), CellReason.NEAR)
        waitFor("the map beside the route loads") { label()?.turning == true }
        assertEquals(OfflineReady.Loads.MARGIN, route().loads)
        doorman.held.clear()
        waitFor("no sign turns any more, the tour still runs") { label()?.turning != true && route().state != OfflineReady.State.LOADING }
        assertTrue("in the map during the tour", onPhone(mc, beside))
        assertEquals(OfflineReady.State.READY, route().state)
        // a newer version waits for the tour's end: it does not load, so nothing says so
        doorman.publish(beside, "v2")
        mc.request(listOf(beside), CellReason.REFRESH, ownPoint = false)
        waitFor("the newer version is on the phone") { mc.state(beside) == CellState.Downloaded }
        assertEquals(OfflineReady.State.READY, route().state)
        assertTrue("${label()}", label()?.turning != true)
        mc.holdUpdates = false
        waitFor("joined after the tour") { mc.state(beside) == CellState.Ready("v2") }
        assertTrue(problems.said("cells", Problems.Level.WARN).toString(), problems.none("cells"))
    }

    /**
     * 3a. Wi-Fi drops in the middle of a file (the connection breaks with it): no half area is used, the area waits for Wi-Fi
     * again – honestly, not „downloading“ – and nothing more is fetched on mobile data; Wi-Fi back, it resumes from the part.
     */
    @Test fun wifiDropsMidFile_noHalfAreaAndItResumesOnWifi() {
        val home = areas[1]
        val m = doorman.publish(home, "v1")
        val mc = cells(wifiOnly = true)
        network(mc, Kind.WIFI)
        val terrain = m.files.first { it.name == "terrain.pmtiles" }
        link.hold = CountDownLatch(1)
        link.breakNext(FlakyLink.Cut.HALF, thenDown = false) { it.contains("/${home.path}/v1/terrain.pmtiles") }
        val job = plan(mc, home)!!
        assertTrue("the cut came", link.halfSent.await(10, TimeUnit.SECONDS))
        network(mc, Kind.MOBILE) // the Wi-Fi is gone …
        link.hold!!.countDown()  // … and with it the connection

        waitFor("waits for Wi-Fi again") { mc.state(home) is CellState.WaitingForWifi }
        Thread.sleep(300)
        assertEquals("nothing fetched on mobile data", emptyList<String>(), downloadsOffWifi())
        assertFalse("no half area on the map", onPhone(mc, home))
        assertNull(mc.store.current()?.cellIds?.firstOrNull { it == home })
        val c = card(mc, job) as CellCardUi.Working
        assertEquals(Txt.s(Res.string.maps_card_ready_to_download), c.title)
        assertNotNull(c.wifiNote)
        val part = File(File(File(mc.store.downloadDir, home.id), "v1.part"), "terrain.pmtiles.part")
        assertEquals("the half file is kept to resume from", terrain.size / 2 + 0L, part.length())
        assertTrue(problems.said("cells").toString(), "Map cell ${home.id} download stopped (UNREACHABLE)" in problems.said("cells"))

        network(mc, Kind.WIFI)
        waitFor("complete on Wi-Fi") { mc.state(home) == CellState.Ready("v1") }
        assertEquals("terrain resumed from its half", "GET /v1/files/cells/f2/${home.path}/v1/terrain.pmtiles Range:bytes=${terrain.size / 2}-",
            downloads(c = home).filter { it.contains("/terrain.pmtiles") }.last())
        for (f in m.files.filter { it.name != "terrain.pmtiles" }) assertEquals(f.name, 1, downloads(c = home).count { it.contains("/${f.name}") })
        assertFalse(File(mc.store.downloadDir, home.id).exists())
        assertTrue(problems.said("cells", Problems.Level.WARN).toString(), problems.none("cells"))
    }

    /**
     * 3b. Wi-Fi drops right after the worker decided to load an area, before its files – the server still answers over mobile
     * data (a new connection takes the mobile network, as Android does). With the setting on, no file of it may come over
     * mobile data: the area waits for Wi-Fi, and loads completely once Wi-Fi is back.
     */
    @Test fun wifiDropsBetweenFiles_noFileComesOverMobileData() {
        val home = areas[2]
        doorman.publish(home, "v1")
        val mc = cells(wifiOnly = true)
        network(mc, Kind.WIFI)
        // the radio drops at the worker's first look at the network after the area's manifest came
        net.flip = { doorman.log.any { it.startsWith("GET /v1/cells/${home.path}/manifest") } }
        val job = plan(mc, home)!!
        waitFor("the Wi-Fi dropped") { net.flippedAt >= 0 }
        phases += net.flippedAt to Kind.MOBILE
        waitFor("settled", 5_000) { mc.state(home).let { it is CellState.WaitingForWifi || it is CellState.Ready || it is CellState.Offline } }
        Thread.sleep(300)
        assertEquals("with „Karten nur im WLAN“ no file of the area comes over mobile data", emptyList<String>(), downloads(from = net.flippedAt, c = home))
        assertFalse("not on the map from mobile data", onPhone(mc, home))
        assertTrue(card(mc, job) !is CellCardUi.Done)

        network(mc, Kind.WIFI)
        waitFor("complete on Wi-Fi") { mc.state(home) == CellState.Ready("v1") }
        assertTrue(onPhone(mc, home))
    }

    /**
     * 3c. Wi-Fi drops in the middle of a file and the connection does NOT break (the phone moves to mobile data quietly; captain
     * 2026-12-05): the download stops anyway – what is already on its way may arrive (the rest of that file: the app looks at the
     * network before every file and every 256 KB of a file), no further file comes over mobile data; Wi-Fi back, it goes on.
     */
    @Test fun wifiDropsMidFileWithoutABreak_theDownloadStopsAnyway() {
        val home = areas[6]
        val m = doorman.publish(home, "v1")
        val mc = cells(wifiOnly = true)
        network(mc, Kind.WIFI)
        link.hold = CountDownLatch(1)
        link.breakNext(FlakyLink.Cut.PAUSE, thenDown = false) { it.contains("/${home.path}/v1/terrain.pmtiles") }
        val job = plan(mc, home)!!
        assertTrue("half of terrain came", link.halfSent.await(10, TimeUnit.SECONDS))
        network(mc, Kind.MOBILE) // the Wi-Fi is gone – the connection stays and the rest of terrain comes over mobile data
        link.hold!!.countDown()
        waitFor("settled") { mc.state(home).let { it is CellState.WaitingForWifi || it is CellState.Ready } }
        Thread.sleep(300)
        assertEquals("with „Karten nur im WLAN“ no further file comes over mobile data", emptyList<String>(), downloadsOffWifi())
        assertTrue("it waits for Wi-Fi, honestly: ${mc.state(home)}", mc.state(home) is CellState.WaitingForWifi)
        assertFalse("not on the map from mobile data", onPhone(mc, home))
        assertTrue(card(mc, job) !is CellCardUi.Done)
        assertTrue(problems.said("cells").toString(), problems.said("cells").any { it.startsWith("Map cell ${home.id} download paused") })

        network(mc, Kind.WIFI)
        waitFor("complete on Wi-Fi") { mc.state(home) == CellState.Ready("v1") }
        for (f in m.files) assertEquals("${f.name} loaded once", 1, downloads(c = home).count { it.contains("/${f.name}") })
    }

    /**
     * 3d. The user turns „Karten nur im WLAN“ on while an area loads over mobile data (captain 2026-12-05): it holds at once – no
     * further file of it comes over mobile data; it waits for Wi-Fi and loads there.
     */
    @Test fun theSettingTurnedOnDuringADownload_holdsAtOnce() {
        val home = areas[7]
        doorman.publish(home, "v1")
        val mc = cells(wifiOnly = false)
        network(mc, Kind.MOBILE)
        link.hold = CountDownLatch(1)
        link.breakNext(FlakyLink.Cut.PAUSE, thenDown = false) { it.contains("/${home.path}/v1/terrain.pmtiles") }
        val job = plan(mc, home)!!
        assertTrue("half of terrain came", link.halfSent.await(10, TimeUnit.SECONDS))
        mc.wifiOnly = true // Settings → „Mobile Daten für Karten“ off
        val switchedAt = doorman.log.size
        link.hold!!.countDown()
        waitFor("settled") { mc.state(home).let { it is CellState.WaitingForWifi || it is CellState.Ready } }
        Thread.sleep(300)
        assertEquals("after the switch no file of the area comes over mobile data", emptyList<String>(), downloads(from = switchedAt, c = home))
        assertTrue("it waits for Wi-Fi: ${mc.state(home)}", mc.state(home) is CellState.WaitingForWifi)
        assertTrue(card(mc, job) !is CellCardUi.Done)

        network(mc, Kind.WIFI)
        waitFor("complete on Wi-Fi") { mc.state(home) == CellState.Ready("v1") }
    }

    /** 4. Setting off: mobile data loads – and an area that waited for Wi-Fi loads at once when the user turns the setting off. */
    @Test fun settingOff_mobileDataLoads() {
        val a = areas[3]; val b = areas[4]
        doorman.publish(a, "v1"); doorman.publish(b, "v1")
        val mc = cells(wifiOnly = true)
        network(mc, Kind.MOBILE)
        val jobA = plan(mc, a)!!
        waitFor("waits for Wi-Fi") { mc.state(a) is CellState.WaitingForWifi }
        assertEquals(emptyList<String>(), downloads())

        mc.wifiOnly = false // Settings → „Mobile Daten für Karten“ on (the switch shows the inverse, MobileDataSwitch)
        waitFor("loads over mobile data") { mc.state(a) == CellState.Ready("v1") }
        assertTrue(card(mc, jobA, wifiOnly = false) is CellCardUi.Done)
        val jobB = plan(mc, b)!!
        waitFor("a new area loads over mobile data") { mc.state(b) == CellState.Ready("v1") }
        assertTrue(card(mc, jobB, wifiOnly = false) is CellCardUi.Done)
        val trace = problems.traced("cells")
        for (c in listOf(a, b)) assertTrue(trace.toString(), trace.any { it.startsWith("Download start: ${c.id}") && it.endsWith(" on mobile data") })
        assertEquals(net.kind, Kind.MOBILE)
    }

    /**
     * 5. The network flaps (seeded: Wi-Fi / mobile / none), the user plans new points now and then: never a download on mobile
     * data with the setting on, never two wait signs, what the sign says matches the network; finally, Wi-Fi staying, every
     * area is on the phone – each downloaded once.
     */
    @Test fun flappingNetwork_neverOnMobile_oneSign_everyAreaOnceAtTheEnd() {
        for (seed in 1..2) flapping(seed)
        // the rule must see the cases it is about: areas waiting for Wi-Fi, offline, and done all happened on these days
        assertTrue("signs seen: $seenSigns", seenSigns.containsAll(setOf(MapBackground.Sign.WIFI, MapBackground.Sign.OFFLINE, MapBackground.Sign.DONE)))
    }

    private val seenSigns = HashSet<MapBackground.Sign>()

    private fun flapping(seed: Int) {
        phases.clear()
        val r = Random(seed)
        val pool = areas.shuffled(r).take(5)
        val mc = cells(wifiOnly = true)
        pool.forEach { doorman.publish(it, "s$seed") }
        val asked = LinkedHashSet<CellId>()
        val w = OneWait()
        var now = 0L
        val broken = ArrayList<String>()
        network(mc, Kind.MOBILE)
        for (step in 0 until 14) {
            val k = listOf(Kind.WIFI, Kind.MOBILE, Kind.NONE)[r.nextInt(3)]
            network(mc, k)
            if (r.nextInt(2) == 0) pool.firstOrNull { it !in asked }?.let { c -> plan(mc, c)?.let { asked += it.cells } }
            if (asked.isEmpty()) continue
            // the worker settles for this network before the next change
            val settled: (CellState) -> Boolean = when (k) {
                Kind.WIFI -> { s -> s is CellState.Ready }
                Kind.MOBILE -> { s -> s is CellState.Ready || s is CellState.WaitingForWifi }
                else -> { s -> s is CellState.Ready || (s is CellState.Offline && !s.serverSide) }
            }
            try { waitFor("seed $seed step $step ($k) settled: ${asked.associateWith(mc::state)}", 5_000) { asked.all { settled(mc.state(it)) } } }
            catch (e: AssertionError) { broken += e.message ?: "timeout"; break }
            val sg = sign(mc, asked)
            sg?.let { seenSigns += it }
            val open = asked.filterNot { onPhone(mc, it) }
            val want = when { open.isEmpty() -> MapBackground.Sign.DONE; k == Kind.MOBILE -> MapBackground.Sign.WIFI; k == Kind.NONE -> MapBackground.Sign.OFFLINE; else -> null }
            if (sg != want) broken += "seed $seed step $step ($k): sign $sg, wanted $want – ${asked.associateWith(mc::state)}"
            repeat(6) { now += r.nextLong(200, 1_500); oneSign(w, mc, asked, now)?.let { broken += "seed $seed step $step: $it" } }
        }
        // the user plans the rest, Wi-Fi stays
        network(mc, Kind.WIFI)
        pool.filter { it !in asked }.forEach { c -> plan(mc, c)?.let { asked += it.cells } }
        waitFor("seed $seed: every area on the phone with Wi-Fi") { asked.all { mc.state(it) is CellState.Ready } }
        assertTrue(broken.joinToString("\n"), broken.isEmpty())
        assertEquals("seed $seed: never a download off Wi-Fi", emptyList<String>(), downloadsOffWifi())
        assertEquals(asked, mc.installed.value.map { it.id }.toSet())
        for (c in asked) assertEquals("seed $seed: ${c.id} downloaded once", 1, downloads(c = c).count { it.contains("/manifest?") && it.contains("/${c.path}/") })
        assertTrue(card(mc, CellJob(asked.toList(), null, com.onpath.app.cells.CellWhy.PLANNED)) is CellCardUi.Done)
        // the next seed on a fresh server log view
        doorman.log.clear()
    }

    /**
     * 6. No network at all, then a network whose kind cannot be read, then a network service that throws: no crash, nothing
     * downloaded, the user is told „no connection“ (never „loading“), the throwing service is reported to Problems; a VPN
     * over mobile data still waits, over Wi-Fi the area loads (Chriss: „Mobilfunk“ stood there on Wi-Fi).
     */
    @Test fun noNetworkOrUnknownKind_noCrash_honestState() {
        val home = areas[5]
        doorman.publish(home, "v1")
        val mc = cells(wifiOnly = true)
        network(mc, Kind.NONE)
        val job = plan(mc, home)!!
        waitFor("told offline") { mc.state(home) is CellState.Offline }
        assertEquals(Txt.s(Res.string.maps_err_no_connection), (mc.state(home) as CellState.Offline).message)
        assertEquals(CellCards.OFFLINE_TITLE, card(mc, job)!!.title)
        assertEquals(MapBackground.Sign.OFFLINE, sign(mc, job.cells))
        assertEquals(Txt.s(Res.string.maps_sign_offline), MapBackground.label(null, MapBackground.Sign.OFFLINE, trip = false, notice = false)!!.text)
        assertEquals(MapLoadUi.OFFLINE_TEXT, waitPicture(mc, job.cells)!!.line)

        // capabilities unreadable (AndroidNetworkStatus: not connected, metered): the same honest „no connection“
        network(mc, Kind.UNKNOWN)
        Thread.sleep(200)
        assertEquals(CellCards.OFFLINE_TITLE, card(mc, job)!!.title)
        assertFalse(mc.unmetered())

        // the network service throws: nothing crashes, it is reported, the state stays what it was
        network(mc, Kind.BROKEN)
        assertFalse("an unknown kind counts as mobile data", mc.unmetered())
        waitFor("reported") { problems.said("cells", Problems.Level.WARN).isNotEmpty() }
        Thread.sleep(200)
        assertTrue("never „loading“ while the network is unknown: ${mc.state(home)}", mc.state(home).let { it is CellState.Offline || it is CellState.WaitingForWifi })
        assertEquals(emptyList<String>(), downloads())
        assertTrue(problems.said("cells", Problems.Level.WARN).toString(),
            problems.said("cells", Problems.Level.WARN).any { it.startsWith("Network kind unknown") || it.startsWith("Map download worker failed") })

        for (k in listOf(Kind.VPN_MOBILE, Kind.VPN_HOTSPOT)) {
            network(mc, k)
            waitFor("$k waits for Wi-Fi") { mc.state(home) is CellState.WaitingForWifi }
        }
        assertEquals(emptyList<String>(), downloads())
        network(mc, Kind.VPN_WIFI)
        assertTrue("Wi-Fi under a VPN is Wi-Fi", mc.unmetered())
        waitFor("loaded once Wi-Fi is known") { mc.state(home) == CellState.Ready("v1") }
        assertTrue(card(mc, job) is CellCardUi.Done)
    }
}
