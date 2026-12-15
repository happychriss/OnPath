package com.onpath.app.routing

/**
 * The text under [PlanCode]: Base64url, split off PlanCode.kt (file size rule). The varint writer and reader are the
 * shared [com.onpath.app.wire.Wire] (D1, 2026-12-15). Shared with the web planner as it is (compiled into the engine).
 */
internal object PlanWire {
    /** A plan code (or one of its tags) that does not read: reported once (the exception as detail, mostly BrokenBytes), then null. */
    fun <T> damaged(what: String, e: Exception): T? {
        com.onpath.app.debug.Problems.warn("plan", what, e)
        return null
    }

    /** Base64url without padding (RFC 4648 §5), small and platform free. */
    object Base64Url {
        private const val ABC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

        fun isCodeChar(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_'

        fun encode(b: ByteArray): String = buildString {
            var i = 0
            while (i < b.size) {
                val n = minOf(3, b.size - i)
                var v = 0
                for (k in 0 until 3) v = (v shl 8) or (if (k < n) b[i + k].toInt() and 0xff else 0)
                for (k in 0..n) append(ABC[(v shr (18 - 6 * k)) and 0x3f])
                i += 3
            }
        }

        fun decode(s: String): ByteArray? {
            if (s.length % 4 == 1) return null
            val out = ByteArray(s.length * 3 / 4)
            var o = 0
            var v = 0
            var bits = 0
            for (c in s) {
                val d = ABC.indexOf(c)
                if (d < 0) return null
                v = (v shl 6) or d; bits += 6
                if (bits >= 8) { bits -= 8; out[o++] = (v shr bits).toByte(); v = v and ((1 shl bits) - 1) }
            }
            return out.copyOf(o)
        }
    }
}
