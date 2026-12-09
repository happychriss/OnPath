import com.onpath.app.data.Geo
import com.onpath.app.gpx.GpxParser
import com.onpath.app.routing.*
import java.io.File
import java.util.PriorityQueue

// Measurement only (Chriss 2026-12-08, „fewer plan points from a GPX, same route quality“): TrackToPlan.fit today (V0)
// against variants of its split rule on a real long track, with the real BRouter. Nothing here is product code.
//   GPX=<track.gpx> OUT=<dir> [VARIANTS=V0,V1,V2,V3,V4,V5,C,C150,F40,F150] KTTEST=$PWD/tools/routing/jvm-test/GpxReduceJvmTest.kt \
//   JAVA_XMX=2g tools/routing/jvm-test/run.sh <segmentsDir>
// Prints one TSV line per variant: points, follows %, extra km, calls, seconds; writes OUT/<variant>.tsv (the plan's
// legs as "leg<TAB>lat,lon;…" and the points) for the picture.

class FakeCtx(private val dir: File) : android.content.Context() {
    override fun getApplicationContext(): android.content.Context = this
    override fun getFilesDir(): File = dir
    override fun getAssets(): android.content.res.AssetManager = android.content.res.AssetManager()
}

const val DEV_M = 40.0
const val STEP = 25.0

class Params(val priority: Boolean, val minRunM: Double, val cleanup: Boolean, val ferry: Boolean, val cap: Int)

class Fit(val idx: List<Int>, val lines: Map<Pair<Int, Int>, List<GeoPoint>?>, val ferryLegs: Set<Pair<Int, Int>>, val calls: Int)

fun main() {
    android.content.res.AssetManager.root = File("/home/user/onpath/app/src/main/assets")
    val files = File("/home/user/build/routing-test/kt-files").apply { deleteRecursively(); mkdirs() }
    val eng = BRouterEngine(FakeCtx(files), File("/home/user/build/routing-test/segments"))
    val raw = GpxParser.parse(File(System.getenv("GPX")).readBytes()).allSegments.flatten().map { GeoPoint(it.lat, it.lon, it.ele) }
    val out = File(System.getenv("OUT") ?: "gpxreduce").apply { mkdirs() }
    val act = Activity.BIKE_TOURING
    val t = TrackToPlan.resample(raw, STEP)
    val along = Geo.cumulative(t)
    // the straight steps of the file (a ferry drawn as one line): their ends on the resampled track
    val rawAlong = Geo.cumulative(raw)
    val steps = raw.indices.drop(1).filter { rawAlong[it] - rawAlong[it - 1] > 1000.0 }.map { k ->
        fun at(m: Double) = along.indexOfFirst { it >= m - 1 }.coerceAtLeast(0)
        at(rawAlong[k - 1]) to at(rawAlong[k])
    }
    println("track: ${raw.size} points, ${"%.1f".format(along.last() / 1000)} km, ${t.size} samples, straight steps > 1 km: ${steps.map { "%.1f km".format((along[it.second] - along[it.first]) / 1000) }}")
    val cache = HashMap<Pair<Int, Int>, List<GeoPoint>?>()
    var totalCalls = 0
    fun route(i: Int, j: Int): List<GeoPoint>? = cache.getOrPut(i to j) {
        totalCalls++
        try { eng.route(listOf(t[i], t[j]), act, 3).points.takeIf { it.size >= 2 } } catch (e: RoutingException) { null }
    }
    val variants = (System.getenv("VARIANTS") ?: "V0,V1,V2,V3,V4,V5").split(',')
    println("variant\tpoints\tfollows%\textra_km\tcalls\tseconds")
    for (v in variants) {
        val t0 = System.nanoTime()
        val before = totalCalls
        val fit: Fit = if (v[0] in "CFG") {
            // the corridor import (core TrackCorridor, Package B): C = farthest reach (C150 = a 150 m corridor),
            // F40 / F150 = TrackToPlan.fit's points, then only the clean-up in that corridor (TrackCorridor.thinned)
            var calls = 0
            val corridor = v.drop(1).toDoubleOrNull()
            val log = { c: Int, b: Int -> calls = c; if (c % 500 == 0) println("$v: $c calls (budget $b) after ${(System.nanoTime() - t0) / 1_000_000_000} s") }
            // G<corridor>_<step km> = fixed steps, halving only where needed, then the clean-up
            val g = Regex("G(\\d+)_(\\d+)(?:_(\\d+))?").matchEntire(v)
            val r = if (g != null) TrackCorridor.fit(raw, eng, act, progress = log, corridorM = g.groupValues[1].toDouble(), stepM = g.groupValues[2].toDouble() * 1000,
                    exactM = g.groupValues[3].toDoubleOrNull() ?: TrackCorridor.EXACT_M)
                else if (v.startsWith("F")) TrackCorridor.thinned(raw, eng, act, corridorM = corridor ?: TrackToPlan.DEVIATION_M, progress = log)
                else TrackCorridor.fit(raw, eng, act, progress = log, corridorM = corridor)
            val idx = r.points.map { p -> (0 until t.size).minBy { Geo.distance(t[it], p) } }.distinct().sorted()
            println("$v: follows ${"%.1f".format(r.follows * 100)} % (its own measure), failed ${r.failedLegs}, calls ${r.calls}")
            Fit(idx, emptyMap(), emptySet(), calls)
        } else if (v == "V0") {
            var calls = 0
            val r = TrackToPlan.fit(raw, eng, act, progress = { c, _ -> calls = c })
            // the plan's points are track samples: map them back to sample indices to measure the same way
            val idx = r.points.map { p -> (0 until t.size).minBy { Geo.distance(t[it], p) } }.distinct().sorted()
            Fit(idx, emptyMap(), emptySet(), calls)
        } else {
            val p = when (v) {
                "V1" -> Params(true, 0.0, false, false, 480)
                "V2" -> Params(false, 300.0, false, false, Int.MAX_VALUE)
                "V3" -> Params(false, 0.0, true, false, Int.MAX_VALUE)
                "V4" -> Params(false, 0.0, false, true, Int.MAX_VALUE)
                else -> Params(true, 300.0, true, true, (System.getenv("CAP") ?: "480").toInt())
            }
            fit(t, along, steps, p, ::route)
        }
        // the same measure for every variant: each leg's line (cached, else routed now), track samples within DEV_M
        var near = 0; var lineM = 0.0
        val legs = fit.idx.zipWithNext()
        val w = File(out, "$v.tsv").printWriter()
        for ((i, j) in legs) {
            val l = if ((i to j) in fit.ferryLegs) listOf(t[i], t[j]) else (fit.lines[i to j] ?: route(i, j) ?: listOf(t[i], t[j]))
            lineM += Geo.length(l)
            for (s in i..j) if (Geo.distanceToLine(t[s].lat, t[s].lon, l) <= DEV_M) near++
            w.println("leg\t" + l.joinToString(";") { "%.5f,%.5f".format(it.lat, it.lon) })
        }
        w.println("points\t" + fit.idx.joinToString(";") { "%.5f,%.5f".format(t[it].lat, t[it].lon) })
        w.close()
        val follows = 100.0 * near / (t.size + legs.size - 1)
        val secs = (System.nanoTime() - t0) / 1e9
        println("$v\t${fit.idx.size}\t${"%.1f".format(follows)}\t${"%.1f".format((lineM - along.last()) / 1000)}\t${if (v == "V0" || v[0] in "CFG") fit.calls else totalCalls - before}\t${"%.0f".format(secs)}")
        if (v == "V0" || v[0] in "CFG") cache.clear() // V0 routed through TrackToPlan itself; the others share their legs
    }
}

/** The split rule with the variant's switches; [route] = a cached BRouter leg between two samples. */
fun fit(t: List<GeoPoint>, along: DoubleArray, steps: List<Pair<Int, Int>>, p: Params, route: (Int, Int) -> List<GeoPoint>?): Fit {
    val idx = sortedSetOf(0, t.lastIndex)
    var next = 25_000.0
    for (k in 1 until t.lastIndex) if (along[k] >= next && along.last() - along[k] >= 12_500.0) { idx += k; next = along[k] + 25_000.0 }
    val ferry = HashSet<Pair<Int, Int>>()
    if (p.ferry) for ((a, b) in steps) {
        // the step's two ends become points; the leg between them is the file's straight line, never split
        idx.removeIf { it > a && it < b }; idx += a; idx += b; ferry += a to b
    }
    val maxCalls = maxOf(60, kotlin.math.ceil(along.last() / 1500.0).toInt())
    var calls = 0
    val lines = HashMap<Pair<Int, Int>, List<GeoPoint>?>()
    fun line(i: Int, j: Int): List<GeoPoint>? = lines.getOrPut(i to j) { calls++; route(i, j) }
    /** The sample to split at and its weight (the larger, the earlier with [Params.priority]); null = keep the leg. */
    fun worst(i: Int, j: Int, l: List<GeoPoint>?): Pair<Int, Double>? {
        if ((i to j) in ferry) return null
        if (l == null) return ((i + j) / 2).takeIf { along[it] - along[i] >= 75 && along[j] - along[it] >= 75 }?.let { it to (along[j] - along[i]) }
        val trackM = along[j] - along[i]
        val routeM = Geo.length(l)
        // V4: a route far longer than the track here (a ferry the router does not take, a closed way): not split, kept
        if (p.ferry && routeM > 1.5 * trackM && routeM - trackM > 5_000.0) { ferry += i to j; return null }
        val d = DoubleArray(j - i + 1) { k -> Geo.distanceToLine(t[i + k].lat, t[i + k].lon, l) }
        var best: Int? = null; var bestD = 0.0
        if (p.minRunM > 0) {
            // V2: only a deviation that runs on along the track (or a leg clearly longer than the track) counts
            var k = 1
            while (k < d.size - 1) {
                if (d[k] <= DEV_M) { k++; continue }
                val s = k
                while (k < d.size - 1 && d[k] > DEV_M) k++
                val runM = along[i + k - 1] - along[i + s]
                val m = (s until k).maxBy { d[it] }
                if ((runM >= p.minRunM || routeM > 1.05 * trackM) && d[m] > bestD) { bestD = d[m]; best = i + m }
            }
        } else {
            for (k in 1 until d.size - 1) if (d[k] > DEV_M && d[k] > bestD) { bestD = d[k]; best = i + k }
            // the route wandering off the track
            val part = t.subList(i, j + 1)
            for (q in l) {
                val e = Geo.distanceToLine(q.lat, q.lon, part)
                if (e > DEV_M && e > bestD) { bestD = e; best = (i + 1 until j).minByOrNull { Geo.distance(t[it], q) } }
            }
        }
        val b = best ?: return null
        if (along[b] - along[i] < 75 || along[j] - along[b] < 75) return null
        return b to bestD
    }
    if (p.priority) {
        val q = PriorityQueue<Triple<Double, Int, Int>>(compareByDescending { it.first })
        fun push(i: Int, j: Int) { if (j - i >= 2 && calls < maxCalls) worst(i, j, line(i, j))?.let { (s, wgt) -> q += Triple(wgt, i, j); splitAt[i to j] = s } }
        idx.toList().zipWithNext().forEach { (i, j) -> push(i, j) }
        while (q.isNotEmpty() && idx.size < p.cap && calls < maxCalls) {
            val (_, i, j) = q.poll()
            val s = splitAt.remove(i to j) ?: continue
            idx += s; push(i, s); push(s, j)
        }
    } else {
        val todo = ArrayDeque(idx.toList().zipWithNext())
        while (todo.isNotEmpty() && calls < maxCalls && idx.size < p.cap) {
            val (i, j) = todo.removeFirst()
            if (j - i < 2) continue
            val s = worst(i, j, line(i, j))?.first ?: continue
            idx += s; todo.addFirst(s to j); todo.addFirst(i to s)
        }
    }
    if (p.cleanup) {
        // V3: drop an interior point when the leg around it follows the track as well without it (seeds first)
        fun follows(i: Int, j: Int, l: List<GeoPoint>?): Int = if (l == null) 0 else (i..j).count { Geo.distanceToLine(t[it].lat, t[it].lon, l) <= DEV_M }
        val seeds = idx.filter { k -> k != 0 && k != t.lastIndex && (along[k] / 25_000.0).let { kotlin.math.abs(it - Math.round(it)) < 0.01 } }.toSet()
        val order = idx.filter { it != 0 && it != t.lastIndex && ferry.none { f -> f.first == it || f.second == it } }.sortedBy { if (it in seeds) 0 else 1 }
        for (k in order) {
            val list = idx.toList(); val at = list.indexOf(k); if (at <= 0 || at >= list.lastIndex) continue
            val a = list[at - 1]; val b = list[at + 1]
            if ((a to k) in ferry || (k to b) in ferry) continue
            val now = follows(a, k, line(a, k)) + follows(k, b, line(k, b)) - 1
            val merged = line(a, b)
            if (merged != null && follows(a, b, merged) >= now && Geo.length(merged) <= 1.01 * (Geo.length(line(a, k)!!) + Geo.length(line(k, b)!!))) idx -= k
        }
    }
    return Fit(idx.toList(), lines, ferry, calls)
}

val splitAt = HashMap<Pair<Int, Int>, Int>()
