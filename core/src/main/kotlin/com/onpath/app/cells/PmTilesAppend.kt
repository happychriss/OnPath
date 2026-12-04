package com.onpath.app.cells

import com.onpath.app.cells.PmTiles.Entry
import com.onpath.app.cells.PmTiles.Header
import com.onpath.app.cells.PmTiles.HEADER_SIZE
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Appending to a tile archive instead of rewriting it (docs/team/items/2026-12-04-map-join-append-spec.md §2, §9).
 *
 * The one rule: **a byte a committed header points to never changes.** [append] only adds bytes behind the committed
 * length – the new tiles, then a complete new directory (leaves, root, metadata) – and returns the new header; it
 * never writes the header. The caller records the header and length (store.json), commits, and only then writes the
 * 127 bytes ([writeHeader]). Every header ever written stays valid: the old directories and tiles are still there.
 *
 * Offsets: [Header.dataOffset] stays the committed one forever, so the entries of kept tiles keep their offsets; the
 * data section grows to just before the new directories (the old directories in it are dead bytes, like replaced tiles).
 */
object PmTilesAppend {

    /** What [append] wrote. [header] goes to store.json now and to the file's first 127 bytes after the commit. */
    class Result(
        val header: Header,
        /** The file's length after the append = the committed length of the new header. */
        val length: Long,
        val tiles: Long,
        val minZoom: Int, val maxZoom: Int,
        /** Tile bytes appended from each input (same order as the inputs). */
        val bytesPerInput: List<Long>,
        /** Bytes the new directory does not point to: replaced / removed tiles, old directories, the head. */
        val deadBytes: Long,
        /** Bytes appended by this call (tiles + directories + metadata). */
        val appended: Long,
    )

    /** The header in the file's first 127 bytes. */
    fun readHeader(file: File): Header = RandomAccessFile(file, "r").use { r ->
        val h = ByteArray(HEADER_SIZE); r.readFully(h); Header.parse(h)
    }

    /**
     * Writes [header] into the first 127 bytes of [file] and syncs it. Only after the generation naming it is committed
     * (or to put a committed one back): the rest of the file is never touched.
     */
    fun writeHeader(file: File, header: Header) {
        RandomAccessFile(file, "rw").use { r -> r.seek(0); r.write(header.bytes()); r.fd.sync() }
    }

    /**
     * [file] read through [header] – a committed header from store.json, not necessarily the one on disk (what MapLibre
     * does with the header it cached). Not thread-safe; close it.
     */
    class View(val file: File, val header: Header) : Closeable {
        private val raf = RandomAccessFile(file, "r")

        init {
            try {
                val len = raf.length()
                if (header.dataOffset + header.dataLength > len || header.rootOffset + header.rootLength > len ||
                    header.leafOffset + header.leafLength > len || header.metadataOffset + header.metadataLength > len)
                    throw IOException("${file.name} is shorter than its header says ($len bytes)")
            } catch (e: Exception) {
                raf.close(); throw e
            }
        }

        fun read(offset: Long, length: Long): ByteArray {
            if (length < 0 || length > Int.MAX_VALUE) throw IOException("bad length $length")
            val b = ByteArray(length.toInt()); raf.seek(offset); raf.readFully(b); return b
        }

        fun metadata(): String = if (header.metadataLength == 0L) "{}"
            else String(PmTiles.decompress(read(header.metadataOffset, header.metadataLength), header.internalCompression), Charsets.UTF_8)

        /** Every tile entry (leaves resolved), in tile-id order; offsets relative to the data section. */
        fun entries(): List<Entry> {
            val out = ArrayList<Entry>()
            fun walk(off: Long, len: Long, depth: Int) {
                if (depth > 4) throw IOException("${file.name}: directories nested too deep")
                for (e in PmTiles.decodeDirectory(PmTiles.decompress(read(off, len), header.internalCompression))) {
                    if (e.runLength == 0L) walk(header.leafOffset + e.offset, e.length, depth + 1) else out += e
                }
            }
            walk(header.rootOffset, header.rootLength, 0)
            return out
        }

        fun tileBytes(e: Entry): ByteArray = read(header.dataOffset + e.offset, e.length)

        fun tile(z: Int, x: Int, y: Int): ByteArray? {
            val id = PmTiles.zxyToTileId(z, x, y)
            val e = entries().firstOrNull { id >= it.tileId && id < it.tileId + it.runLength } ?: return null
            return tileBytes(e)
        }

        override fun close() = raf.close()
    }

    /** [PmTiles.verify] with the header given (from store.json) instead of the one on disk. Returns the tile count. */
    fun verify(file: File, header: Header): Long = View(file, header).use { v ->
        var n = 0L
        for (e in v.entries()) {
            if (e.offset < 0 || e.length <= 0 || e.offset + e.length > header.dataLength)
                throw IOException("${file.name}: tile ${e.tileId} outside the data section")
            n += e.runLength
        }
        if (n != header.addressedTiles) throw IOException("${file.name}: $n tiles found, header says ${header.addressedTiles}")
        n
    }

    /**
     * Appends to [file], whose committed state is [committedLength] / [header] (from store.json, not from the file):
     * the old entries [keepOld] keeps plus the kept tiles of [inputs] (later inputs win; identical tiles of one input
     * stored once; adjacent source ranges copied in one go), then the new directory and metadata; fsync. Returns the
     * new header – **not written** – or null when no tile is left (nothing appended).
     *
     * [cutTo] (≥ [committedLength]): the file is first cut to it when longer – a join cut by a crash left bytes there
     * that no committed header names (§9.6: the caller passes the largest length any generation or the map still uses).
     * Inputs whose tile type / compression differ from [header] throw [PmTiles.IncompatibleException], before anything
     * is written. [bounds] = [west, south, east, north] (null = from the tiles), [metadataJson] null = the old one.
     */
    fun append(file: File, committedLength: Long, header: Header, keepOld: (z: Int, x: Int, y: Int) -> Boolean,
               inputs: List<PmTiles.Input>, bounds: DoubleArray? = null, metadataJson: String? = null,
               cutTo: Long = committedLength, written: (Long) -> Unit = {}): Result? {
        require(cutTo >= committedLength) { "cutTo $cutTo below the committed length $committedLength" }
        val len0 = file.length()
        if (len0 < committedLength) throw IOException("${file.name}: $len0 bytes, the committed length is $committedLength")
        // shorter than a length a generation or the map still uses: bytes a header points to are gone – never append
        // there (the caller falls back to the full rewrite)
        if (len0 < cutTo) throw IOException("${file.name}: $len0 bytes, a header in use needs $cutTo")
        val readers = ArrayList<PmTiles.Reader>()
        try {
            for (i in inputs) readers += PmTiles.Reader(i.file)
            for (r in readers) {
                if (r.header.tileType != header.tileType || r.header.tileCompression != header.tileCompression)
                    throw PmTiles.IncompatibleException("${r.file.path}: tile type ${r.header.tileType}/compression " +
                        "${r.header.tileCompression} differs from ${file.path} (${header.tileType}/${header.tileCompression})")
            }
            val (oldEntries, oldMeta) = View(file, header).use { v -> v.entries() to (if (metadataJson == null) v.metadata() else null) }
            // tile id → (input, entry); -1 = the archive itself (offset stays); later inputs override earlier ones
            val chosen = java.util.TreeMap<Long, Pair<Int, Entry>>()
            fun take(idx: Int, entries: List<Entry>, keep: (Int, Int, Int) -> Boolean, name: String) {
                for (e in entries) {
                    if (e.runLength > 1_000_000) throw IOException("$name: run of ${e.runLength} tiles not supported")
                    for (id in e.tileId until e.tileId + e.runLength) {
                        val (z, x, y) = PmTiles.tileIdToZxy(id)
                        if (keep(z, x, y)) chosen[id] = idx to Entry(id, e.offset, e.length, 1)
                    }
                }
            }
            take(-1, oldEntries, keepOld, file.name)
            readers.forEachIndexed { idx, r -> take(idx, r.entries(), inputs[idx].keep, r.file.name) }
            if (chosen.isEmpty()) return null

            // cut a crash's tail; new data starts there
            if (len0 > cutTo) RandomAccessFile(file, "rw").use { it.setLength(cutTo); it.fd.sync() }
            val start = cutTo
            val base = start - header.dataOffset // data offset of the first appended byte
            val newOffset = HashMap<Pair<Int, Long>, Long>()
            val copies = ArrayList<LongArray>() // input, source offset, length – in output order, adjacent ones joined
            val outEntries = ArrayList<Entry>()
            var appendedData = 0L
            val perInput = LongArray(readers.size)
            val contents = HashSet<Long>()
            var referenced = 0L
            var minZ = 99; var maxZ = 0
            var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
            for ((id, pair) in chosen) {
                val (idx, e) = pair
                val off = if (idx < 0) e.offset else newOffset.getOrPut(idx to e.offset) {
                    val o = base + appendedData
                    appendedData += e.length; perInput[idx] += e.length
                    val last = copies.lastOrNull()
                    if (last != null && last[0] == idx.toLong() && last[1] + last[2] == e.offset) last[2] += e.length
                    else copies += longArrayOf(idx.toLong(), e.offset, e.length)
                    o
                }
                if (contents.add(off)) referenced += e.length
                val last = outEntries.lastOrNull()
                if (last != null && last.offset == off && last.length == e.length && last.tileId + last.runLength == id) {
                    outEntries[outEntries.size - 1] = last.copy(runLength = last.runLength + 1)
                } else outEntries += Entry(id, off, e.length, 1)
                val (z, x, y) = PmTiles.tileIdToZxy(id)
                minZ = minOf(minZ, z); maxZ = maxOf(maxZ, z)
                val n = (1 shl z).toDouble()
                minX = minOf(minX, x / n); maxX = maxOf(maxX, (x + 1) / n); minY = minOf(minY, y / n); maxY = maxOf(maxY, (y + 1) / n)
            }
            val (root, leaves) = PmTiles.buildDirectories(outEntries)
            val meta = PmTiles.gzip((metadataJson ?: oldMeta ?: "{}").toByteArray(Charsets.UTF_8))
            val b = bounds ?: doubleArrayOf(minX * 360 - 180, latOfY(maxY), maxX * 360 - 180, latOfY(minY))
            fun e7(d: Double) = Math.round(d * 1e7).toInt()
            val dirStart = start + appendedData
            val leafOff = dirStart
            val rootOff = leafOff + leaves.size
            val metaOff = rootOff + root.size
            val end = metaOff + meta.size
            val h = Header(rootOff, root.size.toLong(), metaOff, meta.size.toLong(), leafOff, leaves.size.toLong(),
                header.dataOffset, dirStart - header.dataOffset, chosen.size.toLong(), outEntries.size.toLong(),
                contents.size.toLong(), false, PmTiles.COMPRESSION_GZIP, header.tileCompression, header.tileType, minZ, maxZ,
                e7(b[0]), e7(b[1]), e7(b[2]), e7(b[3]), minZ, e7((b[0] + b[2]) / 2), e7((b[1] + b[3]) / 2))
            FileOutputStream(file, true).use { fo ->
                if (fo.channel.size() != start) throw IOException("${file.name}: ${fo.channel.size()} bytes, appending at $start")
                var w = 0L; var told = 0L
                for (c in copies) {
                    readers[c[0].toInt()].copyTo(c[1], c[2], fo); w += c[2]
                    if (w - told >= PmTiles.WRITTEN_STEP) { written(w); told = w }
                }
                written(w)
                fo.write(leaves); fo.write(root); fo.write(meta)
                fo.flush(); fo.fd.sync()
            }
            val length = file.length()
            if (length != end) throw IOException("${file.name}: $length bytes after the append, $end expected")
            val dead = length - header.dataOffset - referenced - leaves.size - root.size - meta.size
            return Result(h, length, chosen.size.toLong(), minZ, maxZ, perInput.toList(), dead, end - start)
        } finally {
            readers.forEach { r -> try { r.close() } catch (e: IOException) { /* expected: closing a read-only file */ } }
        }
    }

    private fun latOfY(yFrac: Double) = Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(Math.PI * (1 - 2 * yFrac))))
}
