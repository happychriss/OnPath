package com.onpath.app.plansync

import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.AesGcm
import com.onpath.app.sync.Mailbox
import com.onpath.app.sync.MemoryServer
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncMerge
import com.onpath.app.sync.SyncRound
import com.onpath.app.testkit.JdbcTours
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.time.Factors
import com.onpath.app.time.TimeEstimate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Ignore
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

/**
 * Plan sync phone ⇄ browser as a seeded random „day“ (the owner's goal 2026-12-05: a fault-free internal test version; the
 * plan flows have their random days in EditPlanFlowTest, recording in RecordingRandomStepsFlowTest; the merge rules alone
 * in [com.onpath.app.sync.SyncRulesRandomTest]). CORE FEATURE A-007 (docs/design/web-sync.md).
 *
 * The phone is the real [PlanSyncPass] over the real tour tables ([JdbcTours]: TourSchema, the JSON columns – the store is
 * [JdbcTourStore], DbTourStore's calls on them) and the real sync files ([SyncFiles] in a folder); a restart reads all of
 * them again from disk. The browser is the shared ledger + [SyncRound] (the web planner runs the same Kotlin), its ledger
 * written and read back on a reload. Between them one in-memory mailbox with sync.js's rules ([MemoryServer]) behind a
 * door per side ([Door]: that side offline, a stored write whose answer is lost).
 *
 * Each day draws steps: the phone saves a new route, saves an edited one (new points, routed), renames, stars, moves one to
 * the recycle bin, restores it, empties it, imports a GPX track, starts / ends a recording; the browser saves a new plan,
 * edits, renames, stars, deletes; both change the same route before a round (conflict); a sync pass on the phone (skipped
 * during a recording, as PlanSync does – once a tour starts in the middle of a pass), a round in the browser; one side
 * offline for a few steps; the mailbox busy (429 / 500 / 503), full (507); a write stored but its answer lost; the mailbox
 * row lost (its history gone – both sides start over); the phone's database full during a pass; the phone app restarted
 * (tables, sync files, pairing read again), the browser reloaded; and „settle“ – faults off, the tour ended, both sides sync
 * until nothing moves. After EVERY step:
 *
 * 1. no data lost: every row of a saved route / imported track on the phone stays (live or in the recycle bin) until the user
 *    empties the bin; every route the browser had stays in its ledger (live or as its tombstone); the browser's routes change
 *    only by its user or a round that read. Each content a user made is a version (name + points);
 *    after „settle“ every version nobody replaced or deleted while seeing it (a head) is live on BOTH sides – a conflict
 *    keeps both, one as the copy; and both sides hold the same routes (name, points, star), no route twice;
 * 2. „Geplant“ on the phone (live, saved planned routes: name, points, numbers, line, star) changes only on a step of the
 *    phone's user or a pass that read from the mailbox (or brought in what an earlier pass pulled) – never on a failed round,
 *    a browser step, a restart;
 * 3. points and numbers stay together: every route on either side is a version a user made (never the name of one with the
 *    points of another); a planned route on the phone has the numbers and line of ITS points (routed) or none (points as
 *    the line, numbers 0 – waiting to be routed); an imported track the numbers of its own line;
 * 4. no crash (nothing escapes a step), nothing at ERROR in the problem log (except the injected full database's own
 *    report), recorded tours never reach the browser, the pairing is kept.
 *
 * The phone's routing of what a pass brought ([SyncPassResult.toRoute]) is done right after the pass by a fake router
 * (a fixed line + numbers for given points) – SyncedRoutingFlowTest covers the real one. Not driven: the places sync
 * (PlaceSync – CorePlaceSyncTest), multi-day trips' day numbers (CorePlanSyncTest), unpair / join, HTTP (PlanSyncCutFlowTest).
 *
 * The gate runs [gateSeeds] × [gateSteps]. The long run: `ONPATH_RANDOM_LONG=true tools/dev/gradle_slot.sh -- ./gradlew
 * :app:testDebugUnitTest -Ponpath.coreTests=explicit --tests 'com.onpath.app.plansync.SyncRandomStepsFlowTest'`
 * (`ONPATH_RANDOM_SEEDS=1-500`, `ONPATH_RANDOM_STEPS=80`). A failure names the seed and its steps; a step list replays
 * with [day]; `ONPATH_RANDOM_SHRINK=<seed>` cuts a failing seed to its shortest list and replays it with both sides printed,
 * `ONPATH_RANDOM_SKIP=MAILBOX_LOST,DB_FULL` leaves steps out (to look past a known red case). A real bug is cut to its
 * shortest list as a test `red_…` and left red until the production code is fixed (the invariant is never loosened for it).
 */
class SyncRandomStepsFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val problems = ProblemsRule()

    enum class Op {
        PHONE_NEW, PHONE_EDIT, PHONE_RENAME, PHONE_STAR, PHONE_BIN, PHONE_RESTORE, PHONE_EMPTY_BIN, PHONE_IMPORT, PHONE_RECORD,
        PHONE_SYNC, PHONE_SYNC_TOUR_STARTS, BROWSER_NEW, BROWSER_EDIT, BROWSER_RENAME, BROWSER_STAR, BROWSER_DELETE, BROWSER_SYNC,
        CONFLICT, PHONE_OFFLINE, BROWSER_OFFLINE, BUSY, FULL, CUT, MAILBOX_LOST, DB_FULL, PHONE_RESTART, BROWSER_RELOAD, SETTLE,
    }

    /** One step; [a] and [b] choose its details (modulo what the moment offers), so a step list replays as it is. */
    data class Step(val op: Op, val a: Int = 0, val b: Int = 0) {
        override fun toString() = "Step(Op.$op, $a, $b)"
    }

    // seeds 2 and 4 (and 10, 12) run into the red mailbox-history cases below (red_afterTheMailboxLostItsHistory…): back in the
    // list once those are fixed
    private val gateSeeds = listOf(1L, 3L, 5L, 6L)
    private val gateSteps = 40

    @Test fun aSeededDayOfSyncLosesNothingAndKeepsPointsAndNumbersTogether() {
        for (seed in gateSeeds) randomDay(seed, gateSteps)
    }

    /**
     * Was RED (fixed 2026-12-06, fix/sync-pending-keeps-local-change: a pending item keeps what both sides had, the import
     * keeps a part changed here and brings a part both changed as a copy). A real bug (long run 2026-12-05, seed 7 of 300 via the full database; cut to its shortest
     * list via a tour). Invariant 1: the browser renames „Plan 1“ to „Plan 2“; the phone's pass pulls it while a tour starts
     * (the import waits for the tour's end – the link is pending); during the tour the user renames the route on the phone to
     * „Tour 4“; after the tour the pass skips the route in its export (`links.isPending(id)` → continue) and the import
     * renames it to „Plan 2“ – the phone user's „Tour 4“ is silently gone, no copy (a conflict must keep both versions).
     */
    @Test fun aRenameOnThePhoneWhileABrowserChangeWaitsForTheTourEndStaysAndTheBrowsersNameComesAsACopy() =
        day(0L, Step(Op.BROWSER_NEW), Step(Op.SETTLE), Step(Op.BROWSER_RENAME), Step(Op.BROWSER_SYNC), Step(Op.PHONE_SYNC_TOUR_STARTS),
            Step(Op.PHONE_RENAME), Step(Op.PHONE_RECORD), Step(Op.SETTLE)).also { assertEquals(listOf("Plan 2 (Kopie)", "Tour 4"), p.db.listTours().filter { RouteItems.synced(it) }.map { it.name + (if (it.favourite) " ★" else "") }.sorted()) }

    /**
     * Was RED (fixed 2026-12-06) – the same bug by a full database (long run seed 7): the import of the browser's rename fails (reported, pending,
     * tried again next pass); the user renames the route on the phone; the next pass overwrites it with the browser's name.
     */
    @Test fun aRenameOnThePhoneAfterAFailedImportStaysAndTheBrowsersNameComesAsACopy() =
        day(0L, Step(Op.BROWSER_NEW), Step(Op.SETTLE), Step(Op.BROWSER_RENAME), Step(Op.BROWSER_SYNC), Step(Op.DB_FULL),
            Step(Op.PHONE_RENAME), Step(Op.SETTLE)).also { assertEquals(listOf("Plan 2 (Kopie)", "Tour 3"), p.db.listTours().filter { RouteItems.synced(it) }.map { it.name + (if (it.favourite) " ★" else "") }.sorted()) }

    /**
     * Was RED (fixed 2026-12-06: the phone's name stays, the star comes in) – the same bug, where the browser only starred the route (long run seeds 92, 298, cut to 7 steps): the star waits for
     * the tour's end, the phone renames the route during the tour, and the import puts the old name back (with the star).
     */
    @Test fun aStarFromTheBrowserDuringATourKeepsTheRenameOnThePhone() =
        day(0L, Step(Op.PHONE_NEW), Step(Op.SETTLE), Step(Op.BROWSER_STAR), Step(Op.BROWSER_SYNC), Step(Op.PHONE_SYNC_TOUR_STARTS),
            Step(Op.PHONE_RENAME)).also { assertEquals(listOf("Tour 3 ★"), p.db.listTours().filter { RouteItems.synced(it) }.map { it.name + (if (it.favourite) " ★" else "") }.sorted()) }

    /**
     * Was RED (long run 2026-12-06 without MAILBOX_LOST, seed 273 cut to 7 steps): the browser moves the points of „Tour 1“, the
     * phone pulls it while a tour starts, the user renames the route on the phone to „Tour 4“. A merge field by field („Tour 4“
     * with the browser's points) is a version neither side made – the phone's „Tour 4“ with its points was gone. Both changed
     * the route: the phone's stays, the browser's comes in as „Tour 1 (Kopie)“.
     */
    @Test fun aRenameOnThePhoneWhileABrowserEditWaitsStaysAndTheBrowsersEditComesAsACopy() =
        day(0L, Step(Op.PHONE_EDIT), Step(Op.PHONE_SYNC), Step(Op.BROWSER_SYNC), Step(Op.BROWSER_EDIT), Step(Op.BROWSER_SYNC),
            Step(Op.PHONE_SYNC_TOUR_STARTS), Step(Op.PHONE_RENAME))
            .also { assertEquals(listOf("Tour 1 (Kopie)", "Tour 4"), p.db.listTours().filter { RouteItems.synced(it) && it.deletedMs == null }.map { it.name }.sorted()) }

    /**
     * Was RED (fixed 2026-12-06: the phone's change stays and goes back to the browser) – bug A's last form (long run 2026-12-06 without MAILBOX_LOST, seeds 48, 52, 92, 273 of 300; seed 48 cut to 7
     * steps): the browser deletes „Tour 1“; the phone pulls the delete while a tour starts (pending); during the tour the
     * user renames the route on the phone to „Tour 3“; after the tour the import bins it – the change made on the phone is in
     * the recycle bin and the browser never sees it (an edit the deleting side never saw must win over the delete).
     */
    @Test fun aRenameOnThePhoneWhileABrowserDeleteWaitsStaysAndGoesBackToTheBrowser() =
        day(0L, Step(Op.PHONE_RENAME), Step(Op.PHONE_SYNC), Step(Op.BROWSER_SYNC), Step(Op.BROWSER_DELETE), Step(Op.BROWSER_SYNC),
            Step(Op.PHONE_SYNC_TOUR_STARTS), Step(Op.PHONE_RENAME))
            .also { assertEquals(listOf("Tour 3"), p.db.listTours().filter { RouteItems.synced(it) && it.deletedMs == null }.map { it.name }) }

    /**
     * RED – a real bug (long run with the mailbox's history lost, seed 6 of 500, cut to 7 steps). Invariant 1: the browser
     * saves and deletes a plan, the phone saves „Tour 2“ and bins it before any pass; both sync (mailbox revisions 1–3, both
     * read up to 3); the phone restores „Tour 2“; the mailbox row is lost (idle purge, a reset database – [MemoryServer.purge]).
     * The phone's pass gets 404, claims the mailbox again, restarts its ledger and uploads hello + „Tour 2“ + … again: revisions
     * 1–3. The browser reads `since=3`, the page says revision 3 – not below its `since`, so [SyncRound.run] never sees that the
     * history was lost: it pulls nothing, ever, and „Tour 2“ never reaches the browser.
     */
    @Ignore("bug B, not tonight (captain 2026-12-05): red on test/random-steps-2-sync – docs/team/items/2026-12-05-sync-restart-of-the-mailbox-goes-unnoticed.md")
    @Test fun red_afterTheMailboxLostItsHistoryARouteOfThePhoneNeverReachesTheBrowser() =
        day(0L, Step(Op.BROWSER_RENAME), Step(Op.BROWSER_DELETE), Step(Op.PHONE_NEW), Step(Op.PHONE_BIN), Step(Op.SETTLE),
            Step(Op.PHONE_RESTORE), Step(Op.MAILBOX_LOST))

    /**
     * RED – the same undetected restart from the browser's side (long run seeds 2 and 4 of 500, cut to 4 steps): the browser
     * saves a plan and syncs first (its `since` stays 0 – a round reads before it writes, its own writes never move `since`);
     * the mailbox is lost; the browser deletes the plan. The phone's pass claims the mailbox anew (hello = revision 1); the
     * browser reads from 0, sees revision 1 ≥ 0 – no restart – and pushes its delete on base 2: 409 every round, for ever
     * (the plan and the browser's hello are never uploaded again either). „settle“ never ends.
     */
    @Ignore("bug B, not tonight (captain 2026-12-05): red on test/random-steps-2-sync – docs/team/items/2026-12-05-sync-restart-of-the-mailbox-goes-unnoticed.md")
    @Test fun red_afterTheMailboxLostItsHistoryABrowserChangeIsRefusedForEver() =
        day(0L, Step(Op.BROWSER_NEW), Step(Op.BROWSER_SYNC), Step(Op.MAILBOX_LOST), Step(Op.BROWSER_DELETE))

    /**
     * RED – the same undetected restart, losing an edit (long run seed 94 of 500, cut to 4 steps): both in step (revision 3);
     * the mailbox is lost; the phone moves the points of „Plan 1“ while the browser deletes it. The phone claims anew and
     * uploads hello + its edit + … again (revisions 1–3); the browser, not seeing the restart, writes its delete on base 3 – the
     * revision number of the OLD history, which the new one happens to have for that item – and the compare-and-set takes it:
     * the delete wins over an edit the browser never saw (the merge rule says the edit wins), the phone bins its own edit.
     */
    @Ignore("bug B, not tonight (captain 2026-12-05): red on test/random-steps-2-sync – docs/team/items/2026-12-05-sync-restart-of-the-mailbox-goes-unnoticed.md")
    @Test fun red_afterTheMailboxLostItsHistoryAStaleDeleteBeatsAnUnseenEdit() =
        day(0L, Step(Op.BROWSER_NEW), Step(Op.SETTLE), Step(Op.MAILBOX_LOST), Step(Op.CONFLICT, 168, 690))

    /** The long run, off in the gate (see the class comment). */
    @Test fun manySeededDaysOfSync() {
        assumeTrue("the long run: ONPATH_RANDOM_LONG=true", System.getenv("ONPATH_RANDOM_LONG") == "true")
        val seeds = System.getenv("ONPATH_RANDOM_SEEDS")?.split("-")?.let { (f, t) -> f.toLong()..t.toLong() } ?: 1L..300L
        val steps = System.getenv("ONPATH_RANDOM_STEPS")?.toInt() ?: 80
        val failed = ArrayList<String>()
        val t0 = System.nanoTime()
        for (seed in seeds) {
            runCatching { randomDay(seed, steps) }.exceptionOrNull()?.let {
                failed += "seed $seed: " + (if (done.any { s -> s.op == Op.MAILBOX_LOST }) "[after MAILBOX_LOST] " else "") + it.message?.lineSequence()?.take(3)?.joinToString(" | ")
            }
        }
        val s = (System.nanoTime() - t0) / 1_000_000_000.0
        println("SyncRandomSteps long run: ${seeds.count()} seeds × $steps steps in ${"%.1f".format(s)} s, ${failed.size} failed")
        failed.forEach { println("  $it") }
        if (failed.isNotEmpty()) throw AssertionError("${failed.size} of ${seeds.count()} days failed:\n" + failed.joinToString("\n"))
    }

    /**
     * Cuts a failing seed to its shortest step list (a tool, off in the gate): `ONPATH_RANDOM_SHRINK=<seed>` (+ the long run's
     * `ONPATH_RANDOM_STEPS`); prints the list that still fails with the same first words.
     */
    @Test fun shrinkASeed() {
        val seed = System.getenv("ONPATH_RANDOM_SHRINK")?.toLongOrNull()
        assumeTrue("the shrinker: ONPATH_RANDOM_SHRINK=<seed>", seed != null)
        val n = System.getenv("ONPATH_RANDOM_STEPS")?.toInt() ?: 80
        val rnd = Random(seed!!)
        var steps = List(n) { draw(rnd) }
        fun sig(l: List<Step>): String? = runCatching { day(seed, *l.toTypedArray()) }.exceptionOrNull()?.message?.take(28)
        val want = sig(steps) ?: return println("shrink $seed: passes")
        var changed = true
        while (changed) {
            changed = false
            var i = 0
            while (i < steps.size) {
                val t = steps.filterIndexed { k, _ -> k != i }
                if (sig(t) == want) { steps = t; changed = true } else i++
            }
        }
        println("shrink $seed: «$want» in ${steps.size} steps:\n  " + steps.joinToString(", "))
        trace = true
        println(runCatching { day(seed, *steps.toTypedArray()) }.exceptionOrNull()?.message)
        trace = false
    }

    // ======================================================================================================================
    // the world
    // ======================================================================================================================

    private val secret = ByteArray(32) { (it * 5 + 11).toByte() }
    private val keys = SyncKeys(secret)
    private var server = MemoryServer()
    private var clock = 1_793_000_000_000L
    private var dir = File(".")
    private var bytes = Random(0)

    /** Who stands at the mailbox's door. */
    enum class Side { PHONE, BROWSER }

    private var phoneOffUntil = -1
    private var browserOffUntil = -1
    /** The next write the mailbox stores answers nothing (its answer lost on the way back). */
    private var cutNext = false
    /** Successful reads at the door in this step, per side. */
    private val reads = HashMap<Side, Int>()

    private inner class Door(val side: Side, k: SyncKeys) : Mailbox {
        private val inner = server.box(k)
        private fun off() = done.size <= (if (side == Side.PHONE) phoneOffUntil else browserOffUntil)
        private val offline get() = Mailbox.Reply(Mailbox.Reply.OFFLINE)
        override fun claim() = if (off()) offline else inner.claim()
        override fun read(since: Long) = if (off()) offline else inner.read(since).also { if (it.status == 200) reads.merge(side, 1, Int::plus) }
        override fun write(id: String, base: Long, blob: ByteArray): Mailbox.Reply {
            if (off()) return offline
            val r = inner.write(id, base, blob)
            if (cutNext && r.status == 200) { cutNext = false; return offline }
            return r
        }
        override fun end() = if (off()) offline else inner.end()
    }

    /** The phone app's process: the tables, the sync files, the pass – everything read from disk when it starts. */
    private inner class PhoneApp {
        val db = JdbcTours(File(dir, "onpath.db").path)
        val store = JdbcTourStore(db, { clock })
        val files = SyncFiles(File(dir, "sync"))
        val pass = PlanSyncPass(files, store, { Door(Side.PHONE, it) }, { n -> bytes.nextBytes(n) }, { clock }, "Pixel 8",
            { if (it == SyncItem.TRACK) "Track" else "Route" }, AesGcm, copyLabel = " (Kopie)")
        fun close() = db.close()
    }

    private var phone: PhoneApp? = null
    private val p get() = phone!!
    private var recording = false
    private var recordingId = -1L
    private val recordingNames = HashSet<String>()

    private val web = SyncFormat.newDevice(ByteArray(8) { 9 })
    private var browser = SyncLedger.empty()
    private var nonce = 0
    private fun browserRound() = SyncRound(keys, Door(Side.BROWSER, keys), { ByteArray(12) { (nonce++).toByte() }.also { nonce += 7 } }).run(browser)

    @After fun close() { runCatching { phone?.close() } }

    // ---------------- the fake router: a fixed line and numbers for given points ----------------

    private fun routeLine(pts: List<GeoPoint>): List<GeoPoint> = pts.zipWithNext { x, y ->
        listOf(x, GeoPoint((x.lat + y.lat) / 2 + 0.0003, (x.lon + y.lon) / 2))
    }.flatten() + pts.last()

    private fun numbersOf(pts: List<GeoPoint>): DoubleArray {
        val d = com.onpath.app.data.Geo.length(routeLine(pts))
        return doubleArrayOf(d, d / 50, d / 60, d / 1.1)
    }

    private fun stops(pts: List<GeoPoint>) = pts.map { GpxWaypoint(it.lat, it.lon, null) }

    /** What the phone's routing writes once it has routed a planned route (SyncedRouting's result, here at once). */
    private fun routeOnPhone(id: Long) {
        val t = p.db.getTour(id) ?: return
        if (t.kind != TourKind.PLANNED || t.deletedMs != null) return
        val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
        if (pts.size < 2) return
        val n = numbersOf(pts)
        p.db.replacePlanned(id, t.activity, t.sac, n[0], n[1], n[2], n[3], listOf(routeLine(pts).map { TrackPoint(it.lat, it.lon) }),
            t.waypoints, t.pinned, t.difficulty, anchors = t.anchors, trails = t.trails)
    }

    // ---------------- versions: every content a user made ----------------

    /** A version: a name + content a user made; [children] = edits / renames made while seeing it; [deletedBy] = deletes of it. */
    private class Ver(val step: Int, val by: String, val whileWaiting: Boolean = false) { var children = 0; val deletedBy = HashSet<String>() }
    private val versions = LinkedHashMap<String, Ver>()
    private var counter = 0

    /** Three points unique to version [v] (4 decimals: they pass the plan code unchanged). */
    private fun points(v: Int): List<GeoPoint> {
        val lat = 46.0 + v * 0.0013
        return listOf(GeoPoint(lat, 11.0), GeoPoint(lat + 0.004, 11.006 + (v % 5) * 0.001), GeoPoint(lat + 0.009 + (v % 11) * 0.0007, 11.013))
    }

    private fun norm(t: String?): String {
        var s = t ?: "?"
        while (true) {
            s = when {
                s.endsWith(SyncMerge.COPY) -> s.dropLast(SyncMerge.COPY.length)
                s.endsWith(" (Kopie)") -> s.dropLast(" (Kopie)".length)
                else -> return s
            }
        }
    }
    private fun ptsKey(pts: List<GeoPoint>) = pts.joinToString(";") { "%.5f,%.5f".format(it.lat, it.lon) }
    private fun planKey(title: String?, pts: List<GeoPoint>) = "P|${norm(title)}|${ptsKey(pts)}"
    private fun trackKey(title: String?) = "T|${norm(title)}"
    private fun keyOf(t: Tour) = if (t.kind == TourKind.PLANNED) planKey(t.name, t.waypoints.map { GeoPoint(it.lat, it.lon) }) else trackKey(t.name)
    private fun keyOf(i: SyncItem) = if (i.kind == SyncItem.PLAN) planKey(i.title, PlanCode.decode(i.plan ?: "")?.points.orEmpty()) else trackKey(i.title)

    private fun made(key: String, parent: String?, by: String, whileWaiting: Boolean = false) {
        if (key in versions) fail("test: version $key made twice")
        versions[key] = Ver(done.size, by, whileWaiting)
        parent?.let { versions[it]?.children = (versions[it]?.children ?: 0) + 1 }
    }
    private fun deleted(key: String, by: String) { versions[key]?.deletedBy?.add(by) }
    private fun heads() = versions.filterValues { it.children == 0 && it.deletedBy.isEmpty() }.keys

    // ======================================================================================================================
    // one day
    // ======================================================================================================================

    private val done = ArrayList<Step>()
    private var seedNow = 0L
    /** Phone rows of routes / tracks seen so far; [emptied] = the ones the user deleted for good. */
    private val rows = HashSet<Long>()
    private val emptied = HashSet<Long>()
    private var browserIds: Set<String> = emptySet()
    private var errorsBefore = 0
    /** An injected full database left a route half written; the next good pass writes it whole. */
    private var dbFault = false
    private var settles = 0
    /** Prints both sides after every step (the shrinker's replay). */
    private var trace = false
    /** Changes from the other side pulled by an earlier pass still wait to come in (a tour, a full database). */
    private var waiting = false

    fun randomDay(seed: Long, n: Int) {
        val rnd = Random(seed)
        begin(seed)
        repeat(n) { run(draw(rnd)) }
        run(Step(Op.SETTLE))
        finish()
    }

    /** The day [steps] replays (a red case cut to its shortest list); it ends with a settle. */
    fun day(seed: Long, vararg steps: Step) {
        begin(seed)
        steps.forEach { run(it) }
        if (steps.lastOrNull()?.op != Op.SETTLE) run(Step(Op.SETTLE))
        finish()
    }

    private fun begin(seed: Long) {
        runCatching { phone?.close() }
        seedNow = seed
        dir = File(tmp.root, "day-$seed-${System.nanoTime()}").also { it.mkdirs() }
        server = MemoryServer()
        clock = 1_793_000_000_000L
        bytes = Random(seed * 7919 + 1)
        phoneOffUntil = -1; browserOffUntil = -1; cutNext = false
        recording = false; recordingId = -1L; recordingNames.clear()
        versions.clear(); counter = 0; done.clear(); rows.clear(); emptied.clear(); dbFault = false; settles = 0
        SyncFiles(File(dir, "sync")).savePairing(secret, clock)
        phone = PhoneApp()
        browser = SyncLedger.empty()
        browser.hello(web, "Firefox", clock, SyncItem.ROLE_BROWSER)
        browserIds = emptySet()
        Problems.clear(); errorsBefore = 0
    }

    private fun finish() {
        println("sync day $seedNow: ${done.size} steps ${done.groupingBy { it.op }.eachCount()}; versions ${versions.size}, " +
            "heads ${heads().size}, phone live ${p.db.listTours().count { RouteItems.synced(it) }}, bin ${p.db.listDeleted().size}, " +
            "browser ${browser.plans().size + browser.tracks().size}, settles $settles")
    }

    private fun draw(rnd: Random): Step {
        val w = LinkedHashMap<Op, Int>()
        w[Op.PHONE_NEW] = 4; w[Op.PHONE_EDIT] = 3; w[Op.PHONE_RENAME] = 3; w[Op.PHONE_STAR] = 2; w[Op.PHONE_BIN] = 2
        w[Op.PHONE_RESTORE] = 1; w[Op.PHONE_EMPTY_BIN] = 1; w[Op.PHONE_IMPORT] = 1; w[Op.PHONE_RECORD] = 1
        w[Op.PHONE_SYNC] = 8; w[Op.PHONE_SYNC_TOUR_STARTS] = 1
        w[Op.BROWSER_NEW] = 4; w[Op.BROWSER_EDIT] = 3; w[Op.BROWSER_RENAME] = 3; w[Op.BROWSER_STAR] = 2; w[Op.BROWSER_DELETE] = 2
        w[Op.BROWSER_SYNC] = 8; w[Op.CONFLICT] = 3
        w[Op.PHONE_OFFLINE] = 1; w[Op.BROWSER_OFFLINE] = 1; w[Op.BUSY] = 1; w[Op.FULL] = 1; w[Op.CUT] = 2; w[Op.MAILBOX_LOST] = 1; w[Op.DB_FULL] = 1
        w[Op.PHONE_RESTART] = 2; w[Op.BROWSER_RELOAD] = 1; w[Op.SETTLE] = 2
        // the long run can leave steps out (ONPATH_RANDOM_SKIP=MAILBOX_LOST,DB_FULL): to look past a known red case
        System.getenv("ONPATH_RANDOM_SKIP")?.split(",")?.filter { it.isNotBlank() }?.forEach { w[Op.valueOf(it.trim())] = 0 }
        var k = rnd.nextInt(w.values.sum())
        val op = w.entries.first { (_, n) -> (k < n).also { if (!it) k -= n } }.key
        return Step(op, rnd.nextInt(1000), rnd.nextInt(1000))
    }

    private fun where() = "seed $seedNow step ${done.size} ${done.last()} – steps: ${done.joinToString(", ")}"

    private fun run(s: Step) {
        done += s
        reads.clear()
        clock += 1_000 + (s.b % 5) * 60_000L
        val geplant = geplant()
        val browserView = browserView()
        waiting = p.files.links().pending.isNotEmpty()
        try {
            act(s)
        } catch (e: AssertionError) {
            throw AssertionError("${e.message}\n  at ${where()}", e)
        } catch (e: Throwable) {
            fail("an exception escaped: $e\n${e.stackTrace.take(12).joinToString("\n") { "    at $it" }}\n  at ${where()}")
        }
        if (trace) println("after ${done.size} $s:\n  phone live " + live().map { "#${it.id} ${it.name} ★${it.favourite} ${it.uuid}->${p.files.links().itemOf(it.uuid)?.take(6)}" } +
            "\n  phone bin " + binned().map { "#${it.id} ${it.name} ${it.uuid}->${p.files.links().itemOf(it.uuid)?.take(6)}" } +
            "\n  pending ${p.files.links().pending.map { it.take(6) }}, phone outbox ${p.files.ledger().outbox().map { "${it.item.id.take(6)}:${it.item.title}${if (it.item.deleted) "†" else ""}" }}" +
            "\n  browser " + browser.entries.values.filter { it.item.isUserItem }.map { "${it.item.id.take(6)}:${it.item.title}${if (it.item.deleted) "†" else ""} r${it.rev}${if (it.dirty) "*" else ""}" })
        verify(s, geplant, browserView)
    }

    // ---------------- the phone's tables as the user sees them ----------------

    private fun synced() = (p.db.listTours() + p.db.listDeleted()).filter { (it.kind == TourKind.PLANNED || it.kind == TourKind.IMPORTED) && !it.draft && it.state == "done" }
    private fun live() = p.db.listTours().filter { (it.kind == TourKind.PLANNED || it.kind == TourKind.IMPORTED) && !it.draft && it.state == "done" }
    private fun binned() = p.db.listDeleted().filter { it.kind == TourKind.PLANNED || it.kind == TourKind.IMPORTED }

    /** „Geplant“: live saved planned routes with everything the list shows and the line. */
    private fun geplant(): Map<Long, String> = p.db.listTours().filter { it.kind == TourKind.PLANNED && !it.draft }.associate { t ->
        t.id to "${t.name} ★${t.favourite} ${ptsKey(t.waypoints.map { GeoPoint(it.lat, it.lon) })} " +
            "${t.distanceM.toLong()}/${t.ascentM.toLong()}/${t.durationS.toLong()} line ${p.db.loadSegments(t.id).flatten().size}"
    }

    private fun browserLive() = browser.plans() + browser.tracks()
    private fun browserView(): Map<String, String> = browserLive().associate { it.id to "${it.title} ★${it.favourite} ${it.plan ?: it.track}" }

    private fun pick(list: List<Tour>, a: Int) = list.sortedBy { it.id }.let { if (it.isEmpty()) null else it[a % it.size] }
    private fun pickItem(list: List<SyncItem>, a: Int) = list.sortedBy { it.id }.let { if (it.isEmpty()) null else it[a % it.size] }

    // ======================================================================================================================
    // what a step does
    // ======================================================================================================================

    private fun act(s: Step) {
        val (a, b) = s.a to s.b
        when (s.op) {
            Op.PHONE_NEW -> phoneNew()
            Op.PHONE_EDIT -> pick(live().filter { it.kind == TourKind.PLANNED }, a)?.let(::phoneEdit) ?: phoneNew()
            Op.PHONE_RENAME -> pick(live(), a)?.let(::phoneRename) ?: phoneNew()
            Op.PHONE_STAR -> pick(live(), a)?.let { p.db.setFavourite(it.id, !it.favourite) }
            Op.PHONE_BIN -> pick(live(), a)?.let(::phoneBin)
            Op.PHONE_RESTORE -> pick(binned(), a)?.let(::phoneRestore)
            Op.PHONE_EMPTY_BIN -> pick(binned(), a)?.let { p.db.deleteTour(it.id); emptied += it.id; deleted(keyOf(it), "phone") }
            Op.PHONE_IMPORT -> phoneImport()
            Op.PHONE_RECORD -> if (recording) endRecording() else startRecording()
            Op.PHONE_SYNC -> if (!recording) phonePass()
            Op.PHONE_SYNC_TOUR_STARTS -> if (!recording) {
                // a tour starts while the pass runs: the round is done, the import waits for the tour's end
                phonePass { true }
                startRecording()
            }
            Op.BROWSER_NEW -> browserNew()
            Op.BROWSER_EDIT -> pickItem(browser.plans(), a)?.let(::browserEdit) ?: browserNew()
            Op.BROWSER_RENAME -> pickItem(browserLive(), a)?.let(::browserRename) ?: browserNew()
            Op.BROWSER_STAR -> pickItem(browserLive(), a)?.let { browser.setFavourite(it.id, !(it.favourite ?: false), clock, web) }
            Op.BROWSER_DELETE -> pickItem(browserLive(), a)?.let(::browserDelete)
            Op.BROWSER_SYNC -> browserRound()
            Op.CONFLICT -> conflict(a, b)
            Op.PHONE_OFFLINE -> phoneOffUntil = done.size + 1 + a % 6
            Op.BROWSER_OFFLINE -> browserOffUntil = done.size + 1 + a % 6
            Op.BUSY -> { server.failNext = 1 + a % 3; server.failStatus = listOf(429, 500, 503)[b % 3]; server.failRetryAfterS = 60 }
            Op.FULL -> { server.failNext = 1 + a % 4; server.failStatus = 507; server.failRetryAfterS = 0 }
            Op.CUT -> cutNext = true
            Op.MAILBOX_LOST -> server.purge(keys) // the row gone (idle purge, a reset database): both sides start over (M4)
            Op.DB_FULL -> if (!recording) {
                p.db.failWrites = 1 + a % 3
                try { phonePass(route = false) } finally { p.db.failWrites = 0 }
                dbFault = true
            }
            Op.PHONE_RESTART -> { p.close(); phone = PhoneApp() }
            Op.BROWSER_RELOAD -> browser = SyncLedger.read(browser.write())
            Op.SETTLE -> settle()
        }
    }

    private fun phoneNew() {
        val v = ++counter
        val pts = points(v)
        val n = numbersOf(pts)
        val name = "Tour $v"
        p.db.insertTour(TourKind.PLANNED, name, Activity.HIKE.name, 2, listOf(routeLine(pts).map { TrackPoint(it.lat, it.lon) }), stops(pts),
            distance = n[0], uuid = "u-$seedNow-$v", createdMs = clock, ascent = n[1], descent = n[2], duration = n[3])
        made(planKey(name, pts), null, "phone")
    }

    /** Save on the phone after moving the route's points (overwrites the saved route, routed). */
    private fun phoneEdit(t: Tour) {
        val parent = keyOf(t)
        val v = ++counter
        val pts = points(v)
        val n = numbersOf(pts)
        if (!p.db.replacePlanned(t.id, t.activity, t.sac, n[0], n[1], n[2], n[3], listOf(routeLine(pts).map { TrackPoint(it.lat, it.lon) }),
                stops(pts), emptySet(), t.difficulty, anchors = emptyMap(), trails = t.trails)) fail("test: replacePlanned refused ${t.name}")
        made(planKey(t.name, pts), parent.takeIf { it in versions }, "phone", waits(t))
    }

    private fun phoneRename(t: Tour) {
        val parent = keyOf(t)
        val name = (if (t.kind == TourKind.PLANNED) "Tour " else "GPX ") + "${++counter}"
        p.db.rename(t.id, name)
        made(if (t.kind == TourKind.PLANNED) planKey(name, t.waypoints.map { GeoPoint(it.lat, it.lon) }) else trackKey(name),
            parent.takeIf { it in versions }, "phone", waits(t))
    }

    /** A change from the browser to this route waits to come in (pulled, not yet in the tables). */
    private fun waits(t: Tour) = p.files.links().let { l -> l.itemOf(t.uuid)?.let(l::isPending) == true }

    private fun phoneBin(t: Tour) { p.db.setDeleted(t.id, clock); deleted(keyOf(t), "phone") }

    /**
     * Restored from the recycle bin: undoes the phone's own delete, and a delete from the browser only when the phone has
     * seen it (its tombstone is in the phone's ledger – the restore is a save on top of it); a browser delete the phone has
     * not pulled yet still comes and wins (a bin + restore before any pass is no change at all).
     */
    private fun phoneRestore(t: Tour) {
        p.db.setDeleted(t.id, null)
        val v = versions[keyOf(t)] ?: return
        v.deletedBy.remove("phone")
        val seen = p.files.links().itemOf(t.uuid)?.let { p.files.ledger().get(it) }?.deleted == true
        if (seen) v.deletedBy.remove("browser")
    }

    private fun phoneImport() {
        val v = ++counter
        val lat = 47.0 + v * 0.0013
        val segs = listOf((0..5).map { TrackPoint(lat + it * 0.0011, 10.0 + it * 0.0009, 500.0 + it * 7) })
        val st = TimeEstimate.trackStats(segs, Activity.MTB, Factors())
        val name = "GPX $v"
        p.db.insertTour(TourKind.IMPORTED, name, Activity.MTB.name, 2, segs, distance = st.distanceM, uuid = "u-$seedNow-$v", createdMs = clock,
            ascent = st.ascentM, descent = st.descentM, duration = st.durationS)
        made(trackKey(name), null, "phone")
    }

    private fun startRecording() {
        val name = "Aufzeichnung ${++counter}"
        recordingNames += name
        recordingId = p.db.insertTour(TourKind.RECORDED, name, Activity.HIKE.name, 2, state = "active", uuid = "rec-$seedNow-$counter", createdMs = clock)
        recording = true
    }

    private fun endRecording() {
        val lat = 48.0 + counter * 0.001
        listOf(0, 1, 2).forEach { p.db.appendPoint(recordingId, it, 0, TrackPoint(lat + it * 0.001, 9.0, null, clock + it)) }
        p.db.updateStats(recordingId, 220.0, 0.0, 0.0, 300.0, "done")
        recording = false
    }

    /** One pass of the phone ([PlanSync.run]: the full pass, then the routing of what it brought). */
    private fun phonePass(route: Boolean = true, touring: () -> Boolean = { recording }): SyncPassResult {
        val r = p.pass.run(touring) ?: throw AssertionError("4: the pairing is gone (the phone is no longer paired)")
        if (route) r.toRoute.forEach(::routeOnPhone)
        if (route && r.failed == 0 && p.files.links().pending.isEmpty()) dbFault = false
        return r
    }

    private fun browserNew() {
        val v = ++counter
        val pts = points(v)
        val name = "Plan $v"
        browser.save(SyncFormat.newId(bytes.nextBytes(SyncFormat.ID_BYTES)), code(pts), name, clock, web)
        made(planKey(name, pts), null, "browser")
    }

    private fun code(pts: List<GeoPoint>) = PlanCode.encode(SharedPlan(pts, Activity.HIKE, 2))

    private fun browserEdit(i: SyncItem) {
        val parent = keyOf(i)
        val v = ++counter
        val pts = points(v)
        browser.save(i.id, code(pts), i.title, clock, web)
        made(planKey(i.title, pts), parent.takeIf { it in versions }, "browser")
    }

    private fun browserRename(i: SyncItem) {
        val parent = keyOf(i)
        val name = (if (i.kind == SyncItem.PLAN) "Plan " else "GPX ") + "${++counter}"
        browser.rename(i.id, name, clock, web)
        made(if (i.kind == SyncItem.PLAN) planKey(name, PlanCode.decode(i.plan!!)!!.points) else trackKey(name), parent.takeIf { it in versions }, "browser")
    }

    private fun browserDelete(i: SyncItem) { browser.delete(i.id, clock, web); deleted(keyOf(i), "browser") }

    /** Both change the same route before either syncs: a route both sides show alike. */
    private fun conflict(a: Int, b: Int) {
        val both = live().filter { t -> browserLive().any { keyOf(it) == keyOf(t) } }.sortedBy { it.id }
        if (both.isEmpty()) return
        val t = both[a % both.size]
        val i = browserLive().first { keyOf(it) == keyOf(t) }
        when ((a / 7) % 4) {
            0 -> if (t.kind == TourKind.PLANNED) phoneEdit(t) else phoneRename(t)
            1 -> phoneRename(t)
            2 -> phoneBin(t)
            else -> p.db.setFavourite(t.id, !t.favourite)
        }
        clock += 1_000
        when ((b / 7) % 4) {
            0 -> if (i.kind == SyncItem.PLAN) browserEdit(i) else browserRename(i)
            1 -> browserRename(i)
            2 -> browserDelete(i)
            else -> browser.setFavourite(i.id, !(i.favourite ?: false), clock, web)
        }
    }

    /** Faults off, the tour ended, both sides sync until nothing moves – then both must hold the same routes, every head. */
    private fun settle() {
        settles++
        phoneOffUntil = -1; browserOffUntil = -1; cutNext = false; server.failNext = 0
        if (recording) endRecording()
        var quiet = 0
        for (round in 1..12) {
            val r = phonePass()
            val w = browserRound()
            clock += 2_000
            if (trace) println("  settle round $round: phone ${r.outcome} changed ${r.toursChanged}, browser $w since ${browser.since}, browser outbox " +
                browser.outbox().map { "${it.item.kind}:${it.item.id.take(6)}:${it.item.title}${if (it.item.deleted) "†" else ""} base ${it.rev}" } +
                ", mailbox ${server.itemCount(keys)} items")
            val still = (r.outcome as? SyncRound.Outcome.Done)?.pushed != 0 || r.toursChanged || (w as? SyncRound.Outcome.Done)?.pushed != 0 ||
                browser.outbox().isNotEmpty() || p.files.ledger().outbox().isNotEmpty() || p.files.links().pending.isNotEmpty()
            if (r.outcome !is SyncRound.Outcome.Done || w !is SyncRound.Outcome.Done) fail("settle: a round failed with the faults off: phone ${r.outcome}, browser $w")
            quiet = if (still) 0 else quiet + 1
            if (quiet == 2) break
        }
        if (quiet < 2) fail("settle: still moving after 12 rounds – phone outbox ${p.files.ledger().outbox().map { it.item.title }}, " +
            "browser outbox ${browser.outbox().map { it.item.title }}, pending ${p.files.links().pending}")
        dbFault = false
        // both sides hold the same routes: name (copy marker as stored), content, star
        fun phoneRow(t: Tour) = "${keyOf(t)} title=${RouteItems.title(t, " (Kopie)")} ★${t.favourite}"
        fun webRow(i: SyncItem) = "${keyOf(i)} title=${i.title} ★${i.favourite ?: false}"
        val ph = live().map(::phoneRow).sorted()
        val wb = browserLive().map(::webRow).sorted()
        if (ph != wb) fail("1: after settling the sides differ –\n  phone only:   ${ph - wb.toSet()}\n  browser only: ${wb - ph.toSet()}")
        // no route twice
        val keys = live().map(::keyOf)
        // (the same name as shown, copy marker included, and the same content: a conflict's copy beside its original restored
        // from the recycle bin by the user is two routes the user tells apart)
        ph.groupingBy { it }.eachCount().filterValues { it > 1 }.takeIf { it.isNotEmpty() }?.let { fail("1: a route twice after settling: $it") }
        // every head is live on both sides
        val lost = heads() - keys.toSet()
        val note = if (lost.all { versions[it]?.whileWaiting == true }) " (made on the phone while a browser change waited – red_aRenameOnThePhone…)" else ""
        if (lost.isNotEmpty()) fail("1: a version nobody replaced or deleted is gone after settling$note: $lost\n  phone live: ${keys.sorted()}\n" +
            "  phone bin: ${binned().map(::keyOf)}\n  versions: ${versions.map { (k, v) -> "$k by ${v.by}@${v.step} children ${v.children} del ${v.deletedBy}" }}")
    }

    // ======================================================================================================================
    // the invariants after every step
    // ======================================================================================================================

    private val phoneUser = setOf(Op.PHONE_NEW, Op.PHONE_EDIT, Op.PHONE_RENAME, Op.PHONE_STAR, Op.PHONE_BIN, Op.PHONE_RESTORE, Op.PHONE_EMPTY_BIN, Op.CONFLICT)
    private val phoneSyncs = setOf(Op.PHONE_SYNC, Op.PHONE_SYNC_TOUR_STARTS, Op.DB_FULL, Op.SETTLE)
    private val browserUser = setOf(Op.BROWSER_NEW, Op.BROWSER_EDIT, Op.BROWSER_RENAME, Op.BROWSER_STAR, Op.BROWSER_DELETE, Op.CONFLICT)
    private val browserSyncs = setOf(Op.BROWSER_SYNC, Op.SETTLE)

    private fun check(ok: Boolean, msg: () -> String) { if (!ok) fail(msg() + "\n  at ${where()}") }

    private fun verify(s: Step, geplantBefore: Map<Long, String>, browserBefore: Map<String, String>) {
        val op = s.op
        // 4: the pairing is kept, nothing at ERROR (the injected full database says its own), recordings stay on the phone
        check(p.files.pairing() != null) { "4: the pairing is gone" }
        val errs = Problems.snapshot().filter { it.level >= Problems.Level.ERROR }
        val n = errs.sumOf { it.count }
        if (op == Op.DB_FULL) errorsBefore = n
        check(n == errorsBefore) { "4: reported at ERROR: ${errs.map { "${it.area}: ${it.message} ${it.detail?.take(300)}" }}" }
        val rec = browser.entries.values.map { it.item }.filter { it.title in recordingNames || norm(it.title) in recordingNames }
        check(rec.isEmpty()) { "4: a recorded tour reached the browser: ${rec.map { it.title }}" }

        // 1: no row lost on the phone, no item lost in the browser
        val all = (p.db.listTours() + p.db.listDeleted()).filter { it.kind == TourKind.PLANNED || it.kind == TourKind.IMPORTED }.map { it.id }.toSet()
        val gone = rows - emptied - all
        check(gone.isEmpty()) { "1: phone rows gone without the user emptying the recycle bin: $gone" }
        rows += all
        // (a live route stays in the ledger – live or as its tombstone; tombstones themselves go when the mailbox lost its
        // history: SyncLedger.restart uploads the live items again and forgets the deletes)
        val ids = browser.entries.keys
        check(ids.containsAll(browserIds)) { "1: routes gone from the browser's ledger (not even a tombstone): ${browserIds - ids}" }
        browserIds = browserLive().map { it.id }.toSet()

        // 2: „Geplant“ changes only by a save on the phone or a pass that read from the mailbox
        val g = geplant()
        val mayChange = op in phoneUser || (op in phoneSyncs && ((reads[Side.PHONE] ?: 0) > 0 || waiting))
        if (!mayChange) check(g == geplantBefore) { "2: „Geplant“ changed on $op (phone reads ${reads[Side.PHONE] ?: 0}, nothing waiting) –\n  before ${geplantBefore.values}\n  after  ${g.values}" }
        val bv = browserView()
        val browserMay = op in browserUser || op == Op.BROWSER_RELOAD || (op in browserSyncs && (reads[Side.BROWSER] ?: 0) > 0)
        if (!browserMay) check(bv == browserBefore) { "1: the browser's routes changed on $op –\n  before ${browserBefore.values}\n  after  ${bv.values}" }
        if (op == Op.BROWSER_RELOAD) check(bv == browserBefore) { "1: the browser's routes changed on a reload" }

        // 3: points and numbers stay together
        for (t in synced()) {
            if (!dbFault) check(keyOf(t) in versions) { "3: a route on the phone no user made (name of one, points of another?): ${keyOf(t)} (${t.name}, bin ${t.deletedMs != null})" }
            val line = p.db.loadSegments(t.id).flatten().map { GeoPoint(it.lat, it.lon) }
            if (t.kind == TourKind.PLANNED) {
                val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
                val routed = same(line, routeLine(pts)) && numbersOf(pts).let { n -> near(t.distanceM, n[0]) && near(t.ascentM, n[1]) && near(t.durationS, n[3]) }
                val waiting = same(line, pts) && t.distanceM == 0.0 && t.durationS == 0.0
                check(routed || waiting) { "3: „${t.name}“ has numbers / a line not of its points: ${t.distanceM.toLong()} m (its points: ${numbersOf(pts)[0].toLong()} m), " +
                    "line ${line.size} points (${if (same(line, pts)) "its points" else if (same(line, routeLine(pts))) "its route" else "ANOTHER line"})" }
            } else {
                val st = TimeEstimate.trackStats(p.db.loadSegments(t.id), Activity.MTB, Factors())
                check(near(t.distanceM, st.distanceM)) { "3: track „${t.name}“ has ${t.distanceM.toLong()} m, its line ${st.distanceM.toLong()} m" }
            }
        }
        if (!dbFault) for (i in browserLive()) check(keyOf(i) in versions) { "3: a route in the browser no user made: ${keyOf(i)} (${i.title})" }
    }

    private fun near(x: Double, y: Double) = abs(x - y) <= 1.0 + 1e-6 * abs(y)
    private fun same(x: List<GeoPoint>, y: List<GeoPoint>) = x.size == y.size && x.zip(y).all { (u, v) -> abs(u.lat - v.lat) < 2e-6 && abs(u.lon - v.lon) < 2e-6 }
}

/**
 * [TourStore] on the real tables ([JdbcTours]) – DbTourStore's calls, line for line (without the GPX backup, which
 * needs Android): planned routes and imported tracks, recycle bin included, drafts left out.
 */
class JdbcTourStore(private val db: JdbcTours, private val clock: () -> Long) : TourStore {
    override fun tours(): List<Tour> =
        (db.listTours() + db.listDeleted()).filter { (it.kind == TourKind.PLANNED || it.kind == TourKind.IMPORTED) && !it.draft }

    override fun segments(id: Long): List<List<TrackPoint>> = db.loadSegments(id)

    private fun lineOf(plan: PlanContent) = plan.line.map { s -> s.map { TrackPoint(it.lat, it.lon) } }

    override fun addPlan(name: String, plan: PlanContent): Tour {
        val n = plan.numbers
        val id = db.insertTour(TourKind.PLANNED, name, plan.activity.name, plan.sac, lineOf(plan), plan.stops, distance = n[0],
            createdMs = clock(), ascent = n[1], descent = n[2], duration = n[3], pinned = plan.pinned, days = plan.multiDay,
            anchors = plan.anchors, trails = plan.trails)
        return db.getTour(id) ?: error("planned route $id not found after saving")
    }

    override fun replacePlan(t: Tour, plan: PlanContent): Boolean {
        val n = plan.numbers
        return db.replacePlanned(t.id, plan.activity.name, plan.sac, n[0], n[1], n[2], n[3], lineOf(plan), plan.stops, plan.pinned,
            days = plan.multiDay, clearDays = plan.days == null, anchors = plan.anchors, trails = plan.trails)
    }

    private fun stats(track: TrackContent) = TimeEstimate.trackStats(track.segments, track.activity, Factors())

    override fun addTrack(name: String, track: TrackContent): Tour {
        val st = stats(track)
        val id = db.insertTour(TourKind.IMPORTED, name, track.activity.name, track.sac, track.segments, track.waypoints, distance = st.distanceM,
            createdMs = clock(), ascent = st.ascentM, descent = st.descentM, duration = st.durationS)
        return db.getTour(id) ?: error("imported track $id not found after saving")
    }

    /** TourDb.replaceImported (JdbcTours has no such statement: the same UPDATE + points here). */
    override fun replaceTrack(t: Tour, track: TrackContent): Boolean {
        if (db.failWrites > 0) { db.failWrites--; throw org.sqlite.SQLiteException("[SQLITE_FULL] database or disk is full", org.sqlite.SQLiteErrorCode.SQLITE_FULL) }
        val st = stats(track)
        val n = db.exec("UPDATE tours SET activity=?, sac=?, distance=?, ascent=?, descent=?, duration=?, waypoints=? WHERE id=? AND kind=? AND deleted_at IS NULL",
            track.activity.name, track.sac, st.distanceM, st.ascentM, st.descentM, st.durationS,
            com.onpath.app.data.TourJson.waypointsToJson(track.waypoints), t.id, TourKind.IMPORTED.name)
        if (n == 0) return false
        db.exec("DELETE FROM points WHERE tour_id=?", t.id)
        var seq = 0
        track.segments.forEachIndexed { seg, pts -> pts.forEach { db.appendPoint(t.id, seq++, seg, it) } }
        return true
    }

    override fun rename(t: Tour, name: String) = db.rename(t.id, name)
    override fun setFavourite(t: Tour, favourite: Boolean) { db.setFavourite(t.id, favourite) }
    override fun toBin(t: Tour) { db.setDeleted(t.id, clock()) }
    override fun fromBin(t: Tour) { db.setDeleted(t.id, null) }
}
