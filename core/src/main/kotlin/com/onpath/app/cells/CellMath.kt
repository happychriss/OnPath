package com.onpath.app.cells

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * A map cell (docs/design/map-cells.md): web-mercator tile at zoom 10. Id "10-543-361" in files and the API,
 * "10/543/361" in URLs. Same formulas as tools/cells/cells.py and the doorman (tools/cloud/worker/src/cells.js).
 *
 * The same type names a **region package** ([z] = [PACKAGE_Z], map-cells.md): the z7 tile "7-66-42" holding the
 * map zooms 7–9 of ~200 × 200 km (main roads, towns, forests, long-distance routes, relief). It is requested,
 * downloaded and joined like a cell; [MapCells] keeps packages out of the cell lists the UI shows.
 */
data class CellId(val x: Int, val y: Int, val z: Int = Z) : Comparable<CellId> {
    init {
        require(z == Z || z == PACKAGE_Z) { "zoom $z is neither a cell nor a region package" }
        require(x in 0 until (1 shl z) && y in 0 until (1 shl z)) { "cell $z/$x/$y outside the grid" }
    }

    /** "10-543-361" */
    val id: String get() = "$z-$x-$y"
    /** "10/543/361" */
    val path: String get() = "$z/$x/$y"

    /** A region package (z7, map zooms 7–9), not a cell. */
    val isPackage: Boolean get() = z == PACKAGE_Z

    /** [west, south, east, north] in degrees. */
    val bbox: DoubleArray get() = doubleArrayOf(lonOf(x, z), latOf(y + 1, z), lonOf(x + 1, z), latOf(y, z))

    val center: GeoPoint get() = bbox.let { GeoPoint((it[1] + it[3]) / 2, (it[0] + it[2]) / 2) }

    /**
     * True if map tile z/x/y lies inside this cell and belongs to it: a cell owns its tiles at zoom ≥ 10, a region
     * package its tiles at zoom 7–9 ([PACKAGE_MAX_ZOOM]). Other tiles belong to neither.
     */
    fun ownsTile(tz: Int, tx: Int, ty: Int): Boolean =
        tz >= z && (if (isPackage) tz <= PACKAGE_MAX_ZOOM else true) && (tx shr (tz - z)) == x && (ty shr (tz - z)) == y

    /** Cells first, then packages; within each row by row. */
    override fun compareTo(other: CellId): Int = compareValuesBy(this, other, { -it.z }, { it.y }, { it.x })
    override fun toString(): String = id

    /**
     * [at] for many points in a row (a store's POIs lie cell by cell: S10, 1.8 s for 355 000 points): the
     * last answer is kept with its cell's edges and given again while a point lies inside them – the same rule as
     * [at] (`west ≤ lon < east` by the same x formula, `latOf(y + 1) < lat ≤ latOf(y)`); any other point asks [at].
     * One per thread (it keeps state).
     */
    class Finder {
        private var last: CellId? = null
        private var south = 0.0
        private var north = 0.0

        fun at(lat: Double, lon: Double): CellId? {
            val c = last
            if (c != null && !lon.isNaN() && lat > south && lat <= north) {
                val l = ((lon + 180.0) % 360.0 + 360.0) % 360.0
                if (floor(l / 360.0 * CellId.N).toInt().coerceIn(0, CellId.N - 1) == c.x) return c
            }
            val n = CellId.at(lat, lon)
            // only cells away from the map's top and bottom row: there [at] keeps its own edge rules
            if (n != null && n.y in 1 until CellId.N - 1) { last = n; south = CellId.latOf(n.y + 1); north = CellId.latOf(n.y) } else last = null
            return n
        }
    }

    companion object {
        const val Z = 10
        const val N = 1 shl Z
        /** Region packages (map-cells.md): z7 tiles holding the map zooms 7–9. */
        const val PACKAGE_Z = 7
        const val PACKAGE_MAX_ZOOM = 9

        private val PATTERN = Regex("""^(\d{1,2})[-/](\d{1,4})[-/](\d{1,4})$""")

        /** "10-543-361" or "10/543/361" → cell ("7-66-42" → region package), null for anything else. */
        fun parse(s: String?): CellId? {
            val m = PATTERN.matchEntire(s?.trim() ?: return null) ?: return null
            val (z, x, y) = m.destructured
            val zi = z.toInt()
            if (zi != Z && zi != PACKAGE_Z) return null
            val xi = x.toInt(); val yi = y.toInt()
            return if (xi < (1 shl zi) && yi < (1 shl zi)) CellId(xi, yi, zi) else null
        }

        fun lonOf(x: Int, z: Int = Z): Double = lonOf(x.toDouble(), z)
        fun latOf(y: Int, z: Int = Z): Double = latOf(y.toDouble(), z)
        /** West edge of the (fractional) tile column [x] at zoom [z]: a point inside a tile is x + its share. */
        fun lonOf(x: Double, z: Int): Double = x / (1 shl z) * 360.0 - 180.0
        /** North edge of the (fractional) tile row [y] at zoom [z]. */
        fun latOf(y: Double, z: Int): Double = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / (1 shl z)))))

        /** The region package [c] lies in (a package is its own). */
        fun packageOf(c: CellId): CellId =
            if (c.isPackage) c else CellId(c.x shr (Z - PACKAGE_Z), c.y shr (Z - PACKAGE_Z), PACKAGE_Z)

        /**
         * Region packages [cells] need (map-cells.md): each cell's own package, and the neighbouring package where a
         * cell lies on its package's edge (the 8 cells around it reach into it) – zoomed out around a place near the edge
         * the region view goes on. Own packages first.
         */
        fun packagesFor(cells: Collection<CellId>): List<CellId> {
            val out = LinkedHashSet<CellId>()
            for (c in cells) if (!c.isPackage) out += packageOf(c)
            for (c in cells) if (!c.isPackage) for (dy in -1..1) for (dx in -1..1) {
                val y = c.y + dy
                if (y !in 0 until N) continue
                out += packageOf(CellId((c.x + dx + N) % N, y))
            }
            return out.toList()
        }

        /**
         * Owner of a point (half-open rule, §2): `west ≤ lon < east`, `south < lat ≤ north`, so a point on a border
         * has exactly one owner. Null outside the web-mercator range (poles).
         */
        fun at(lat: Double, lon: Double): CellId? {
            if (lat.isNaN() || lon.isNaN() || lat <= -85.0511 || lat > 85.0511) return null
            val l = ((lon + 180.0) % 360.0 + 360.0) % 360.0
            val x = floor(l / 360.0 * N).toInt().coerceIn(0, N - 1)
            val r = Math.toRadians(lat)
            val fy = (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * N
            var y = floor(fy).toInt()
            // exact rule with the edge formula (rounding of fy, points on an edge), one step either way:
            // cell y holds latOf(y + 1) < lat ≤ latOf(y)
            if (y in 1 until N && lat > latOf(y)) y -= 1
            if (y in 0 until N - 1 && lat <= latOf(y + 1)) y += 1
            return if (y in 0 until N) CellId(x, y) else null
        }

        fun at(p: GeoPoint): CellId? = at(p.lat, p.lon)


        /** Cell owning tile z/x/y (z ≥ 10), the region package owning it (z 7–9), null below zoom 7. */
        fun ofTile(z: Int, x: Int, y: Int): CellId? = when {
            z >= Z -> CellId(x shr (z - Z), y shr (z - Z))
            z >= PACKAGE_Z -> CellId(x shr (z - PACKAGE_Z), y shr (z - PACKAGE_Z), PACKAGE_Z)
            else -> null
        }

        /** All cells touching the box (degrees); at most [max] (a guard against "whole world" boxes). */
        fun inBbox(south: Double, west: Double, north: Double, east: Double, max: Int = 400): List<CellId> {
            val sw = at(south.coerceIn(-85.0, 85.0), west) ?: return emptyList()
            val ne = at(north.coerceIn(-85.0, 85.0), east) ?: return emptyList()
            val xs = if (sw.x <= ne.x) (sw.x..ne.x).toList() else (sw.x until N).toList() + (0..ne.x).toList()
            val out = ArrayList<CellId>()
            for (y in ne.y..sw.y) for (x in xs) { out += CellId(x, y); if (out.size >= max) return out }
            return out
        }

        /**
         * The cell of [p] plus neighbours whose border is within [radiusM] of it (Q1: "close neighbours only",
         * usually 0–3). Own cell first.
         */
        fun near(p: GeoPoint, radiusM: Double = 5000.0): List<CellId> {
            val own = at(p) ?: return emptyList()
            val out = arrayListOf(own)
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val x = (own.x + dx + N) % N; val y = own.y + dy
                if (y !in 0 until N) continue
                val c = CellId(x, y)
                if (distanceToCell(p, c) <= radiusM) out += c
            }
            return out
        }

        /**
         * The cells the phone's first map is asked for with (the user's own position): [near] and what hides the place in a box.
         * Own cell first, then row by row – one fixed order.
         *
         * Each side on its own: the neighbour comes along where its border is within [radiusM], and where one comes along on
         * both axes, the one across the corner too. So the places that ask for the same areas always fill a box, and a
         * request tells the map server no more than that box, at least about [radiusM] × [radiusM] (owner: 5 × 5 km). Cells
         * get narrower towards the poles: below 3 × [radiusM] the nearer neighbour always comes, below 2 × both.
         * Every cell within [radiusM] is in it ([CellTriggers.close] picks those).
         */
        fun nearBox(p: GeoPoint, radiusM: Double = 5000.0): List<CellId> {
            val own = at(p) ?: return emptyList()
            val b = own.bbox; val mid = own.center
            // the cell's own size (at its middle), not the point's: every place of a cell follows one rule
            val xs = sides((p.lon - b[0]) / (b[2] - b[0]), Geo.distance(mid.lat, b[0], mid.lat, b[2]), radiusM)
            val ys = sides((b[3] - p.lat) / (b[3] - b[1]), Geo.distance(b[1], mid.lon, b[3], mid.lon), radiusM)
            val out = arrayListOf(own)
            for (dy in ys) for (dx in xs) {
                val y = own.y + dy
                if ((dx != 0 || dy != 0) && y in 0 until N) out += CellId((own.x + dx + N) % N, y)
            }
            return out
        }

        /** The steps (-1, 0, 1) of [nearBox] along one axis: the point at [share] (0..1) of a cell [spanM] wide. */
        private fun sides(share: Double, spanM: Double, radiusM: Double): List<Int> {
            val margin = when { spanM < 2 * radiusM -> 1.0; spanM < 3 * radiusM -> 0.5; else -> radiusM / spanM }
            return listOfNotNull((-1).takeIf { share <= margin }, 0, 1.takeIf { 1 - share <= margin })
        }

        /** Distance in metres from [p] to the nearest point of cell [c] (0 inside). */
        fun distanceToCell(p: GeoPoint, c: CellId): Double {
            val b = c.bbox
            val lat = p.lat.coerceIn(b[1], b[3]); val lon = p.lon.coerceIn(b[0], b[2])
            return Geo.distance(p.lat, p.lon, lat, lon)
        }

        /**
         * Cells within [corridorM] of the line (route corridor, F-OFF-02 / T4), in line order (cells near the start
         * first). Samples the line every ~1 km and takes every cell within the corridor of a sample.
         */
        fun alongLine(line: List<GeoPoint>, corridorM: Double, max: Int = CellTriggers.CORRIDOR_LIMIT): List<CellId> {
            if (line.isEmpty()) return emptyList()
            val out = LinkedHashSet<CellId>()
            fun addAround(p: GeoPoint) {
                val dLat = Geo.degLat(corridorM)
                val dLon = Geo.degLon(corridorM, p.lat)
                at(p)?.let { out += it }
                for (c in inBbox(p.lat - dLat, p.lon - dLon, p.lat + dLat, p.lon + dLon, 64)) {
                    if (c !in out && distanceToCell(p, c) <= corridorM) out += c
                }
            }
            addAround(line.first())
            for (i in 1 until line.size) {
                val a = line[i - 1]; val b = line[i]
                val d = Geo.distance(a.lat, a.lon, b.lat, b.lon)
                val steps = (d / 1000.0).toInt()
                for (s in 1..steps) {
                    val t = s.toDouble() / (steps + 1)
                    addAround(GeoPoint(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
                    if (out.size >= max) return out.toList().take(max)
                }
                addAround(b)
                if (out.size >= max) return out.toList().take(max)
            }
            return out.toList()
        }
    }
}
