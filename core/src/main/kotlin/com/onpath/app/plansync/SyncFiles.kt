package com.onpath.app.plansync

import com.onpath.app.data.AtomicFiles
import com.onpath.app.debug.Problems
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncLedger
import java.io.File

/**
 * Which synced item is which tour on this phone: item id ⇄ tour uuid (the tour's stable id, data/TourDb), plus the items
 * whose remote change is not in the tour yet ([pending] – the next pass brings it in; until then the tour is not read
 * back into the ledger, so a half-done import never overwrites the other side).
 *
 * Text form: header `onpath-sync-links 1`, then per link `<item id> <tour uuid> <p|->`. Unreadable lines are dropped
 * (a lost link only means the tour is uploaded once more as a new item – nothing is lost on the phone).
 */
class SyncLinks private constructor(private val byItem: LinkedHashMap<String, String>, private val pend: MutableSet<String>,
                                    private val star: MutableMap<String, Boolean> = HashMap(),
                                    private val base: MutableMap<String, Pair<String?, String?>> = HashMap()) {
    val pending: Set<String> get() = pend
    val all: Map<String, String> get() = byItem

    fun tourOf(item: String): String? = byItem[item]
    fun itemOf(tour: String): String? = byItem.entries.firstOrNull { it.value == tour }?.key
    fun isPending(item: String) = item in pend

    fun link(item: String, tour: String) {
        byItem.entries.removeAll { it.value == tour && it.key != item }
        byItem[item] = tour
    }
    fun unlink(item: String) { byItem.remove(item); pend.remove(item); star.remove(item); base.remove(item) }

    /**
     * [item] changed on the other side and waits to come in; [agreedStar] = the star both sides had before (owner:
     * a star set here meanwhile survives the import). The first one counts while it waits.
     */
    fun markPending(item: String, agreedStar: Boolean? = null, agreed: SyncItem? = null) {
        if (item !in pend && agreedStar != null) star[item] = agreedStar
        // what both sides had before the change came (its name and plan): a change made here while it waits is told apart from
        // the change still to come in (random sync days, bug A: a rename here was overwritten by the import)
        if (item !in pend && agreed != null && !agreed.deleted && agreed.isUserItem) base[item] = agreed.title to agreed.plan
        pend += item
    }
    fun done(item: String) { pend -= item; star.remove(item); base.remove(item) }

    /** The name and plan both sides had when [item] went pending; null = not known (an older file, a new route). */
    fun agreed(item: String): Pair<String?, String?>? = base[item]

    /** The star both sides had when [item] went pending; null = not known. */
    fun agreedStar(item: String): Boolean? = star[item]

    fun write(): String = buildString {
        append(HEADER).append('\n')
        for ((i, t) in byItem) {
            append(i).append(' ').append(t).append(' ').append(if (i in pend) 'p' else '-')
            if (i in pend) star[i]?.let { append(if (it) " s1" else " s0") }
            append('\n')
        }
        // pending items without a tour yet (a new remote plan whose import failed)
        for (i in pend) if (i !in byItem) append(i).append(' ').append(NONE).append(" p\n")
        // what both sides had for a pending item: `b <id> <name> <plan>` (Base64url, `-` = none) – an older reader skips these
        // lines (their first word is no item id), nothing else changes
        for ((i, b) in base) if (i in pend) append("b ").append(i).append(' ').append(enc(b.first)).append(' ').append(enc(b.second)).append('\n')
    }

    companion object {
        const val HEADER = "onpath-sync-links 1"
        private const val NONE = "-"

        fun empty() = SyncLinks(LinkedHashMap(), LinkedHashSet())

        private fun enc(v: String?): String = v?.let { java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray(Charsets.UTF_8)) } ?: NONE
        private fun dec(v: String): String? = if (v == NONE) null else runCatching { String(java.util.Base64.getUrlDecoder().decode(v), Charsets.UTF_8) }
            .onFailure { Problems.warn("sync", "A pending route's agreed state not read – it comes in as before", it) }.getOrNull()

        fun read(text: String?): SyncLinks {
            val out = empty()
            val lines = text.orEmpty().split('\n').filter { it.isNotBlank() }
            if (lines.firstOrNull() != HEADER) return out
            for (l in lines.drop(1)) {
                val p = l.split(' ')
                if (p.size == 4 && p[0] == "b" && SyncFormat.isId(p[1])) { out.base[p[1]] = dec(p[2]) to dec(p[3]); continue }
                if (p.size !in 3..4 || !SyncFormat.isId(p[0])) continue
                if (p[1] != NONE) out.byItem[p[0]] = p[1]
                if (p[2] == "p") out.pend += p[0]
                when (p.getOrNull(3)) { "s1" -> out.star[p[0]] = true; "s0" -> out.star[p[0]] = false }
            }
            return out
        }
    }
}

/** The pairing as stored: the code (holds the secret) and when it was made. */
data class Pairing(val code: String, val since: Long) {
    val secret: ByteArray? get() = PairCode.parse("pair=$code")
}

/**
 * The plan sync's own files in the app's private storage (`files/sync/`, docs/design/web-sync.md): the pairing,
 * this install's device id, the ledger, the links, the last good sync and the marks of routes from the browser ([marks]). Every file is written atomically (temp file,
 * flushed to disk, then renamed), so a crash leaves the old or the new file – never half of one. Only device.txt goes into
 * Android's backup and device transfer (res/xml/backup_rules.xml, data_extraction_rules.xml; A-017: a reinstalled phone
 * keeps its device id, so the browser opens its old folder again); everything else stays out – a restored phone must
 * not reuse an old mailbox. Reading never throws.
 */
class SyncFiles(val dir: File) {
    private val pairFile = File(dir, "pair.txt")
    private val deviceFile = File(dir, "device.txt")
    private val ledgerFile = File(dir, "ledger.txt")
    private val linksFile = File(dir, "links.txt")
    private val statusFile = File(dir, "status.txt")
    private val endedFile = File(dir, "ended.txt")
    private val marksFile = File(dir, "marks.txt")
    private val scanFile = File(dir, "scan.txt")
    private val datesFile = File(dir, "dates.txt")

    /** Routes from the browser not opened yet (My routes: a "New" / "Changed" tag); one instance per folder user. */
    val marks = SyncMarks({ readOurs(marksFile, SyncMarks.HEADER) }, { write(marksFile, it) })

    fun pairing(): Pairing? {
        val lines = read(pairFile)?.lines() ?: return null
        if (lines.firstOrNull() != PAIR_HEADER) { Problems.warn("sync", "Pairing file unreadable – not paired"); return null }
        val code = lines.firstOrNull { it.startsWith("code ") }?.removePrefix("code ")?.trim() ?: return null
        val since = lines.firstOrNull { it.startsWith("since ") }?.removePrefix("since ")?.trim()?.toLongOrNull() ?: 0
        return Pairing(code, since).takeIf { it.secret != null }
    }

    fun savePairing(secret: ByteArray, now: Long) =
        write(pairFile, "$PAIR_HEADER\ncode ${PairCode.encode(secret)}\nsince $now\n")

    fun forgetPairing() { if (pairFile.exists() && !pairFile.delete()) throw java.io.IOException("pairing file not removed") }

    /** This install's device id (8 random bytes, made once; [random] gives them). */
    fun device(random: (Int) -> ByteArray): String {
        read(deviceFile)?.trim()?.takeIf { SyncFormat.isDevice(it) }?.let { return it }
        val d = SyncFormat.newDevice(random(SyncFormat.DEVICE_BYTES))
        write(deviceFile, d + "\n")
        return d
    }

    fun ledger(): SyncLedger = SyncLedger.read(readOurs(ledgerFile, SyncLedger.HEADER + " "))
    fun saveLedger(l: SyncLedger) = write(ledgerFile, l.write())

    fun links(): SyncLinks = SyncLinks.read(readOurs(linksFile, SyncLinks.HEADER))
    fun saveLinks(l: SyncLinks) = write(linksFile, l.write())

    /** When the last sync round ended well (ms), 0 = never. */
    fun lastOk(): Long = read(statusFile)?.lines()?.firstOrNull { it.startsWith("ok ") }?.removePrefix("ok ")?.trim()?.toLongOrNull() ?: 0
    fun saveLastOk(ms: Long) = write(statusFile, "ok $ms\n")

    /** When the pairing was ended in the browser (ms) and the user has not looked at Browser sync since; 0 = no. */
    fun ended(): Long = read(endedFile)?.trim()?.toLongOrNull() ?: 0
    fun saveEnded(ms: Long) = write(endedFile, "$ms\n")
    fun clearEnded() { if (endedFile.exists() && !endedFile.delete()) throw java.io.IOException("ended file not removed") }

    /** The dates of tours that came before 2026-12-27 were corrected on this install (PlanSyncPass.correctDates, once). */
    fun datesCorrected(): Boolean = datesFile.exists()
    fun saveDatesCorrected() = write(datesFile, "1\n")

    /** A pairing scan (JOIN) still waiting for its browser's hello ([PairScan]); null = none. */
    fun scan(): PairScan? {
        val text = read(scanFile) ?: return null
        return PairScan.read(text) ?: run { Problems.warn("sync", "Pairing scan file unreadable – not waiting for a browser"); null }
    }
    fun saveScan(s: PairScan) = write(scanFile, s.write())
    fun clearScan() { if (scanFile.exists() && !scanFile.delete()) throw java.io.IOException("scan file not removed") }

    private fun read(f: File): String? = try {
        if (f.isFile) f.readText() else null
    } catch (e: Exception) {
        Problems.warn("sync", "Sync file ${f.name} unreadable", e); null
    }

    /**
     * [read] for a file that starts with [header]: one that is there without it (empty, cut, garbage – the app never
     * writes such a file) reads as before – its reader starts empty, a ledger keeps the lines – and is reported, so a
     * damaged sync file is never silent. A newer app's ledger has the header and is not reported.
     */
    private fun readOurs(f: File, header: String): String? = read(f)?.also { text ->
        if (!text.trimStart().startsWith(header)) Problems.warn("sync", "Sync file ${f.name} damaged – read as empty")
    }

    /**
     * Temp file (one per write) → flushed to disk → moved over the old one in one step. Throws on failure (disk full):
     * the caller reports it. The folder check tolerates another writer creating it at the same moment (field bug:
     * "sync folder not created" when two writers raced).
     */
    private fun write(f: File, text: String) {
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw java.io.IOException("sync folder not created")
        AtomicFiles.writeText(f, text)
    }

    /**
     * Runs [block] alone among all users of this sync folder in the process: a whole pass reads the ledger and links,
     * changes them and writes them back, so two passes at once (two app screens = two view models = two PlanSync
     * workers, field bug) would lose one pass's changes. Reentrant.
     */
    fun <T> exclusive(block: () -> T): T = synchronized(lockOf(dir)) { block() }

    init {
        // temp files a crash or kill left behind (ours only, older than an hour) – quiet
        try { if (dir.isDirectory) AtomicFiles.cleanStaleTemps(dir) } catch (e: Exception) {
            Problems.warn("sync", "Old temp files in the sync folder not checked", e)
        }
    }

    companion object {
        const val DIR = "sync"
        private const val PAIR_HEADER = "onpath-pair 1"
        private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()
        private fun lockOf(dir: File): Any = locks.getOrPut(dir.absoluteFile.normalize().path) { Any() }
    }
}
