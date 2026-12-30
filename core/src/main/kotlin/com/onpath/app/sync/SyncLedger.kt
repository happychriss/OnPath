package com.onpath.app.sync

import com.onpath.app.debug.Problems
import com.onpath.app.wire.Base64Url
import com.onpath.app.routing.PlanCode

/**
 * One device's synced items and where it stands in the mailbox – the whole local side of the plan sync, pure and
 * shared (docs/design/web-sync.md). The app keeps [write]'s text in its private storage, the web planner in
 * IndexedDB; both run the same steps:
 *
 *   1. GET the mailbox since [since] → [apply] (decrypts, merges, moves [since])
 *   2. for each of [outbox]: [seal] → PUT with base revision = entry.rev → [acked]; a 409 (someone wrote first) just
 *      means: run step 1 again, the merge keeps both versions
 *
 * Text format (version 1): a header line `onpath-sync 1 <since>`, then one line per item
 * `<rev> <d|-> <item bytes as Base64url>` (d = dirty). Reading never throws and never drops what it cannot read: such
 * lines are written back unchanged ([unreadable]), so a damaged or newer store loses nothing.
 */
class SyncLedger private constructor(
    entries: Map<String, SyncEntry>,
    since: Long,
    private val unread: List<String>,
) {
    var entries: Map<String, SyncEntry> = entries
        private set

    /** The mailbox revision read up to. */
    var since: Long = since
        private set

    /** Lines that could not be read (kept as they are). */
    val unreadable: Int get() = unread.size

    /** Saved plans, newest first (no tombstones, no device hellos). */
    fun plans(): List<SyncItem> = entries.values.map { it.item }
        .filter { it.kind == SyncItem.PLAN && !it.deleted }
        .sortedWith(compareByDescending<SyncItem> { it.updatedAt }.thenBy { it.id })

    /** Synced imported tracks, newest first (no tombstones). */
    fun tracks(): List<SyncItem> = entries.values.map { it.item }
        .filter { it.kind == SyncItem.TRACK && !it.deleted }
        .sortedWith(compareByDescending<SyncItem> { it.updatedAt }.thenBy { it.id })

    /** Kept favourite places (§5.4): live place items with a line, not the home, newest first. */
    fun places(): List<SyncItem> = entries.values.map { it.item }
        .filter { SyncPlaces.live(it) && it.id != SyncPlaces.HOME_ID }
        .sortedWith(compareByDescending<SyncItem> { it.updatedAt }.thenBy { it.id })

    /** „Zuhause“ (§5.4): the live home item with a line, or null. */
    fun home(): SyncItem? = entries[SyncPlaces.HOME_ID]?.item?.takeIf { SyncPlaces.live(it) }

    /**
     * Keeps a favourite place ([line] = its SearchStore line): the item [SyncPlaces.itemId] of the line – new, or live
     * again after a tombstone; nothing changes when it is kept already. Null when the line is not a place line.
     */
    fun keepPlace(line: String, now: Long, device: String): SyncItem? {
        val l = SyncPlaces.clean(line) ?: return null
        val id = SyncPlaces.itemId(l)
        val old = entries[id]
        if (old != null && SyncPlaces.live(old.item) && old.item.place == l) return old.item
        return put(SyncItem(id, stamp(old, now), device, kind = SyncItem.PLACE, place = l), old)
    }

    /** A favourite no longer kept: its tombstone, carrying its line (§5.4). False when [id] is no live kept place. */
    fun unkeepPlace(id: String, now: Long, device: String): Boolean {
        val old = entries[id]?.takeIf { SyncPlaces.live(it.item) } ?: return false
        put(SyncItem(id, stamp(old, now), device, deleted = true, kind = SyncItem.PLACE, place = old.item.place), old)
        return true
    }

    /**
     * „Als Zuhause festlegen“ ([line]) / „Zuhause entfernen“ (null): the one home item – a new version replaces the old
     * home, its tombstone carries the old line. False when [line] is not a place line or nothing changes.
     */
    fun setHome(line: String?, now: Long, device: String): Boolean {
        val old = entries[SyncPlaces.HOME_ID]
        if (line == null) {
            if (old == null || !SyncPlaces.live(old.item)) return false
            put(SyncItem(SyncPlaces.HOME_ID, stamp(old, now), device, deleted = true, kind = SyncItem.PLACE, place = old.item.place), old)
            return true
        }
        val l = SyncPlaces.clean(line) ?: return false
        if (old != null && SyncPlaces.live(old.item) && old.item.place == l) return false
        put(SyncItem(SyncPlaces.HOME_ID, stamp(old, now), device, kind = SyncItem.PLACE, place = l), old)
        return true
    }

    /** The other paired devices that said hello (newest first). */
    fun devices(myDevice: String): List<SyncItem> = entries.values.map { it.item }
        .filter { it.kind == SyncItem.DEVICE && !it.deleted && it.device != myDevice }
        .sortedByDescending { it.updatedAt }

    /** Items still to upload – without one whose plan code is longer than an item holds: it stays here as it is, the others go. */
    fun outbox(): List<SyncEntry> = entries.values.filter { it.dirty && !tooLong(it.item) }

    /** Says in the problem log which changed items [outbox] leaves here; once per item and app run. */
    fun reportTooLong() {
        for (e in entries.values) if (e.dirty && tooLong(e.item) && saidTooLong.add(e.item.id))
            Problems.warn("sync", "A route's plan code has ${e.item.plan?.length} characters – over ${SyncFormat.MAX_PLAN}, not sent, kept here")
    }

    private fun tooLong(i: SyncItem) = (i.plan?.length ?: 0) > SyncFormat.MAX_PLAN

    fun get(id: String): SyncItem? = entries[id]?.item

    /**
     * Saves a plan: a new one under [id] (from [SyncFormat.newId]) or a new version of an existing one. [routing] /
     * [routingData] = this side's routing fingerprint and the plan's routing data dates (fields 7, 8; null = unknown).
     * [favourite] = starred (field 9); null = keep what the item said (a caller without stars – the page's Save – never
     * takes a star away). [overview] = the planner's overview line per day (field 13, [PlanOverview.makeDays]); null = none
     * of its own. The derived parts pass on by themselves, day by day (captain „the day is the unit“: the phone
     * never writes them, it passes them on): a [plan] without day numbers takes the stored version's for each day whose key is
     * the same ([PlanCode.carryDerived]), and with no [overview] the stored version's pieces of those days stay
     * ([PlanOverview.pass]) – a changed day loses only its own. Returns the stored item, or null when [id] is not an item id
     * or [plan] is longer than an item holds ([SyncFormat.MAX_PLAN]): the stored version stays, nothing is cut.
     */
    fun save(id: String, plan: String, title: String?, now: Long, device: String,
             routing: String? = null, routingData: String? = null, favourite: Boolean? = null, overview: String? = null): SyncItem? {
        if (!SyncFormat.isId(id)) return null
        val old = entries[id]
        val before = old?.item?.takeIf { it.kind == SyncItem.PLAN && !it.deleted }
        val code = PlanCode.carryDerived(plan, before?.plan)
        if (code.length > SyncFormat.MAX_PLAN) {
            Problems.warn("sync", "Plan code of ${code.length} characters – over ${SyncFormat.MAX_PLAN}, not saved for the sync")
            return null
        }
        val line = overview ?: PlanOverview.pass(code, before?.overview)
        return put(SyncItem(id, stamp(old, now), device, kind = SyncItem.PLAN, title = title, plan = code,
            routing = routing, routingData = routingData, favourite = favourite ?: starOf(old), overview = line), old)
    }

    /**
     * Saves an imported track ([track] = [TrackCode] bytes as Base64url, from [TrackCode.fit]): a new one under [id] or
     * a new version. [favourite] as in [save]. Returns the stored item, or null when [id] is not an item id.
     */
    fun saveTrack(id: String, track: String, title: String?, now: Long, device: String, favourite: Boolean? = null): SyncItem? {
        if (!SyncFormat.isId(id)) return null
        val old = entries[id]
        return put(SyncItem(id, stamp(old, now), device, kind = SyncItem.TRACK, title = title, track = track,
            favourite = favourite ?: starOf(old)), old)
    }

    /** The star a live item said (field 9); null for none / a tombstone. */
    private fun starOf(old: SyncEntry?): Boolean? = old?.item?.takeIf { !it.deleted && it.isUserItem }?.favourite

    /**
     * Stars a saved plan or track or takes the star away – an edit like [rename]: a new version, the
     * conflict rule as for any edit (SyncMerge.reconcile). False when there is no live plan / track under [id]; nothing
     * changes when it already says [favourite].
     */
    fun setFavourite(id: String, favourite: Boolean, now: Long, device: String): Boolean {
        val old = entries[id]?.takeIf { !it.item.deleted && it.item.isUserItem } ?: return false
        if (old.item.favourite == favourite) return true
        // star only: on top of a version that is in the mailbox and not changed here since (or star-only already) –
        // field 10 says so, and a conflict then never makes a copy (SyncMerge.reconcile); after another change here
        // it is a normal edit
        val base = if ((!old.dirty || SyncMerge.starOnly(old)) && old.rev > 0) old.rev else null
        put(old.item.copy(favourite = favourite, updatedAt = stamp(old, now), device = device, starBase = base), old)
        return true
    }

    /**
     * A tour moved in from another folder (the web's Without phone, the folder "Neu verbinden" closed): moving is not an
     * edit (owner, docs/design/sync-research-2026-11-12.md rule 5) – the item keeps its updatedAt, device and
     * routing fields, it is never stamped newer. Not here yet → added as it is, to upload (base 0). Here with the same
     * content → nothing changes (not to upload). Here with other content → what is here stays; the moved version is
     * kept as a copy to upload, so nothing is lost and nothing here is pushed away. Only live plans and tracks move;
     * returns false for anything else.
     */
    fun take(item: SyncItem): Boolean {
        if (!item.isUserItem || item.deleted || !SyncFormat.isId(item.id)) return false
        val here = entries[item.id]
        when {
            here == null -> entries = entries + (item.id to SyncEntry(item.copy(starBase = null), 0, dirty = true))
            here.item.sameContent(item) -> Unit
            else -> {
                val c = SyncMerge.copyOf(item.copy(starBase = null))
                if (c.id !in entries) entries = entries + (c.id to SyncEntry(c, 0, dirty = true))
            }
        }
        return true
    }

    /** Renames a saved plan or track; false when there is none under [id]. */
    fun rename(id: String, title: String?, now: Long, device: String): Boolean {
        val old = entries[id]?.takeIf { !it.item.deleted && it.item.isUserItem } ?: return false
        put(old.item.copy(title = title, updatedAt = stamp(old, now), device = device, starBase = null), old)
        return true
    }

    /** Deletes a saved plan or track (a tombstone that reaches the other devices); false when there is none. */
    fun delete(id: String, now: Long, device: String): Boolean {
        val old = entries[id]?.takeIf { !it.item.deleted } ?: return false
        put(SyncItem(id, stamp(old, now), device, deleted = true, kind = old.item.kind), old)
        return true
    }

    /**
     * This device's hello (its name for the other side's "Paired with …" and its [role]: [SyncItem.ROLE_PHONE] /
     * [SyncItem.ROLE_BROWSER], so a browser tells the phone's hello from other browsers'); written again only when it
     * changes. [role] null = say none (an older caller) – an existing role is then kept as it is. [tours] = the phone's live
     * tours (field 14, owner); null = say none – an existing count is kept.
     */
    fun hello(device: String, name: String, now: Long, role: Int? = null, tours: Int? = null) {
        val id = SyncFormat.deviceItemId(device)
        val old = entries[id]
        if (old != null && !old.item.deleted && old.item.name == name && (role == null || old.item.role == role) &&
            (tours == null || old.item.tours == tours)) return
        put(SyncItem(id, stamp(old, now), device, kind = SyncItem.DEVICE, name = name, role = role ?: old?.item?.role,
            tours = tours ?: old?.item?.tours?.takeIf { !old.item.deleted }), old)
    }

    /**
     * Reads one mailbox page: [blobs] = (item id, revision, blob), [upTo] = the revision the page covers. Returns how
     * many blobs could not be opened (wrong key, damaged, a newer format) – they are skipped, the caller reports them.
     */
    fun apply(keys: SyncKeys, blobs: List<Triple<String, Long, ByteArray>>, upTo: Long, aead: Aead = AesGcm): Int {
        var bad = 0
        val remote = blobs.mapNotNull { (id, rev, blob) ->
            SyncFormat.open(keys, id, blob, aead)?.let { RemoteItem(it, rev) } ?: run { bad++; null }
        }
        entries = SyncMerge.reconcile(entries, remote)
        since = maxOf(since, upTo)
        return bad
    }

    /** The blob to upload for [entry]; [nonce] = 12 fresh random bytes. */
    fun seal(keys: SyncKeys, entry: SyncEntry, nonce: ByteArray, aead: Aead = AesGcm): ByteArray =
        SyncFormat.seal(keys, entry.item, nonce, aead)

    /** The mailbox stored [sent] (the item of an [outbox] entry) as revision [rev]. */
    fun acked(sent: SyncItem, rev: Long) {
        val e = entries[sent.id] ?: return
        entries = entries + (sent.id to SyncMerge.acked(e, sent, rev))
    }

    /**
     * Unpaired: the plans stay on this device, everything else about the mailbox is forgotten – device hellos and
     * tombstones go, every plan is marked to upload again, so a new pairing brings them all to the other side.
     */
    fun forget() {
        entries = entries.filterValues { it.item.isUserItem && !it.item.deleted }
            .mapValues { SyncEntry(it.value.item.copy(starBase = null), 0, dirty = true) }
        since = 0
    }

    /**
     * The mailbox lost its history (idle purge, a reset database – it was claimed again, or its revision
     * fell below [since]): read it from the start and upload every live item again, this device's hello included.
     * Nothing is dropped; the merge keeps both versions where the other side changed an item meanwhile.
     */
    fun restart() {
        entries = entries.filterValues { !it.item.deleted }.mapValues { SyncEntry(it.value.item.copy(starBase = null), 0, dirty = true) }
        since = 0
    }

    fun write(): String = buildString {
        append(HEADER).append(' ').append(VERSION).append(' ').append(since).append('\n')
        for (e in entries.values) {
            append(e.rev).append(' ').append(if (e.dirty) 'd' else '-').append(' ')
                .append(Base64Url.encode(SyncFormat.encode(e.item))).append('\n')
        }
        for (l in unread) append(l).append('\n')
    }

    private fun stamp(old: SyncEntry?, now: Long) = maxOf(now, (old?.item?.updatedAt ?: 0) + 1)

    private fun put(item: SyncItem, old: SyncEntry?): SyncItem {
        entries = entries + (item.id to SyncEntry(item, old?.rev ?: 0, dirty = true))
        return item
    }

    companion object {
        private val saidTooLong = HashSet<String>()
        const val HEADER = "onpath-sync"
        const val VERSION = 1

        fun empty() = SyncLedger(emptyMap(), 0, emptyList())

        /** The ledger in [text] (from [write]); empty or unknown text gives an empty ledger. Never throws. */
        fun read(text: String?): SyncLedger {
            val lines = text.orEmpty().split('\n').filter { it.isNotBlank() }
            val head = lines.firstOrNull()?.split(' ')
            if (head == null || head.size < 3 || head[0] != HEADER || head[1].toIntOrNull() != VERSION) {
                return SyncLedger(emptyMap(), 0, lines) // not ours, damaged or a newer store: keep it all, start empty
            }
            val entries = LinkedHashMap<String, SyncEntry>()
            val unread = ArrayList<String>()
            for (l in lines.drop(1)) {
                val p = l.split(' ')
                val rev = p.getOrNull(0)?.toLongOrNull()
                val item = p.getOrNull(2)?.let(Base64Url::decode)?.let { SyncFormat.decode(it, maxPlan = Int.MAX_VALUE) }
                if (p.size != 3 || rev == null || rev < 0 || item == null || !SyncFormat.isId(item.id)) { unread += l; continue }
                entries[item.id] = SyncEntry(item, rev, dirty = p[1] == "d")
            }
            return SyncLedger(entries, head[2].toLongOrNull()?.coerceAtLeast(0) ?: 0, unread)
        }
    }
}
