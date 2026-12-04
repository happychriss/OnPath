package com.onpath.app.cells

import com.onpath.app.data.AtomicFiles
import com.onpath.app.debug.Problems
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Store layout 2 (docs/team/items/2026-12-04-map-join-append-spec.md §1, §4, §5, §9): the tile archives live in an
 * append-only `data-NNNNNN/` folder beside the immutable `gNNNNNN/` generations, and each generation's store.json
 * records, per archive, its committed length and its 127 header bytes. The building blocks the store's append path
 * uses; none of them decides whether to append (CellStore does).
 *
 * ```
 * store/data-000007/  base.pmtiles overlays.pmtiles … pois.pmtiles   (append-only)
 * store/g000009/      store.json pois.geojson                          (immutable)
 * store/numbers.json  {"g": 9, "data": 7}                               (numbers only go up, §9.5)
 * ```
 */
object StoreLayout {

    const val LAYOUT = 2
    /** The high-water mark of the folder numbers ([Numbers]). */
    const val NUMBERS = "numbers.json"
    private val DATA = Regex("""^data-(\d{6})$""")

    fun dataName(n: Int) = "data-%06d".format(n)
    /** Number of a `data-NNNNNN` folder name, null for any other. */
    fun dataNumber(name: String): Int? = DATA.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()

    /** One archive as a generation committed it. */
    class Archive(val length: Long, val header: PmTiles.Header)

    /** What a layout-2 generation records about its tile archives. */
    class Record(val data: String, val archives: Map<String, Archive>)

    // ------------------------------------------------------------------------------------------- store.json

    /** Puts [r] into a generation's store.json object [into]: `"layout": 2`, `"data"`, `"archives"`. */
    fun toJson(r: Record, into: JSONObject): JSONObject {
        val a = JSONObject()
        for ((name, x) in r.archives) a.put(name, JSONObject().put("length", x.length).put("header", hex(x.header.bytes())))
        return into.put("layout", LAYOUT).put("data", r.data).put("archives", a)
    }

    /**
     * The record of a store.json object; null for layout 1 (no `"layout"`, or 1: the archives lie in the generation
     * folder). Throws when it says layout 2 and the record is broken – the generation is then unreadable.
     */
    fun fromJson(o: JSONObject): Record? {
        val layout = o.optInt("layout", 1)
        if (layout < LAYOUT) return null
        if (layout > LAYOUT) throw IOException("store layout $layout not known")
        val data = o.getString("data")
        if (dataNumber(data) == null) throw IOException("bad data folder '$data'")
        val a = o.getJSONObject("archives")
        val archives = LinkedHashMap<String, Archive>()
        for (name in a.keys()) {
            if (name.contains('/') || name.startsWith(".")) throw IOException("bad archive name '$name'")
            val x = a.getJSONObject(name)
            val length = x.getLong("length")
            val header = PmTiles.Header.parse(unhex(x.getString("header")))
            if (length < header.rootOffset + header.rootLength || length < header.dataOffset + header.dataLength)
                throw IOException("$name: length $length shorter than its header says")
            archives[name] = Archive(length, header)
        }
        return Record(data, archives)
    }

    // ------------------------------------------------------------------------------------------- paths

    /**
     * Archive [name] of a generation, addressed through its folder: `<store>/g000009/../data-000007/base.pmtiles`. A
     * distinct path string per generation for the same file, so MapLibre (header cached per URL) reads each
     * generation's header. Never canonicalise it, never compare these paths to find "the same file".
     */
    fun fileOf(genDir: File, dataName: String, name: String): File = File(genDir, "../$dataName/$name")

    // ------------------------------------------------------------------------------------------- numbers (§9.5)

    enum class Kind(val key: String) { G("g"), DATA("data") }

    /**
     * The high-water mark of the `g` and `data-` folder numbers in [storeDir]/[NUMBERS]: a number is never given twice
     * (a generation set aside by a rollback leaves its number behind – MapLibre may still hold a header for its URL).
     */
    class Numbers(private val storeDir: File) {
        private val file get() = File(storeDir, NUMBERS)

        private fun read(): JSONObject = if (!file.exists()) JSONObject() else try {
            JSONObject(file.readText())
        } catch (e: Exception) {
            Problems.warn("cells", "Map store number mark unreadable; counted from the folders on disk", e)
            JSONObject()
        }

        /**
         * The next number of [kind]: above the mark and above [onDisk] (the highest such folder number on disk, also
         * unreadable ones). Written (temp + fsync + rename) before it is returned; throws when it cannot be.
         */
        @Synchronized fun next(kind: Kind, onDisk: Int): Int {
            val o = read()
            val n = maxOf(o.optInt(kind.key, 0), onDisk) + 1
            storeDir.mkdirs()
            AtomicFiles.writeText(file, o.put(kind.key, n).toString())
            return n
        }
    }

    // ------------------------------------------------------------------------------------------- hidden (§9.4)

    /**
     * A generation that is committed (renamed) but whose headers are not all written yet: hidden in this process
     * ([CellStore] lists past it) so that nobody – MapLibre above all – reads an old header under its new URL. Per
     * store folder for the whole process: every `CellStore` on the folder sees it (`DataFiles` makes one per call).
     */
    object Hidden {
        private val map = java.util.concurrent.ConcurrentHashMap<String, Int>()
        private fun key(storeDir: File) = storeDir.absoluteFile.normalize().path
        fun hide(storeDir: File, number: Int) { map[key(storeDir)] = number }
        /** Shows [number] again (no-op when another one is hidden). */
        fun unhide(storeDir: File, number: Int) { map.remove(key(storeDir), number) }
        fun hidden(storeDir: File): Int? = map[key(storeDir)]
        /** Tests ([CellStore.forget], a new process): nothing hidden any more. */
        internal fun reset(storeDir: File) { map.remove(key(storeDir)) }
    }

    // ------------------------------------------------------------------------------------------- tail length (§9.6)

    /**
     * Per archive of data folder [dataName], the largest length any generation on disk ([gens]) or the one the map
     * has loaded ([inUse]) committed: an append never cuts below it.
     */
    fun inUseLength(dataName: String, gens: List<Record>, inUse: Record?): Map<String, Long> {
        val out = LinkedHashMap<String, Long>()
        for (r in gens + listOfNotNull(inUse)) {
            if (r.data != dataName) continue
            for ((n, a) in r.archives) out[n] = maxOf(out[n] ?: 0L, a.length)
        }
        return out
    }

    // ------------------------------------------------------------------------------------------- redo (§4, §9.4)

    /** What [redo] found: [readable] false = an archive is missing or shorter than committed ([problem]); nothing written. */
    class RedoResult(val readable: Boolean, val rewritten: List<String>, val problem: String? = null)

    /**
     * Start-up redo for generation [genDir] (also after a rollback, and when writing the new headers failed): every
     * archive whose first 127 bytes are not the recorded ones gets them again + fsync. A generation with an archive
     * missing or shorter than its committed length is not readable – reported, nothing written, the caller skips it.
     * Throws when a header cannot be written (the caller then treats the generation as not readable either).
     */
    fun redo(genDir: File, r: Record): RedoResult {
        for ((n, a) in r.archives) {
            val f = fileOf(genDir, r.data, n)
            val len = if (f.isFile) f.length() else -1L
            if (len < a.length) {
                val why = if (len < 0) "$n is missing" else "$n has $len bytes, ${a.length} committed"
                Problems.error("cells", "Map store ${genDir.name} unreadable ($why); skipped")
                return RedoResult(false, emptyList(), why)
            }
        }
        val rewritten = ArrayList<String>()
        for ((n, a) in r.archives) {
            val f = fileOf(genDir, r.data, n)
            val want = a.header.bytes()
            val have = ByteArray(PmTiles.HEADER_SIZE)
            RandomAccessFile(f, "r").use { it.readFully(have) }
            if (!have.contentEquals(want)) { Faults.redoing(); PmTilesAppend.writeHeader(f, a.header); rewritten += n }
        }
        return RedoResult(true, rewritten)
    }

    /** Writes [r]'s headers back (a new generation's headers could not all be written and it was set aside). */
    fun restoreHeaders(genDir: File, r: Record): RedoResult {
        Faults.restoring()
        return redo(genDir, r)
    }

    /**
     * True when every archive of [r] starts with the header it recorded – read only, nothing written. False when one
     * differs or cannot be read: a join was cut between rename and headers, and the start-up redo has not run yet.
     */
    fun headersOnDisk(genDir: File, r: Record): Boolean = try {
        r.archives.all { (n, a) ->
            val have = ByteArray(PmTiles.HEADER_SIZE)
            RandomAccessFile(fileOf(genDir, r.data, n), "r").use { it.readFully(have) }
            have.contentEquals(a.header.bytes())
        }
    } catch (e: Exception) {
        // expected: an archive missing or too short – the generation is then not shown until the redo, which reports it
        false
    }

    // ------------------------------------------------------------------------------------------- dead bytes (§5)

    /**
     * Bytes of [file] from [header]'s data section on that [header] does not point to: replaced and removed tiles,
     * old directories. The head before the data section (today's merge puts the first directories there) is not
     * counted: it is a few KB that a compaction would write again anyway.
     */
    fun deadBytes(file: File, header: PmTiles.Header): Long {
        val seen = HashSet<Long>()
        var referenced = 0L
        PmTilesAppend.View(file, header).use { v -> for (e in v.entries()) if (seen.add(e.offset)) referenced += e.length }
        var dirs = 0L
        for ((off, len) in listOf(header.rootOffset to header.rootLength, header.leafOffset to header.leafLength,
            header.metadataOffset to header.metadataLength)) if (off >= header.dataOffset) dirs += len
        return file.length() - header.dataOffset - referenced - dirs
    }

    /** A compaction is due when more than 30 % of the archives' bytes are dead (and there is room – the caller's part). */
    fun needsCompaction(dead: Long, total: Long): Boolean = total > 0 && dead * 10 > total * 3

    // ------------------------------------------------------------------------------------------- crash points (tests)

    /**
     * A simulated process death at a named point of the append path (tests only). An [Error], not an Exception: the
     * store's catch-all that falls back to the rewrite must not catch it – a real crash ends the process there.
     */
    class CrashForTest(val point: String) : Error("crash for test at $point")

    /** A real Error in a process that lives on (an OutOfMemoryError, say) at a named point (tests only, [Faults.armError]). */
    class ErrorForTest(val point: String) : Error("error for test at $point")

    /**
     * The append path's crash points: after the append of archive k, before the rename, after the rename, after the
     * header of archive k. A point [arm]ed throws [CrashForTest] (a crash); [armFailure] throws an IOException (an
     * ordinary failure, which the store must turn into the rewrite); [observe] is called at every point (a test looks
     * at the store there, e.g. `mapDir()` between rename and headers). Unarmed: one volatile read each.
     */
    object Faults {
        @Volatile private var armed: String? = null
        @Volatile private var failing: String? = null
        @Volatile private var erring: String? = null
        @Volatile var observe: ((String) -> Unit)? = null
        /** Writing the old headers back ([restoreHeaders]) fails with an IOException. */
        @Volatile var failRestore: Boolean = false
        /** Every header write of [redo] fails with an IOException (a store whose headers cannot be written for good). */
        @Volatile var failRedo: Boolean = false

        fun arm(point: String) { armed = point }
        fun armFailure(point: String) { failing = point }
        /** [point] throws [ErrorForTest]: an Error the process lives on after. */
        fun armError(point: String) { erring = point }
        fun disarm() { armed = null; failing = null; erring = null; observe = null; failRestore = false; failRedo = false }

        internal fun restoring() { if (failRestore) throw IOException("injected failure writing the headers back") }
        internal fun redoing() { if (failRedo) throw IOException("injected failure writing a header") }

        fun afterAppendPoint(k: Int) = "afterAppend:$k"
        fun afterHeaderPoint(k: Int) = "afterHeader:$k"

        fun afterAppend(k: Int) { if (active) at(afterAppendPoint(k)) }
        fun beforeRename() { if (active) at("beforeRename") }
        fun afterRename() { if (active) at("afterRename") }
        fun afterHeader(k: Int) { if (active) at(afterHeaderPoint(k)) }

        private val active get() = armed != null || failing != null || erring != null || observe != null

        /** Every point of a join over [archives] archives, in the order the append path passes them. */
        fun points(archives: Int): List<String> =
            (0 until archives).map { afterAppendPoint(it) } + "beforeRename" + "afterRename" + (0 until archives).map { afterHeaderPoint(it) }

        private fun at(point: String) {
            observe?.invoke(point)
            synchronized(this) {
                if (armed == point) { armed = null; throw CrashForTest(point) }
                if (failing == point) { failing = null; throw IOException("injected failure at $point") }
                if (erring == point) { erring = null; throw ErrorForTest(point) }
            }
        }
    }

    // ------------------------------------------------------------------------------------------- helpers

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    fun unhex(s: String): ByteArray {
        if (s.length % 2 != 0) throw IOException("bad hex length ${s.length}")
        return ByteArray(s.length / 2) { i ->
            val hi = Character.digit(s[2 * i], 16); val lo = Character.digit(s[2 * i + 1], 16)
            if (hi < 0 || lo < 0) throw IOException("bad hex")
            ((hi shl 4) or lo).toByte()
        }
    }
}
