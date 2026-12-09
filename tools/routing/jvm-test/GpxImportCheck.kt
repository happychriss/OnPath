import com.onpath.app.data.Geo
import com.onpath.app.gpx.GpxParser
import com.onpath.app.gpx.SportType
import com.onpath.app.routing.*
import java.io.File

// The GPX import's test set (Chriss 2026-12-09: „auf jeder einzelnen Strecke prüfen“; captain: run it before every change
// to the import). Imports each *.gpx in GPX_DIR (default <repo>/external-docs – the owner's private sample tours, git-
// ignored; read only, nothing from them is printed but the file's name and numbers) exactly as app and planner do
// (TrackCorridor.thinned, the activity from the file's <type>, else Bike) and prints one line per tour:
//   points · follows % (track within 40 m of the plan's line) · longest stretch off the track (m) · legs without a route · s
// Rule (captain 2026-12-09): a day tour ≥ 99 % and no stretch > 200 m off the track, unless the map has no way there (the
// track's samples routed one by one detour – the planner shows that part in colour, honest); a line breaking it: „FAIL“.
//   GPX_DIR=<dir> KTTEST=$PWD/tools/routing/jvm-test/GpxImportCheck.kt JAVA_XMX=2g tools/routing/jvm-test/run.sh <segmentsDir>

class FakeCtx(private val dir: File) : android.content.Context() {
    override fun getApplicationContext(): android.content.Context = this
    override fun getFilesDir(): File = dir
    override fun getAssets(): android.content.res.AssetManager = android.content.res.AssetManager()
}

const val NEAR_M = 40.0
val DAY_TOUR_M = TrackCorridor.THIN_EXACT_UP_TO_M
const val MAX_OFF_M = 200.0
const val MIN_FOLLOWS = 99.0

fun main() {
    android.content.res.AssetManager.root = File("/home/user/onpath/app/src/main/assets")
    val files = File("/home/user/build/routing-test/kt-files").apply { deleteRecursively(); mkdirs() }
    val eng = BRouterEngine(FakeCtx(files), File("/home/user/build/routing-test/segments"))
    val dir = File(System.getenv("GPX_DIR") ?: "@JVMTEST_DIR@/../../../external-docs")
    val gpx = dir.listFiles { f -> f.name.endsWith(".gpx", ignoreCase = true) }?.sortedBy { it.name }.orEmpty()
    if (gpx.isEmpty()) { println("no *.gpx in $dir – nothing to check"); return }
    println("tour\tkm\tactivity\tpoints\tfollows%\tmax_off_m\tno_route\tseconds\tresult")
    var bad = 0
    for (f in gpx) {
        val data = GpxParser.parse(f.readBytes())
        val raw = data.allSegments.flatten().map { GeoPoint(it.lat, it.lon, it.ele) }
        if (raw.size < 2) { println("${f.name}\t-\t-\t-\t-\t-\t-\t-\tskipped (no line)"); continue }
        val pick0 = SportType.activityOf(data.lines.firstOrNull()?.type) ?: SportType.Pick(Activity.BIKE_TOURING)
        val pick = System.getenv("SAC")?.toIntOrNull()?.let { pick0.copy(sac = it) } ?: pick0
        val t0 = System.nanoTime()
        val r = try { TrackCorridor.thinned(raw, eng, pick.activity, pick.sac) } catch (e: Exception) {
            println("${f.name}\t-\t${pick.activity}\t-\t-\t-\t-\t-\tFAIL (${e.javaClass.simpleName}: ${e.message})"); bad++; continue
        }
        val secs = (System.nanoTime() - t0) / 1e9
        // the plan's line as the planner routes it: leg by leg between the route points
        val why = ArrayList<String>()
        val legs = r.points.zipWithNext().map { (a, b) ->
            try {
                val pts = eng.route(listOf(a, b), pick.activity, pick.sac).points
                // a leg of one point: both ends on the same spot of the way (a few metres apart) – routed, not missing
                if (pts.size >= 2) pts else if (Geo.distance(a, b) < 50.0) listOf(a, b) else { why += "${Geo.distance(a, b).toInt()} m: one point"; null }
            } catch (e: RoutingException) {
                why += "${Geo.distance(a, b).toInt()} m: ${e.message?.take(60)}"; null }
        }
        why.forEach { println("  no route ${f.name.take(12)} $it") }
        val line = legs.flatMap { it ?: emptyList() }
        val noRoute = legs.count { it == null }
        // along the track every 25 m: near the plan's line or not; the longest run of „not“ in metres
        val t = TrackToPlan.resample(raw, TrackToPlan.STEP_M)
        val along = Geo.cumulative(t)
        val cells = HashMap<Long, MutableList<Int>>() // the line's segments in 200 m cells: a sample checks only those near it
        fun key(p: GeoPoint) = (Math.floor(p.lat / 0.0018).toLong() shl 32) xor (Math.floor(p.lon / 0.0028).toLong() and 0xffffffffL)
        for (k in 0 until line.size - 1) for (q in listOf(line[k], line[k + 1])) cells.getOrPut(key(q)) { ArrayList() } += k
        val near = BooleanArray(t.size) { i ->
            val p = t[i]
            (-1..1).any { dy -> (-1..1).any { dx ->
                val q = GeoPoint(p.lat + dy * 0.0018, p.lon + dx * 0.0028)
                cells[key(q)]?.any { k -> Geo.distanceToLine(p.lat, p.lon, listOf(line[k], line[k + 1])) <= NEAR_M } == true
            } }
        }
        var inM = 0.0; var off = 0.0; var maxOff = 0.0; var offFrom = 0; var maxFrom = 0; var maxTo = 0
        for (k in 1 until t.size) {
            val d = along[k] - along[k - 1]
            if (near[k] && near[k - 1]) inM += d
            if (!near[k]) { if (off == 0.0) offFrom = k - 1; off += d; if (off > maxOff) { maxOff = off; maxFrom = offFrom; maxTo = k + 1 } } else off = 0.0
        }
        // the longest stretch beside the track: does the map have a way there at all? The track's own samples across it,
        // routed one after the other – a detour much longer than the track = no way the router may take (an honest case)
        var mapHasNoWay = false
        if (maxOff > MAX_OFF_M) {
            val a = maxFrom.coerceIn(0, t.lastIndex); val b = maxTo.coerceIn(0, t.lastIndex)
            // the track's own samples across it, routed one after the other: if even that line lies beside the track (or
            // detours), the map has no way along the track there – the planner shows that part in colour (honest)
            var viaTrack = 0.0; var apart = 0.0
            for (k in a until b) {
                val seg = try { eng.route(listOf(t[k], t[k + 1]), pick.activity, pick.sac).points } catch (e: RoutingException) {
                    if (System.getenv("DEBUG") != null && viaTrack < 3e6) println("    sample $k: ${e.message?.take(100)}"); null }
                if (seg == null || seg.size < 2) { viaTrack += 1e6; continue }
                viaTrack += Geo.length(seg)
                apart = maxOf(apart, (seg.maxOfOrNull { q -> Geo.distanceToLine(q.lat, q.lon, t.subList(a, b + 1)) } ?: 0.0))
            }
            mapHasNoWay = viaTrack > 1.5 * (along[b] - along[a]) + 100 || apart > NEAR_M
            println("  ${f.name.take(12)}: ${maxOff.toInt()} m beside the track; the track's samples routed one by one: ${viaTrack.toInt()} m for ${(along[b] - along[a]).toInt()} m, up to ${apart.toInt()} m from it" +
                if (mapHasNoWay) " – the map has no way along the track there" else " – a way exists: the plan should follow")
            if (System.getenv("DEBUG") != null) {
                var last = 0
                val ids = r.points.map { p -> (last..t.lastIndex).minBy { Geo.distance(t[it], p) + (it - last) * 0.01 }.also { last = it } }
                val k = ids.zipWithNext().indexOfFirst { (x, y) -> x <= (a + b) / 2 && (a + b) / 2 <= y }
                if (k >= 0) {
                    val (x, y) = ids[k] to ids[k + 1]; val l = legs[k] ?: emptyList()
                    val tr = (x..y).maxOf { Geo.distanceToLine(t[it].lat, t[it].lon, l) }
                    val rt = l.maxOf { q -> Geo.distanceToLine(q.lat, q.lon, t.subList(x, y + 1)) }
                    println("  leg $k: samples $x..$y (${(along[y] - along[x]).toInt()} m of track, ${Geo.length(l).toInt()} m route), track→route max ${tr.toInt()} m, route→track max ${rt.toInt()} m; point dist to track ${Geo.distance(r.points[k], t[x]).toInt()} / ${Geo.distance(r.points[k + 1], t[y]).toInt()} m")
                }
            }
        }
        val follows = if (along.last() > 0) 100.0 * inM / along.last() else 100.0
        val day = along.last() <= DAY_TOUR_M
        val ok = !day || ((follows >= MIN_FOLLOWS || mapHasNoWay) && (maxOff <= MAX_OFF_M || mapHasNoWay))
        if (!ok) bad++
        println("${f.name}\t${"%.1f".format(along.last() / 1000)}\t${pick.activity}${if (pick.activity == Activity.HIKE) " T" + pick.sac else ""}\t${r.points.size}\t${"%.1f".format(follows)}\t" +
            "${maxOff.toInt()}\t$noRoute\t${"%.0f".format(secs)}\t${if (ok) "ok" else "FAIL"}")
    }
    println(if (bad == 0) "all ok" else "FAILED: $bad")
}
