// The crossing announcement (captain 2026-12-09, Developer tools → „Kreuzungen ansagen“, default off) on the Hilden routes
// of VoiceTimingTest, real BRouter hints. Bike: "Kreuzung überqueren, dann noch X weiter" only where the route goes straight
// across a road at least as important as its own (CrossingCues.crossing), never within 100 m of a turn said, X = to the next
// turn said (or the goal); the turns' sentences unchanged ("now" never swallowed). On foot: "Geradeaus" only at a lone side
// branch, at least 300 m after the last sentence. With the switch off: not one of them.
// Pass / fail. Run: KTTEST=.../CrossingHildenTest.kt run.sh <segmentsDir with E5_N50.rd5>   (DUMP=1 every sentence)
import com.onpath.app.data.Geo
import com.onpath.app.navigation.*
import com.onpath.app.routing.*
import java.io.File

class FakeCtx(private val dir: File) : android.content.Context() {
    override fun getApplicationContext(): android.content.Context = this
    override fun getFilesDir(): File = dir
    override fun getAssets(): android.content.res.AssetManager = android.content.res.AssetManager()
}

fun main() {
    android.content.res.AssetManager.root = File("/home/user/onpath/app/src/main/assets")
    val files = File("/home/user/build/routing-test/kt-files").apply { deleteRecursively(); mkdirs() }
    val eng = BRouterEngine(FakeCtx(files), File("/home/user/build/routing-test/segments"))
    val dump = System.getenv("DUMP") != null
    val cases = listOf(
        "Hilden plan 2026-11-07" to listOf(GeoPoint(51.16901, 6.92405), GeoPoint(51.16915399999999, 6.929327999999998),
            GeoPoint(51.16826, 6.93204), GeoPoint(51.16830975821202, 6.932520568370819)),
        "Hilden Stadtpark" to listOf(GeoPoint(51.167810, 6.925827), GeoPoint(51.166511, 6.927717), GeoPoint(51.165892, 6.928305)),
        "Hilden -> Schloss Benrath" to listOf(GeoPoint(51.16901, 6.92405), GeoPoint(51.16136, 6.87100)),
        "Hilden -> Haan" to listOf(GeoPoint(51.16901, 6.92405), GeoPoint(51.19180, 7.01290)),
        "Hilden -> Langenfeld" to listOf(GeoPoint(51.16901, 6.92405), GeoPoint(51.10990, 6.94820)),
    )
    val fails = ArrayList<String>()
    var crossings = 0; var straights = 0
    for (activity in listOf(Activity.BIKE_TOURING, Activity.HIKE)) for ((name, wps) in cases) {
        val bike = activity != Activity.HIKE
        val pts = try { Planner(eng).plan(wps, activity, 2, (1 until wps.size).toSet()).legs.flatMap { it.points } }
            catch (e: Exception) { println("$name: ${e.message}"); continue }
        if (pts.size < 2) { println("$name: no route"); continue }
        val line = JogRule.approach(pts, hike = !bike)
        val cum = Geo.cumulative(line)
        val idx = line.indices.filter { line[it].turn != null }
        val needed = JogRule.needed(line, cum, idx, hike = !bike)
        val turnsAt = idx.indices.filter { needed[it] }.map { cum[idx[it]] }
        val shapeAt = line.indices.filter { line[it].shape != null }.associate { Math.round(cum[it]) to line[it].shape!! }
        val v = if (bike) 20 / 3.6 else 4.5 / 3.6
        fun ride(on: Boolean): List<Triple<Double, Phrase, String>> {
            val g = VoiceGuide()
            val out = ArrayList<Triple<Double, Phrase, String>>()
            var t = 0L; var m = 0.0
            while (m <= cum.last()) {
                g.update(VoiceGuide.Input(t, pts, 1, m, true, v, bike, crossings = on))?.let { out += Triple(m, it, VoiceText.of(it)) }
                m += v; t += 1000
            }
            return out
        }
        val off = ride(false); val on = ride(true)
        val tag = "${if (bike) "bike" else "foot"} $name"
        if (off.any { it.second is Phrase.Crossing || it.second is Phrase.StraightOn }) fails += "$tag: said with the switch off"
        // the turns' "now" sentences are the same with the switch on (never swallowed by a crossing)
        fun nows(l: List<Triple<Double, Phrase, String>>) = l.mapNotNull { (it.second as? Phrase.Junction)?.takeIf { j -> j.inM < VoiceGuide.SOON_M }?.atM }
        if (nows(on) != nows(off)) fails += "$tag: the turns' \"now\" changed with the crossings on: ${nows(off)} -> ${nows(on)}"
        val lostEarly = off.count { it.second is Phrase.Junction } - on.count { it.second is Phrase.Junction }
        var prevAlong = Double.NEGATIVE_INFINITY
        for ((m, p, text) in on) {
            if (dump) println("  %-34s %6.0f m  %s".format(tag, m, text))
            val at = when (p) { is Phrase.Crossing -> p.atM; is Phrase.StraightOn -> p.atM; else -> null }
            if (at != null) {
                println("%-34s %6.0f m  %s   (at %.0f m%s)".format(tag, m, text, at,
                    shapeAt[Math.round(at)]?.let { ", ways ${it.encode()}" } ?: ""))
                val near = turnsAt.filter { Math.abs(it - at) < CrossingCues.QUIET_M }
                if (near.isNotEmpty()) fails += "$tag: \"$text\" at ${at.toInt()} m within 100 m of a turn said at ${near.map { it.toInt() }}"
                if (m > at) fails += "$tag: \"$text\" said after it (${m.toInt()} > ${at.toInt()} m)"
                val s = shapeAt[Math.round(at)]
                if (s == null) fails += "$tag: no junction at ${at.toInt()} m"
                if (p is Phrase.Crossing) {
                    crossings++
                    if (!bike) fails += "$tag: a crossing sentence on foot"
                    if (s != null && !CrossingCues.crossing(s)) fails += "$tag: ${at.toInt()} m is no crossing of a road ≥ the own (${s.encode()})"
                    val next = (turnsAt.firstOrNull { it > at } ?: cum.last()) - at
                    if (Math.abs(next - p.thenM) > 1) fails += "$tag: X = ${p.thenM.toInt()} m, the next turn said is ${next.toInt()} m on"
                }
                if (p is Phrase.StraightOn) {
                    straights++
                    if (bike) fails += "$tag: \"Geradeaus\" on the bike"
                    if (at - prevAlong < CrossingCues.HIKE_AFTER_M) fails += "$tag: \"$text\" only ${(at - prevAlong).toInt()} m after the last sentence"
                }
            }
            prevAlong = m
        }
        println("%-34s %5.1f km  turns said %2d  sentences off %2d / on %2d  crossings %d  straight on %d  early turn sentences lost %d".format(
            tag, cum.last() / 1000, turnsAt.size, off.size, on.size, on.count { it.second is Phrase.Crossing },
            on.count { it.second is Phrase.StraightOn }, lostEarly))
    }
    println("crossings said (bike) %d, \"Geradeaus\" said (on foot) %d".format(crossings, straights))
    if (crossings == 0) fails += "no crossing said on the five Hilden bike routes"
    if (straights == 0) fails += "no \"Geradeaus\" said on the five Hilden routes on foot"
    println(if (fails.isEmpty()) "PASS" else "FAIL – " + fails.joinToString("; "))
    if (fails.isNotEmpty()) System.exit(1)
}
