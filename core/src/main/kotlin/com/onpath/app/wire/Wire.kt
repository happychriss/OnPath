package com.onpath.app.wire

/**
 * Broken bytes: the one error [Wire.In] throws, at the first sign of breakage (past the end, a varint longer than 9 bytes,
 * a length below 0 or beyond the bytes left). An IllegalArgumentException, so the readers' existing catches take it.
 */
class BrokenBytes(msg: String) : IllegalArgumentException(msg)

/**
 * The one byte writer and reader of the compact formats (captain 2026-12-15, D1 – were five copies): varints (7 bits a
 * byte, low first), zigzag varints and tag-length fields. Used by the plan code (PlanCode), the sync item (SyncFormat),
 * the track code (TrackCode), the overview line (PlanOverview) and the live items (LiveItem). Pure Kotlin, shared with
 * the web planner as it is (compiled into the engine).
 */
internal object Wire {
    /** Longest varint read: 9 bytes carry 63 bits, so a read number is never negative. */
    const val MAX_VARINT_BYTES = 9

    class Out(capacity: Int = 128) {
        private var buf = ByteArray(maxOf(capacity, 16))
        var size = 0
            private set
        fun byte(v: Int) { if (size == buf.size) buf = buf.copyOf(buf.size * 2); buf[size++] = v.toByte() }
        fun bytes(b: ByteArray) = b.forEach { byte(it.toInt()) }
        /** A negative value takes 10 bytes (its 64 bits) – the reader does not take it: callers write numbers ≥ 0. */
        fun varint(v: Long) { var x = v; while (x < 0 || x >= 0x80) { byte(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 }; byte(x.toInt()) }
        fun zigzag(v: Long) = varint((v shl 1) xor (v shr 63))
        fun field(tag: Int, data: ByteArray) { varint(tag.toLong()); varint(data.size.toLong()); bytes(data) }
        fun toArray() = buf.copyOf(size)
    }

    /**
     * Reads [b] from the front. Never reads past the end itself (the Wasm build of the planner need not raise an index
     * exception): anything broken throws [BrokenBytes].
     */
    class In(private val b: ByteArray) {
        private var pos = 0
        fun more() = pos < b.size
        fun left() = b.size - pos
        fun byte(): Int {
            if (pos >= b.size) throw BrokenBytes("cut off: no byte left at $pos")
            return b[pos++].toInt() and 0xff
        }
        /** A varint of at most [MAX_VARINT_BYTES] bytes – never negative. */
        fun varint(): Long {
            var result = 0L
            for (i in 0 until MAX_VARINT_BYTES) {
                val v = byte()
                result = result or ((v and 0x7f).toLong() shl (7 * i))
                if (v and 0x80 == 0) return result
            }
            throw BrokenBytes("varint longer than $MAX_VARINT_BYTES bytes at ${pos - MAX_VARINT_BYTES}")
        }
        fun zigzag(): Long { val v = varint(); return (v ushr 1) xor -(v and 1) }
        fun take(n: Int): ByteArray {
            if (n < 0 || n > left()) throw BrokenBytes("length $n with ${left()} byte(s) left")
            return b.copyOfRange(pos, pos + n).also { pos += n }
        }
        fun rest(): ByteArray = take(left())
        /** The next tag-length field as (tag, bytes). */
        fun field(): Pair<Long, ByteArray> {
            val tag = varint()
            val len = varint()
            if (len > left()) throw BrokenBytes("field $tag: length $len with ${left()} byte(s) left")
            return tag to take(len.toInt())
        }
    }
}
