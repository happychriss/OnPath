import com.onpath.app.routing.*
import com.onpath.app.domain.PlanGaps
import com.onpath.app.data.Geo
import com.onpath.app.time.Factors
import java.io.File
import kotlin.system.exitProcess

// A named point 30–150 m beside the way (a town's middle from the search as the start, Play test 2026-12-13) with real
// BRouter data (needs E5_N50.rd5), pass/fail: KTTEST=.../TownMiddleJvmTest.kt run.sh <segmentsDir>
// A grid of named starts over four town centres, by bike and on foot: the red line never says „① not reachable“ when the
// route starts on the nearest way, and „only by …“ / „from T…“ only when that really ends within 30 m of the point.

class FakeCtx(private val dir: File) : android.content.Context() {
    override fun getApplicationContext(): android.content.Context = this
    override fun getFilesDir(): File = dir
    override fun getAssets(): android.content.res.AssetManager = android.content.res.AssetManager()
}
fun main() {
    android.content.res.AssetManager.root = File("/home/user/onpath/app/src/main/assets")
    val files = File("/home/user/build/routing-test/kt-files").apply { deleteRecursively(); mkdirs() }
    val eng = BRouterEngine(FakeCtx(files), File("/home/user/build/routing-test/segments"))
    val towns = mapOf("Hilden" to GeoPoint(51.1687, 6.9306), "Haan" to GeoPoint(51.1930, 7.0130),
        "Langenfeld" to GeoPoint(51.1083, 6.9483), "Erkrath" to GeoPoint(51.2230, 6.9080))
    var failures = 0; var gaps = 0; var other = 0
    for ((act, sac) in listOf(Activity.BIKE_TOURING to 2, Activity.HIKE to 1)) for ((town, c) in towns) for (i in -8..8) for (j in -8..8) {
        val p = GeoPoint(c.lat + i * 0.0004, c.lon + j * 0.0006)
        val r = PlanResult.plan(eng, listOf(p, GeoPoint(c.lat + 0.02, c.lon + 0.02)), act, sac, emptySet(), setOf(0), Factors())
        val g = r.gaps.firstOrNull { it.index == 0 } ?: continue
        gaps++
        val reach = PlanReach.find(eng, g, act, sac)
        val text = PlanGaps.reachText(r.gaps, reach) ?: PlanGaps.text(r.gaps, act) { town }
        val endsAt = reach?.let { Geo.distance(it.way.last(), p) }
        if (reach != null) other++
        val ok = if (reach == null) g.distanceM < PlanGaps.FAR_M else reach.fix != PlanReach.Fix.None && endsAt!! < WaypointSnap.ON_WAY_M
        if (!ok) failures++
        if (!ok || gaps % 40 == 1 || reach != null) println("%s %s %d,%d: %.0f m beside the way – %s%s".format(if (ok) "ok  " else "FAIL", town, i, j, g.distanceM, text,
            if (endsAt == null) "" else " (ends %.0f m from it)".format(endsAt)))
    }
    println("$gaps named starts beside the way, $other reached by another profile")
    if (gaps < 50) { println("FAIL: too few cases – the data or the towns changed"); failures++ }
    println(if (failures == 0) "ALL OK" else "$failures FAILED")
    if (failures > 0) exitProcess(1)
}
