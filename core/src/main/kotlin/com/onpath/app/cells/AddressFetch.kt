package com.onpath.app.cells

import com.onpath.app.data.AtomicFiles
import com.onpath.app.debug.Problems
import java.io.File

/**
 * Addresses after a failed finish step (backlog after 5946071da, captain): a join whose address install failed
 * keeps the map, but the area's address file is missing until its next version – a search there finds no house numbers.
 * At start the missing ones ([missing]: installed with addresses, file not there) are fetched again – only that one
 * file from the area's current manifest, size + sha256 checked by [download], like the suggest files
 * ([com.onpath.app.suggest.app.SuggestFetch]) – and only when the server's version is the installed one (a newer one
 * comes with the normal update, its own addresses with it). It is put in under the store's lock (the one [CellStore.apply]
 * holds while it installs or removes areas), after a last look that the area is still installed in that version and its
 * file still missing; otherwise the download is dropped. The search sees it at once: it reopens the address files when
 * their folder changed (SearchSession.ensureAddresses, AddressIndex.signature). Blocking (network); call from a
 * background thread; the caller decides about Wi-Fi. A failure is reported and tried again at the next start.
 */
class AddressFetch(
    private val store: CellStore,
    private val manifest: (CellId) -> CellManifest,
    private val download: (CellManifest.File, File) -> Unit,
) {
    constructor(store: CellStore, api: CellApi) : this(store, { api.manifest(it) }, { f, part -> api.download(f, part) })

    enum class Outcome { FETCHED, NOT_ON_SERVER, OTHER_VERSION, CHANGED, FAILED }

    /** Every missing address file fetched once; what happened per area. */
    fun fetchMissing(check: () -> Unit = {}): Map<CellId, Outcome> {
        val out = LinkedHashMap<CellId, Outcome>()
        val installed = try { store.current() } catch (e: Exception) { Problems.warn("cells", "Installed map areas not read for the address fetch", e); null }
        for (id in missing(store)) { check(); out[id] = fetchOne(id, installed?.cell(id)?.version ?: continue) }
        if (out.isNotEmpty()) Problems.info("cells", "Address files fetched again: ${out.entries.joinToString { "${it.key.id} ${it.value}" }}")
        return out
    }

    private fun fetchOne(id: CellId, version: String): Outcome {
        val dest = File(store.addressesDir, "${id.id}.sqlite")
        val part = File(store.addressesDir, ".${id.id}.sqlite.part")
        return try {
            val m = manifest(id)
            if (m.version != version) return Outcome.OTHER_VERSION
            val f = m.files.firstOrNull { it.name == "addresses/${id.id}.sqlite" } ?: return Outcome.NOT_ON_SERVER
            store.addressesDir.mkdirs()
            download(f, part)
            synchronized(store) { // CellStore.apply's lock: no area installed or removed meanwhile
                if (store.current()?.cell(id)?.version != version || dest.isFile) { part.delete(); return Outcome.CHANGED }
                AtomicFiles.replace(part, dest)
            }
            Outcome.FETCHED
        } catch (e: Exception) {
            part.delete()
            Problems.warn("cells", "Address file of map area $id not fetched again; tried again at the next start", e)
            Outcome.FAILED
        }
    }

    companion object {
        /** Installed areas that came with addresses whose file is not there (a failed finish step). */
        fun missing(store: CellStore): List<CellId> = try {
            store.current()?.cells.orEmpty().filter { it.addressBytes > 0 && !File(store.addressesDir, "${it.id.id}.sqlite").isFile }.map { it.id }
        } catch (e: Exception) {
            Problems.warn("cells", "Installed map areas not read for the address check", e); emptyList()
        }
    }
}

/**
 * Copies the installed version's [f] (addresses, suggest file – [CellStore.installedFile]) to [dest] in the download
 * folder when it is the same file: only a copy with the manifest's size and sha256 counts. False = download it
 * (not the same file, changed on the phone, or the copy failed – reported).
 */
internal fun CellStore.copyInstalled(c: CellId, f: CellManifest.File, dest: File): Boolean {
    val src = installedFile(c, f) ?: return false
    val tmp = File(dest.path + ".reuse") // never the ".part" a download resumes from
    try {
        dest.parentFile?.mkdirs()
        src.copyTo(tmp, overwrite = true)
        if (tmp.length() == f.size && com.onpath.app.net.HttpDownload.sha256Of(tmp) == f.sha256) {
            if (!tmp.renameTo(dest)) throw java.io.IOException("could not save ${f.name}")
            return true
        }
        Problems.warn("cells", "Map area $c: ${f.name} on the phone is not what was installed; downloaded again")
    } catch (e: Exception) {
        Problems.warn("cells", "Map area $c: ${f.name} on the phone could not be reused; downloaded again", e)
    }
    tmp.delete()
    return false
}
