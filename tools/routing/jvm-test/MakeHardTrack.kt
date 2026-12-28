import com.onpath.app.data.Geo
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
    // München, Bad Tölz, Achensee, Innsbruck, Brenner, Sterzing, Brixen, Bozen, Trento, Rovereto, Verona, Vicenza, Padova, Treviso
    val towns = listOf(48.137 to 11.575, 47.760 to 11.557, 47.437 to 11.708, 47.262 to 11.394, 47.004 to 11.507, 46.897 to 11.430,
        46.715 to 11.656, 46.498 to 11.354, 46.067 to 11.121, 45.890 to 11.040, 45.438 to 10.993, 45.547 to 11.546, 45.408 to 11.876, 45.666 to 12.245)
    val line = ArrayList<GeoPoint>()
    for ((a, b) in towns.zipWithNext()) {
        val r = eng.route(listOf(GeoPoint(a.first, a.second), GeoPoint(b.first, b.second)), Activity.valueOf(System.getenv("ACT") ?: Activity.entries.first { "BIKE" in it.name || "TOUR" in it.name }.name), 2)
        println("$a -> $b ${Geo.length(r.points).toInt()} m ${r.points.size}"); line += if (line.isEmpty()) r.points else r.points.drop(1)
    }
    println("activities ${Activity.entries}")
    // 3 m of GPS noise, and every ~40 km a gap: 300 m, 800 m or 1500 m drawn straight, 120 m beside the way in the middle
    val rnd = java.util.Random(7); val cum = Geo.cumulative(line); val out = ArrayList<GeoPoint>()
    var i = 0; var next = 20_000.0; var g = 0; val lens = doubleArrayOf(300.0, 800.0, 1500.0)
    while (i < line.size) {
        val p = line[i]
        if (cum[i] >= next) {
            var j = i; while (j < line.size - 1 && cum[j] - cum[i] < lens[g % 3]) j++
            val q = line[j]; out += p
            out += GeoPoint((p.lat + q.lat) / 2 + 0.0011, (p.lon + q.lon) / 2 + 0.0011); println("gap ${lens[g % 3]} at ${(cum[i] / 1000).toInt()} km ${p.lat},${p.lon}")
            i = j; g++; next = cum[i] + 40_000.0
        } else { out += GeoPoint(p.lat + rnd.nextGaussian() * 2.7e-5, p.lon + rnd.nextGaussian() * 3.8e-5); i++ }
    }
    println("track ${out.size} points ${(Geo.length(out) / 1000).toInt()} km")
    println("GPXBEGIN"); println("<?xml version=\"1.0\"?><gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>Test MTB Treviso</name><type>cycling</type><trkseg>")
    out.forEach { println("<trkpt lat=\"%.6f\" lon=\"%.6f\"/>".format(java.util.Locale.US, it.lat, it.lon)) }
    println("</trkseg></trk></gpx>"); println("GPXEND")
}
