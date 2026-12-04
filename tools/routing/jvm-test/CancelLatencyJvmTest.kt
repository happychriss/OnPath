import com.onpath.app.routing.*
import java.io.File
import kotlin.system.exitProcess

// Rule 1 (docs/team/items/2026-12-04-route-not-ready.md): the user goes first at the router. How long does real BRouter
// take from the gate's cancel until the user's route has the lock, while a long background leg is searching?
// München → Verona by bike (~300 km, over the Brenner; needs E10_N45.rd5), cut at several moments of the search, pass/fail:
//   KTTEST=$PWD/tools/routing/jvm-test/CancelLatencyJvmTest.kt JAVA_XMX=512m tools/routing/jvm-test/run.sh ~/onpath-routing/segments
// Env: CUTS=<s,s,…> moments after the background start (default 1,3,6,10); LIMIT_MS (default 1000) = the pass line.
// Measured: the user request's own lock wait (BRouterEngine.lastLockWaitMs on its thread) and cancel → background ended.

class FakeCtx(private val dir: File) : android.content.Context() {
    override fun getApplicationContext(): android.content.Context = this
    override fun getFilesDir(): File = dir
    override fun getAssets(): android.content.res.AssetManager = android.content.res.AssetManager()
}

var failures = 0
fun check(ok: Boolean, what: String) { println((if (ok) "   ok   " else "   FAIL ") + what); if (!ok) failures++ }

fun main() {
    android.content.res.AssetManager.root = File("/home/user/onpath/app/src/main/assets")
    val files = File("/home/user/build/routing-test/kt-files").apply { deleteRecursively(); mkdirs() }
    val e = BRouterEngine(FakeCtx(files), File("/home/user/build/routing-test/segments"))
    val longLeg = listOf(GeoPoint(48.1374, 11.5755), GeoPoint(45.4384, 10.9916)) // München Marienplatz → Verona Arena
    // the user's short routes (Meran), a new pair each time so nothing comes from the engine's cache
    val user = listOf(
        listOf(GeoPoint(46.6713, 11.1525), GeoPoint(46.6800, 11.1600)),
        listOf(GeoPoint(46.6650, 11.1580), GeoPoint(46.6760, 11.1450)),
        listOf(GeoPoint(46.6700, 11.1400), GeoPoint(46.6620, 11.1650)),
        listOf(GeoPoint(46.6580, 11.1500), GeoPoint(46.6730, 11.1700)),
        listOf(GeoPoint(46.6690, 11.1620), GeoPoint(46.6600, 11.1420)),
    )
    val limit = System.getenv("LIMIT_MS")?.toLong() ?: 1_000L
    val cuts = (System.getenv("CUTS") ?: "1,3,6,10").split(',').map { it.trim().toLong() * 1000 }

    // the long leg alone first: how long it takes on this machine (the S10 needed ~4 min for a 280-km leg)
    val t0 = System.nanoTime()
    val whole = runCatching { e.route(longLeg, Activity.BIKE_TOURING, 2, RouteLimits(900_000, RouteCancel(), background = true)) }
    println("== the long leg alone: ${(System.nanoTime() - t0) / 1_000_000} ms, " +
        whole.fold({ "%.1f km".format(it.distanceM / 1000) }, { "failed: ${it.message}" }))

    for ((i, cut) in cuts.withIndex()) {
        val cancel = RouteCancel()
        val endedNs = java.util.concurrent.atomic.AtomicLong(0)
        val outcomeRef = java.util.concurrent.atomic.AtomicReference("?")
        // the goal moved a little each time: the engine's result cache must not answer the long leg at once
        val leg = listOf(longLeg[0], GeoPoint(longLeg[1].lat + 0.002 * (i + 1), longLeg[1].lon))
        val bg = Thread {
            outcomeRef.set(try { e.route(leg, Activity.BIKE_TOURING, 2, RouteLimits(900_000, cancel, background = true)); "finished" }
                catch (x: RoutingException) { "${x.kind}" })
            endedNs.set(System.nanoTime())
        }
        val start = System.nanoTime()
        bg.start()
        while (bg.isAlive && System.nanoTime() - start < cut * 1_000_000) Thread.sleep(20)
        if (!bg.isAlive) { println("== cut ${cut / 1000} s: the long leg ended before the cut (${outcomeRef.get()}) – no measurement"); continue }
        val progress = e.searchProgress(bg)
        val asked = System.nanoTime()
        val u = runCatching { e.route(user[i % user.size], Activity.HIKE, 2, RouteLimits(30_000)) }
        val lockWait = e.lastLockWaitMs()
        bg.join(60_000)
        val outcome = outcomeRef.get()
        val bgEndMs = if (endedNs.get() > 0) (endedNs.get() - asked) / 1_000_000 else -1
        println("== cut ${cut / 1000} s (search %s): user lock wait $lockWait ms, background ended $bgEndMs ms after the ask ($outcome), user route %s"
            .format(progress?.let { "%.0f %%".format(it * 100) } ?: "?", u.fold({ "%.1f km".format(it.distanceM / 1000) }, { "failed: ${it.message}" })))
        check(lockWait <= limit, "cut ${cut / 1000} s: the user's route got the router within $limit ms ($lockWait ms)")
        check(outcome == "CANCELLED" || outcome == "BUSY", "cut ${cut / 1000} s: the background leg gave way ($outcome)")
        Thread.sleep(RouterGate.QUIET_MS)
    }
    println(if (failures == 0) "PASS" else "FAIL: $failures")
    exitProcess(if (failures == 0) 0 else 1)
}
