package com.onpath.app.sync

import com.onpath.app.wire.Base64Url

/**
 * The pairing code (web planner phase 2, docs/design/web-sync.md): the browser shows it as a QR code, the app scans
 * it once – like WhatsApp Web. It carries one random secret that phone and browser then share; the secret never goes
 * to a server (it sits after "#" in the link). Everything else is derived from it ([SyncKeys]).
 *
 * Link: `<web planner>/#pair=<code>`. Format version 1 (bytes, then Base64url without padding, 44 characters):
 * version (1), secret (32 bytes). A newer version may append fields; version-1 readers ignore bytes after the secret.
 *
 * Reading never throws: anything else is null. Only text with "pair=" is read (a bare plan code also starts with
 * byte 1, so a bare code would be ambiguous).
 */
object PairCode {
    const val VERSION = 1
    const val SECRET_BYTES = 32
    private const val MARKER = "pair="

    /** The code for [secret] (32 random bytes from the platform's secure random). */
    fun encode(secret: ByteArray): String {
        require(secret.size == SECRET_BYTES) { "pairing secret must be $SECRET_BYTES bytes" }
        return Base64Url.encode(byteArrayOf(VERSION.toByte()) + secret)
    }

    /** The pairing link at the web planner [base] (e.g. "https://plan.onpath.earth/"). */
    fun link(base: String, secret: ByteArray): String = base.substringBefore('#') + "#pair=" + encode(secret)

    /** The secret in [text] (a link with `#pair=`, or `pair=<code>`), or null. */
    fun parse(text: String): ByteArray? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 4000) return null
        val code = codeIn(t) ?: return null
        val b = Base64Url.decode(code) ?: return null
        if (b.size < 1 + SECRET_BYTES || b[0].toInt() != VERSION) return null
        return b.copyOfRange(1, 1 + SECRET_BYTES)
    }

    /**
     * The code after the first "pair=" at the start or after # ? & that has one. By hand, not with a Regex: in the browser's
     * Wasm, before its fast tier, a Regex ran out of stack on a long code, and the pairing dialog stayed open without a word.
     */
    private fun codeIn(t: String): String? {
        var at = t.indexOf(MARKER)
        while (at >= 0) {
            if (at == 0 || t[at - 1] in "#?&") {
                val start = at + MARKER.length
                var end = start
                while (end < t.length && Base64Url.isCodeChar(t[end])) end++
                if (end > start) return t.substring(start, end)
            }
            at = t.indexOf(MARKER, at + 1)
        }
        return null
    }
}

/**
 * What phone and browser derive from the shared pairing secret (HKDF-SHA256, salt "OnPath sync v1"):
 * - [mailbox]: the mailbox id – the only name the server knows the pair by (16 bytes, 22 characters).
 * - [token]: proves the right to read and write that mailbox; the server keeps only its SHA-256 (32 bytes).
 * - content key: encrypts every item (AES-256-GCM); never leaves the device.
 * - [check]: six digits both screens show, so the user sees the phone scanned this browser's code.
 */
class SyncKeys(secret: ByteArray) {
    init { require(secret.size == PairCode.SECRET_BYTES) }

    internal val mailboxBytes = derive(secret, "mailbox id", 16)
    val mailbox: String = Base64Url.encode(mailboxBytes)
    val token: String = Base64Url.encode(derive(secret, "mailbox token", 32))
    internal val content: ByteArray = derive(secret, "content key", 32)
    val check: String = derive(secret, "check digits", 4).let { b ->
        var v = 0L
        for (x in b) v = (v shl 8) or (x.toLong() and 0xff)
        (v % 1_000_000).toString().padStart(6, '0').let { it.substring(0, 3) + " " + it.substring(3) }
    }

    private fun derive(secret: ByteArray, label: String, n: Int) =
        Hkdf.derive(secret, SALT, label.encodeToByteArray(), n)

    companion object {
        private val SALT = "OnPath sync v1".encodeToByteArray()

        /** The keys for a pairing link or code, or null when [text] holds none. */
        fun of(text: String): SyncKeys? = PairCode.parse(text)?.let(::SyncKeys)
    }
}
