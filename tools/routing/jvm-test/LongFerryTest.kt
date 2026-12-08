import com.onpath.app.routing.*
import java.io.File

// A long ferry is taken like komoot does (owner 2026-12-08, GPX "von Norden nach Lübeck"): Enkhuizen ⇄ Stavoren over the
// IJsselmeer, 22.6 km by ferry (route=ferry bicycle=yes). With the upstream ferry cost 5.67 the bike profiles rode 109 km
// around the lake. Every activity class, both ways, the quays and 600 m inland; pass = ≤ 30 km and over the ferry.
//   KTTEST=tools/routing/jvm-test/LongFerryTest.kt RAW_TAP=1 run.sh <segmentsDir with E5_N50.rd5> <workDir>

class FakeCtx(private val dir: File) : android.content.Context() {
    override fun getApplicationContext(): android.content.Context = this
    override fun getFilesDir(): File = dir
    override fun getAssets(): android.content.res.AssetManager = android.content.res.AssetManager()
}

fun pt(s: String): GeoPoint { val (a, b) = s.split(","); return GeoPoint(a.toDouble(), b.toDouble()) }

fun main() {
    android.content.res.AssetManager.root = File("/home/user/onpath/app/src/main/assets")
    val files = File("/home/user/build/routing-test/kt-files").apply { deleteRecursively(); mkdirs() }
    val eng = BRouterEngine(FakeCtx(files), File("/home/user/build/routing-test/segments"))
    var messages: List<String?> = emptyList()
    RawTap.sink = { _, _, m -> messages = m }
    val cases = listOf(
        Triple("quays", "52.6993,5.2893", "52.8862,5.3600"),
        Triple("inland", "52.7030,5.2780", "52.8790,5.3700"),
    )
    var bad = 0
    for ((name, a, b) in cases) for ((from, to) in listOf(a to b, b to a)) {
        for (act in listOf(Activity.BIKE_TOURING, Activity.BIKE_TREKKING, Activity.MTB, Activity.HIKE)) {
            messages = emptyList()
            val line = try {
                val r = eng.route(listOf(pt(from), pt(to)), act, 3)
                val ferry = messages.filterNotNull().any { "route=ferry" in it.split(Regex("\\s+")) }
                val ok = ferry && r.distanceM <= 30_000
                if (!ok) bad++
                String.format("%s %6.1f km%s", if (ok) "ok  " else "BAD ", r.distanceM / 1000, if (ferry) "  over the ferry" else "  no ferry")
            } catch (e: RoutingException) { bad++; "BAD none " + e.message }
            println(String.format("%-7s %-15s %-13s %s", name, if (from == a) "Enkhuizen →" else "Stavoren →", act, line))
        }
    }
    // „Fähren meiden“ (MarkedTrails.NO_FERRIES): the same routes never take the ferry – round the lake (or none)
    val off = eng.withTrails(MarkedTrails.withFerriesAvoided(MarkedTrails.STANDARD, true))
    for ((name, a, b) in cases) for ((from, to) in listOf(a to b, b to a)) {
        for (act in listOf(Activity.BIKE_TOURING, Activity.BIKE_TREKKING, Activity.MTB, Activity.HIKE)) {
            messages = emptyList()
            val line = try {
                val r = off.route(listOf(pt(from), pt(to)), act, 3)
                val ferry = messages.filterNotNull().any { "route=ferry" in it.split(Regex("\\s+")) }
                if (ferry) bad++
                String.format("%s %6.1f km%s", if (!ferry) "ok  " else "BAD ", r.distanceM / 1000, if (ferry) "  over the ferry" else "  no ferry")
            } catch (e: RoutingException) { "ok   none (no way without the ferry)" }
            println(String.format("%-7s %-15s %-13s %s", "$name/avoid", if (from == a) "Enkhuizen →" else "Stavoren →", act, line))
        }
    }
    println(if (bad == 0) "LongFerryTest: every route takes the IJsselmeer ferry, none with „Fähren meiden“" else "LongFerryTest: $bad routes FAILED")
    if (bad > 0) kotlin.system.exitProcess(1)
}
