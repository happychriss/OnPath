package com.onpath.app.sync

/**
 * One synced thing (docs/design/web-sync.md §5): a saved plan, an imported GPX track, a device's "hello" (its name and
 * role, so the other side can say "Paired with Pixel 8"), or a JOIN ([SyncJoin], §5.1). Deleting keeps a tombstone
 * ([deleted], no content), so the delete reaches every device.
 */
data class SyncItem(
    /** Random id (16 bytes, Base64url, 22 characters) – the server sees it as the item's name, nothing else. */
    val id: String,
    /** Last change, ms since 1970 (the device's clock). Newer wins (owner 2026-10-26). */
    val updatedAt: Long,
    /** The device that made this version (8 random bytes, Base64url, 11 characters; chosen once per install). */
    val device: String,
    val deleted: Boolean = false,
    val kind: Int = PLAN,
    val title: String? = null,
    /** The plan as the app's plan code (PlanCode.encode – the same text as in a plan link). */
    val plan: String? = null,
    /** Device name (kind [DEVICE]). */
    val name: String? = null,
    /**
     * An imported track (kind [TRACK]) as [TrackCode] bytes in Base64url – held as text so items compare by value; in
     * the item bytes it is the raw bytes (field 4).
     */
    val track: String? = null,
    /** Kind [JOIN] only: the phone's own pairing code ([PairCode] text, the part after `#pair=`). Field 5. */
    val pairCode: String? = null,
    /** Kind [DEVICE] only: who says hello – [ROLE_PHONE] / [ROLE_BROWSER]; null = unknown (an older app or page). Field 6. */
    val role: Int? = null,
    /**
     * Kind [PLAN] only: the routing fingerprint (`RoutingFingerprint`, "r1-" + 12 hex) of the side that last saved the
     * plan; null = unknown (an older app or page). Field 7. Not content: [sameContent] and the merge ignore it.
     */
    val routing: String? = null,
    /**
     * Kind [PLAN] only: the routing data dates of the tiles under the plan's points on the side that saved it
     * ([SyncRoutingData] text, "E10_N45:20752,E5_N45:20752"); null = unknown. Field 8. Not content, like [routing].
     */
    val routingData: String? = null,
    /**
     * Kinds [PLAN] / [TRACK] only: starred in My routes (owner 2026-11-13, favourites). Field 9 (one varint: 1 starred,
     * 0 not). Null = not said – an item from an older app or page, which skips the field: the reader then keeps its own
     * star (an older writer's rename never takes a star away). Content: a star change is an edit (a new version).
     */
    val favourite: Boolean? = null,
    /**
     * Kinds [PLAN] / [TRACK] only, field 10: this version changes ONLY the star of the version stored at this mailbox
     * revision (owner 2026-11-13: a star never makes a copy). A device that changed the item unseen ([SyncMerge.reconcile])
     * keeps its own change and takes the star; a delete of that very version wins over it. Null = a normal edit (or an
     * older writer). Not content: [sameContent] and the merge's content order ignore it.
     */
    val starBase: Long? = null,
    /**
     * Kind [PLACE] only, field 11: the kept place as the app's SearchStore line (id, name, kind, sub, lat, lon, ele,
     * address, source, town, village, shared – tab-separated, 6 decimals; docs/design/web-sync.md §5.4), carried as it
     * is ([SyncPlaces.clean]). A tombstone carries the line of the place it removes. Null = none / unreadable.
     */
    val place: String? = null,
    /**
     * Kind [PLAN] only, field 13: the planner's routed line of each day thinned out ([PlanOverview], Base64url of the field
     * bytes) – derived, not content: [sameContent] and the merge ignore it; each day's piece carries that day's key and a
     * reader drops the pieces of days that differ. Null = none (an older writer, a plan without a routed line). Field 12 (the
     * whole trip's line, 2026-12-04) is retired: neither written nor read.
     */
    val overview: String? = null,
    /**
     * Kind [DEVICE] only, field 14 (owner 2026-12-06: 250 tours for phone + browser together): how many tours (saved plans +
     * imported tracks, live) the phone holds – its own list, said in its hello so that a browser pairing for the first time
     * knows the number before all of them came up (30 a pass). Null = not said (an older app, a browser).
     */
    val tours: Int? = null,
    /**
     * Kind [DEVICE] only, field 15 (Chriss 2026-12-13: the planner said „open OnPath on the phone“ while the app was open and
     * a tour ran): the phone records a tour – it fetches nothing until the tour has ended. Said at the tour's start and taken
     * back at its end. Written only when true: without the field (an older app, a browser) no tour runs.
     */
    val onTour: Boolean = false,
) {
    companion object {
        const val PLAN = 1
        const val DEVICE = 2
        /** An imported GPX track (owner 2026-10-29: synced like saved plans; not recorded tours). Older readers skip it. */
        const val TRACK = 3
        /**
         * A redirect (A-017, [SyncJoin]): written by a phone that is already paired into the fresh mailbox of another
         * browser – "use my mailbox instead". Older readers skip it; it is never a user item.
         */
        const val JOIN = 4
        /**
         * A kept place (owner 2026-11-15, „Orte merken“ synced: „Ja, mit Abgleich“) – „Zuhause“ (the one item
         * [SyncPlaces.HOME_ID]) or a favourite (id [SyncPlaces.itemId] of its line). Older readers skip it; it is never
         * a user item (never copied, never a tour).
         */
        const val PLACE = 5

        /** [role] of a hello: the phone app. */
        const val ROLE_PHONE = 1
        /** [role] of a hello: a web planner page. */
        const val ROLE_BROWSER = 2
    }

    /**
     * Same content (what the user sees), ignoring who changed it when – and with what routing ([routing],
     * [routingData]: a re-save with other routing data is the same plan, never a conflict copy).
     */
    fun sameContent(o: SyncItem) =
        kind == o.kind && deleted == o.deleted && title == o.title && samePlan(plan, o.plan) && name == o.name && track == o.track &&
            pairCode == o.pairCode && role == o.role && tours == o.tours &&
            onTour == o.onTour && (favourite ?: false) == (o.favourite ?: false) && place == o.place

    /** The plan codes without their derived parts (day numbers, tags 10 / 11): new numbers alone are no new version. */
    private fun samePlan(a: String?, b: String?) =
        a == b || a != null && b != null && com.onpath.app.routing.PlanCode.withoutDerived(a) == com.onpath.app.routing.PlanCode.withoutDerived(b)

    /** A plan or a track – what the user saves, renames and deletes (copies keep the losing version of these). */
    val isUserItem: Boolean get() = kind == PLAN || kind == TRACK
}

/**
 * The item and blob formats. Pure Kotlin, shared by app and web planner; reading never throws.
 *
 * Item (the plain bytes, version 1): version (1), kind (1), id (16), device (8), updatedAt (varint ms),
 * flags (bit 0 = deleted), then optional fields until the end: tag (varint), length (varint), bytes –
 * 1 = title (UTF-8), 2 = plan code (ASCII), 3 = device name (UTF-8), 4 = track ([TrackCode] bytes, kind 3 only),
 * 5 = pairing code (ASCII, [PairCode] text, kind 4 JOIN only), 6 = role (one varint: 1 phone, 2 browser; kind 2 hello
 * only, missing = unknown), 7 = routing fingerprint (ASCII, "r1-" + 12 hex, ≤ [MAX_ROUTING]; kind 1 plan only),
 * 8 = routing data dates (ASCII, [SyncRoutingData] text, ≤ [MAX_ROUTING_DATA]; kind 1 plan only) – 7 and 8 are no
 * content (docs/design/routing-fingerprint.md "Sync fields"), 9 = favourite (one varint: 1 starred, 0 not; kinds 1 / 2
 * plan and track only, missing = not said – the reader keeps its own star; owner 2026-11-13), 10 = star base (one varint:
 * the mailbox revision whose version this one only re-stars; no content), 11 = kept place (UTF-8, the SearchStore line,
 * ≤ [MAX_PLACE] bytes; kind 5 place only, also on its tombstone – [SyncPlaces]), 12 = the whole trip's overview line of
 * 2026-12-04 (retired 2026-12-05: neither written nor read, skipped like a newer app's field), 13 = overview line per day
 * ([PlanOverview] bytes, ≤ [PlanOverview.MAX_BYTES]; kind 1 plan only, derived – no content), 14 = tour count (one varint;
 * kind 2 hello only, missing = not said – the phone's live tours, owner 2026-12-06), 15 = on tour (one varint, 1 = a tour
 * records; kind 2 hello only, missing = none – Chriss 2026-12-13). Unknown tags are skipped
 * silently (newer apps); one tag never means two things (the reader does not look at the kind).
 *
 * Blob (what the server stores, version 1): version (1), nonce (12), AES-256-GCM(item) with the 16-byte tag. The
 * additional data binds the blob to its place: version byte + mailbox id (16 bytes) + item id (16 bytes), so the
 * server cannot move a blob to another item or mailbox unnoticed.
 */
object SyncFormat {
    const val ITEM_VERSION = 1
    const val BLOB_VERSION = 1
    const val ID_BYTES = 16
    const val DEVICE_BYTES = 8
    const val MAX_TITLE = 100
    const val MAX_PLAN = 16_000
    const val MAX_NAME = 60
    /** Largest track field (bytes): a longer track is thinned until it fits ([TrackCode.fit]). */
    const val MAX_TRACK = 16_000
    /** Largest blob a client writes (the server allows a little more). */
    const val MAX_BLOB = 24_000
    /** Longest pairing code field (a version-1 code is 44 characters; newer versions may append fields). */
    const val MAX_PAIR_CODE = 200
    /** Longest routing fingerprint field (a version-1 fingerprint is 15 characters). */
    const val MAX_ROUTING = 32
    /** Longest routing data field ([SyncRoutingData]: about 13 bytes a tile, so 15 tiles). */
    const val MAX_ROUTING_DATA = 200
    /** Longest kept-place line (UTF-8 bytes; a SearchStore line is ~60–250). */
    const val MAX_PLACE = 2000

    private const val TAG_TITLE = 1
    private const val TAG_PLAN = 2
    private const val TAG_NAME = 3
    private const val TAG_TRACK = 4
    private const val TAG_PAIR_CODE = 5
    private const val TAG_ROLE = 6
    private const val TAG_ROUTING = 7
    private const val TAG_ROUTING_DATA = 8
    private const val TAG_FAVOURITE = 9
    private const val TAG_STAR_BASE = 10
    private const val TAG_PLACE = 11
    /** Field 12 (the whole trip's overview line, 2026-12-04): retired, neither written nor read. */
    private const val TAG_TRIP_OVERVIEW = 12
    private const val TAG_OVERVIEW = 13
    private const val TAG_TOURS = 14
    private const val TAG_ON_TOUR = 15
    /** The highest field this reader knows; tests read as an older app with a lower one ([decode]). */
    private const val TAG_LAST = TAG_ON_TOUR

    /** A new item id from 16 random bytes. */
    fun newId(random: ByteArray): String { require(random.size >= ID_BYTES); return B64.encode(random.copyOf(ID_BYTES)) }

    /** A new device id from 8 random bytes. */
    fun newDevice(random: ByteArray): String { require(random.size >= DEVICE_BYTES); return B64.encode(random.copyOf(DEVICE_BYTES)) }

    fun isId(s: String) = s.length == 22 && B64.decode(s)?.size == ID_BYTES
    fun isDevice(s: String) = s.length == 11 && B64.decode(s)?.size == DEVICE_BYTES

    /** The id of a device's hello item (one per device, the same on every side). */
    fun deviceItemId(device: String): String =
        B64.encode(Sha256.hash("OnPath device ".encodeToByteArray() + device.encodeToByteArray()).copyOf(ID_BYTES))

    fun encode(item: SyncItem): ByteArray {
        val out = Out()
        out.byte(ITEM_VERSION); out.byte(item.kind)
        out.bytes(B64.decode(item.id)?.takeIf { it.size == ID_BYTES } ?: throw IllegalArgumentException("bad item id"))
        out.bytes(B64.decode(item.device)?.takeIf { it.size == DEVICE_BYTES } ?: throw IllegalArgumentException("bad device id"))
        out.varint(item.updatedAt.coerceAtLeast(0))
        out.byte(if (item.deleted) 1 else 0)
        clean(item.title, MAX_TITLE)?.let { out.field(TAG_TITLE, it.encodeToByteArray()) }
        item.plan?.filter(B64::isCodeChar)?.take(MAX_PLAN)?.takeIf { it.isNotEmpty() }?.let { out.field(TAG_PLAN, it.encodeToByteArray()) }
        clean(item.name, MAX_NAME)?.let { out.field(TAG_NAME, it.encodeToByteArray()) }
        item.track?.let(B64::decode)?.takeIf { it.isNotEmpty() && it.size <= MAX_TRACK }?.let { out.field(TAG_TRACK, it) }
        item.pairCode?.takeIf { it.isNotEmpty() && it.length <= MAX_PAIR_CODE && it.all(B64::isCodeChar) }
            ?.let { out.field(TAG_PAIR_CODE, it.encodeToByteArray()) }
        item.role?.takeIf { it > 0 }?.let { r -> out.field(TAG_ROLE, Out().apply { varint(r.toLong()) }.toArray()) }
        if (item.kind == SyncItem.PLAN) {
            routingOf(item.routing)?.let { out.field(TAG_ROUTING, it.encodeToByteArray()) }
            SyncRoutingData.clean(item.routingData)?.let { out.field(TAG_ROUTING_DATA, it.encodeToByteArray()) }
            if (!item.deleted) item.overview?.let(B64::decode)?.takeIf { it.isNotEmpty() && it.size <= PlanOverview.MAX_BYTES }
                ?.let { out.field(TAG_OVERVIEW, it) }
        }
        if (item.isUserItem && !item.deleted) item.favourite?.let { f ->
            out.field(TAG_FAVOURITE, Out().apply { varint(if (f) 1 else 0) }.toArray())
        }
        if (item.isUserItem && !item.deleted) item.starBase?.takeIf { it > 0 }?.let { b ->
            out.field(TAG_STAR_BASE, Out().apply { varint(b) }.toArray())
        }
        if (item.kind == SyncItem.PLACE) SyncPlaces.clean(item.place)?.let { out.field(TAG_PLACE, it.encodeToByteArray()) }
        if (item.kind == SyncItem.DEVICE) item.tours?.takeIf { it >= 0 }?.let { n -> out.field(TAG_TOURS, Out().apply { varint(n.toLong()) }.toArray()) }
        if (item.kind == SyncItem.DEVICE && item.onTour) out.field(TAG_ON_TOUR, Out().apply { varint(1) }.toArray())
        return out.toArray()
    }

    /** The item in [bytes], or null. [knownTags] = the highest field this reader knows (tests: 12 reads as an app before field 13). */
    fun decode(bytes: ByteArray, knownTags: Int = TAG_LAST): SyncItem? = try {
        val r = In(bytes)
        if (r.byte() != ITEM_VERSION) null else {
            val kind = r.byte()
            val id = B64.encode(r.take(ID_BYTES))
            val device = B64.encode(r.take(DEVICE_BYTES))
            val at = r.varint()
            val flags = r.byte()
            var title: String? = null; var plan: String? = null; var name: String? = null; var track: String? = null
            var pairCode: String? = null; var role: Int? = null; var routing: String? = null; var routingData: String? = null
            var favourite: Boolean? = null; var starBase: Long? = null; var place: String? = null; var overview: String? = null
            var tours: Int? = null; var onTour = false
            while (r.more()) {
                val tag = r.varint()
                val len = r.varint()
                require(len in 0..r.left().toLong())
                val raw = r.take(len.toInt())
                when (if (tag > knownTags) -1L else tag) {
                    TAG_TITLE.toLong() -> title = clean(raw.decodeToString(), MAX_TITLE)
                    TAG_PLAN.toLong() -> plan = raw.decodeToString().takeIf { it.isNotEmpty() && it.length <= MAX_PLAN && it.all(B64::isCodeChar) }
                    TAG_NAME.toLong() -> name = clean(raw.decodeToString(), MAX_NAME)
                    TAG_TRACK.toLong() -> track = raw.takeIf { it.isNotEmpty() && it.size <= MAX_TRACK }?.let(B64::encode)
                    TAG_PAIR_CODE.toLong() -> pairCode = raw.decodeToString()
                        .takeIf { it.isNotEmpty() && it.length <= MAX_PAIR_CODE && it.all(B64::isCodeChar) }
                    TAG_ROLE.toLong() -> role = raw.takeIf { it.isNotEmpty() }?.let { In(it).varint() }
                        ?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
                    TAG_ROUTING.toLong() -> routing = routingOf(raw.decodeToString())
                    TAG_ROUTING_DATA.toLong() -> routingData = SyncRoutingData.clean(raw.decodeToString())
                    TAG_FAVOURITE.toLong() -> favourite = raw.takeIf { it.isNotEmpty() }?.let { In(it).varint() }
                        ?.let { v -> if (v == 1L) true else if (v == 0L) false else null } // another value: not said
                    TAG_STAR_BASE.toLong() -> starBase = raw.takeIf { it.isNotEmpty() }?.let { In(it).varint() }?.takeIf { it > 0 }
                    TAG_PLACE.toLong() -> place = SyncPlaces.clean(raw.decodeToString())
                    TAG_OVERVIEW.toLong() -> overview = raw.takeIf { it.isNotEmpty() && it.size <= PlanOverview.MAX_BYTES }?.let(B64::encode)
                    TAG_TOURS.toLong() -> tours = raw.takeIf { it.isNotEmpty() }?.let { In(it).varint() }
                        ?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()
                    TAG_ON_TOUR.toLong() -> onTour = raw.isNotEmpty() && In(raw).varint() == 1L
                    TAG_TRIP_OVERVIEW.toLong() -> Unit // retired (2026-12-05): skipped like a newer app's field
                    else -> Unit // a field from a newer app: skip it
                }
            }
            val deleted = flags and 1 != 0
            SyncItem(id, at, device, deleted, kind, title, plan, name, track, pairCode, role, routing, routingData,
                favourite.takeIf { !deleted && (kind == SyncItem.PLAN || kind == SyncItem.TRACK) },
                starBase.takeIf { !deleted && (kind == SyncItem.PLAN || kind == SyncItem.TRACK) },
                place.takeIf { kind == SyncItem.PLACE }, overview.takeIf { !deleted && kind == SyncItem.PLAN },
                tours.takeIf { kind == SyncItem.DEVICE }, onTour && kind == SyncItem.DEVICE && !deleted)
        }
    } catch (_: IndexOutOfBoundsException) {
        null // expected: cut-off bytes (damaged local store line); the caller counts it as unreadable
    } catch (_: IllegalArgumentException) {
        null // expected: lengths or numbers out of range in damaged bytes
    }

    /** The blob for [item] in the mailbox of [keys]; [nonce] = 12 fresh random bytes (never reuse one). */
    fun seal(keys: SyncKeys, item: SyncItem, nonce: ByteArray, aead: Aead = AesGcm): ByteArray {
        require(nonce.size == AesGcm.NONCE)
        val sealed = aead.seal(keys.content, nonce, aad(keys, item.id), encode(item))
        return byteArrayOf(BLOB_VERSION.toByte()) + nonce + sealed
    }

    /** The item in a [blob] stored as [itemId], or null (wrong key, damaged, moved, newer format). */
    fun open(keys: SyncKeys, itemId: String, blob: ByteArray, aead: Aead = AesGcm): SyncItem? {
        if (blob.size < 1 + AesGcm.NONCE + AesGcm.TAG || blob[0].toInt() != BLOB_VERSION || !isId(itemId)) return null
        val plain = aead.open(keys.content, blob.copyOfRange(1, 13), aad(keys, itemId), blob.copyOfRange(13, blob.size)) ?: return null
        return decode(plain)?.takeIf { it.id == itemId }
    }

    /** A title as an item keeps it (no control characters, trimmed, at most [MAX_TITLE]) – to compare with a local name. */
    fun cleanTitle(s: String?): String? = clean(s, MAX_TITLE)

    /** Base64url for blobs on the wire (the server's JSON and its D1 rows). */
    fun toText(b: ByteArray) = B64.encode(b)
    fun fromText(s: String): ByteArray? = B64.decode(s)

    private fun aad(keys: SyncKeys, itemId: String) =
        byteArrayOf(BLOB_VERSION.toByte()) + keys.mailboxBytes + (B64.decode(itemId) ?: ByteArray(0))

    /** A fingerprint as the item keeps it: code characters only ("r1-3fa9c2e81b04"), ≤ [MAX_ROUTING]; else none. */
    private fun routingOf(s: String?): String? = s?.takeIf { it.isNotEmpty() && it.length <= MAX_ROUTING && it.all(B64::isCodeChar) }

    private fun clean(s: String?, max: Int): String? =
        s?.filter { it >= ' ' }?.trim()?.take(max)?.trim()?.takeIf { it.isNotEmpty() }

    private class Out {
        private var buf = ByteArray(128)
        private var size = 0
        fun byte(v: Int) { if (size == buf.size) buf = buf.copyOf(buf.size * 2); buf[size++] = v.toByte() }
        fun bytes(b: ByteArray) = b.forEach { byte(it.toInt()) }
        fun varint(v: Long) { var x = v; while (x >= 0x80) { byte(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 }; byte(x.toInt()) }
        fun field(tag: Int, data: ByteArray) { varint(tag.toLong()); varint(data.size.toLong()); bytes(data) }
        fun toArray() = buf.copyOf(size)
    }

    private class In(private val b: ByteArray) {
        private var pos = 0
        fun more() = pos < b.size
        fun left() = b.size - pos
        fun byte(): Int = b[pos++].toInt() and 0xff
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val v = byte()
                result = result or ((v and 0x7f).toLong() shl shift)
                if (v and 0x80 == 0) return result
                shift += 7
                require(shift < 63)
            }
        }
        fun take(n: Int): ByteArray { if (n > left()) throw IndexOutOfBoundsException(); return b.copyOfRange(pos, pos + n).also { pos += n } }
    }
}

/**
 * Field 8 of a plan item (docs/design/routing-fingerprint.md "Sync fields"): the BRouter routing data the saving side
 * routed the plan with – per rd5 tile under the plan's points its creation day. Pure, shared by app and web planner.
 *
 * Text: `<tile>:<day>` joined by `,`, sorted by tile, e.g. `E10_N45:20752,E5_N45:20750` – tile = brouter.de's name
 * without ".rd5" (`[EW]<lon>_[NS]<lat>`), day = whole UTC days since 1970-01-01 of the creation time in the rd5's tail
 * ([day]). Days, not ms: brouter.de builds the files once a week, so a day tells two versions apart, compares as a plain
 * number without date parsing, and needs 5 digits instead of 13 (a plan's 1–2 tiles ≈ 13–27 bytes). Entries that do
 * not read are dropped; the text ends before [SyncFormat.MAX_ROUTING_DATA] bytes (whole entries only).
 */
object SyncRoutingData {
    private val TILE = Regex("^[EW]\\d{1,3}_[NS]\\d{1,2}$")

    /** The UTC day number (days since 1970-01-01) of a creation time in ms. */
    fun day(ms: Long): Long = Math.floorDiv(ms, 86_400_000L)

    /** The field for [days] (tile, with or without ".rd5" → day); null when none is valid. */
    fun encode(days: Map<String, Long>): String? = join(days.mapKeys { it.key.removeSuffix(".rd5") })

    /** tile (no ".rd5") → day of the text; empty for null / garbage. Never throws. */
    fun parse(text: String?): Map<String, Long> {
        val out = HashMap<String, Long>()
        for (e in text.orEmpty().split(',')) {
            val tile = e.substringBefore(':', "")
            val day = e.substringAfter(':', "").takeIf { it.length in 1..7 && it.all { c -> c in '0'..'9' } }?.toLongOrNull()
            if (day != null && TILE.matches(tile)) out[tile] = day
        }
        return out
    }

    /** The text as an item keeps it (valid entries, sorted, cut to whole entries), or null. */
    fun clean(text: String?): String? = join(parse(text))

    /**
     * The tiles of [text] whose day is newer than the own file's: [own] = tile (no ".rd5") → day of the file on this
     * device, a key with null = on the device with an unknown date (counts as older). Tiles not on the device are no
     * refresh (they load when a route needs them, then in the newest version).
     */
    fun newer(text: String?, own: Map<String, Long?>): List<String> =
        parse(text).filter { (tile, day) -> own.containsKey(tile) && (own[tile]?.let { day > it } ?: true) }.keys.sorted()

    private fun join(days: Map<String, Long>): String? {
        val sb = StringBuilder()
        for ((tile, day) in days.entries.sortedBy { it.key }) {
            if (!TILE.matches(tile) || day !in 0..9_999_999) continue
            val e = "$tile:$day"
            if (sb.length + e.length + 1 > SyncFormat.MAX_ROUTING_DATA) break
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(e)
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }
}

/**
 * JOIN – the redirect of another browser into the phone's one mailbox (A-017, docs/design/web-sync.md §5.1). Pure,
 * shared by app and web planner.
 *
 * A phone already paired with mailbox P scans the code B of another browser (laptop + desktop, a friend's PC, a browser
 * whose data was cleared). It shows B's check digits; on Pair it writes exactly one item into B's mailbox (claimed
 * first when needed): kind 4 JOIN, id [ID], device = the phone's device id, field 5 = P's pairing code (the text after
 * `#pair=`), sealed with B's keys like every item there. Nothing else goes into B, and the phone stays in P (one
 * mailbox, one ledger). The browser finds it on its next pull ([secretIn]), adopts P, deletes B and reads P from
 * revision 0. Older pages skip kind 4.
 */
object SyncJoin {
    /** The JOIN item's id: the first 16 bytes of SHA-256("OnPath join") – one JOIN per mailbox, the same everywhere. */
    val ID: String = B64.encode(Sha256.hash("OnPath join".encodeToByteArray()).copyOf(SyncFormat.ID_BYTES))

    /** The JOIN item that sends a browser to the mailbox of [phoneSecret] (the phone's own pairing secret). */
    fun item(phoneSecret: ByteArray, device: String, now: Long): SyncItem =
        SyncItem(ID, now, device, kind = SyncItem.JOIN, pairCode = PairCode.encode(phoneSecret))

    /** The pairing secret a JOIN item carries, or null when [item] is no live, valid JOIN. */
    fun secretOf(item: SyncItem?): ByteArray? =
        item?.takeIf { it.kind == SyncItem.JOIN && !it.deleted && it.id == ID }?.pairCode?.let { PairCode.parse("pair=$it") }

    /** Browser side: the phone's pairing secret when a JOIN arrived in [ledger] (its own mailbox's ledger), else null. */
    fun secretIn(ledger: SyncLedger): ByteArray? = secretOf(ledger.get(ID))
}

/**
 * Kept places in the sync (owner 2026-11-15 „Ja, mit Abgleich“; docs/design/web-sync.md §5.4). Pure, shared by app and
 * web planner.
 *
 * A kept place is an item of kind [SyncItem.PLACE] carrying the place as the app's SearchStore line (field 11), as it is:
 * - **Zuhause** is the one item [HOME_ID] per mailbox – a new home is a new version of it (it replaces the old one),
 *   „Zuhause entfernen“ is its tombstone.
 * - **A favourite** has the id [itemId] of its line, so the same place kept on two devices is one item (the same line →
 *   the same id); „★ Gemerkt“ off is its tombstone. Two lines of one place (another id, the name nearby) are two items –
 *   each device shows them once by the app's same-place rule (SavedPlaces.same).
 * - A tombstone carries the line of the place it removes (the reader finds the place by the same-place rule).
 * The conflict rule is [SyncMerge.reconcile]'s, without clocks: the mailbox's version stays, except that a live place
 * made here beats a tombstone (or a line-less version) the other side wrote without seeing it; a home made here that
 * loses to another home stays as a favourite – nothing kept is lost.
 */
object SyncPlaces {
    /** The id of the home item: the first 16 bytes of SHA-256("OnPath home") – one per mailbox, the same everywhere. */
    val HOME_ID: String = B64.encode(Sha256.hash("OnPath home".encodeToByteArray()).copyOf(SyncFormat.ID_BYTES))

    /** A favourite's item id: the first 16 bytes of SHA-256("OnPath place " + line) – the same line, the same item. */
    fun itemId(line: String): String =
        B64.encode(Sha256.hash(("OnPath place " + line).encodeToByteArray()).copyOf(SyncFormat.ID_BYTES))

    /**
     * The line as an item keeps it, or null: one line (no line break), at most [SyncFormat.MAX_PLACE] bytes, at least
     * the nine fields every SearchStore line has, a non-empty id and readable coordinates. Other fields stay as they are
     * (a newer app's extra fields travel along).
     */
    fun clean(line: String?): String? {
        val l = line?.trimEnd('\r', '\n') ?: return null
        if (l.isEmpty() || '\n' in l || '\r' in l || l.encodeToByteArray().size > SyncFormat.MAX_PLACE) return null
        val f = l.split('\t')
        if (f.size < 9 || f[0].isBlank()) return null
        val lat = f[4].toDoubleOrNull() ?: return null
        val lon = f[5].toDoubleOrNull() ?: return null
        return l.takeIf { lat in -90.0..90.0 && lon in -180.0..180.0 }
    }

    /** The place's own id in a line (its first field), or null. */
    fun key(line: String?): String? = line?.substringBefore('\t')?.takeIf { it.isNotEmpty() }

    /** [item] is a live kept place with a readable line. */
    fun live(item: SyncItem?): Boolean = item != null && item.kind == SyncItem.PLACE && !item.deleted && item.place != null
}
