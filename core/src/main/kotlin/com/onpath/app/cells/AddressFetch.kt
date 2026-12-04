package com.onpath.app.cells

import com.onpath.app.data.AtomicFiles
import com.onpath.app.debug.Problems
import java.io.File

/**
 * Addresses after a failed finish step (backlog after 5946071da, captain 2026-12-04): a join whose address install failed
 * keeps the map, but the area's address file is missing until its next version – a search there finds no house numbers.
 * At start the missing ones ([missing]: installed with addresses, file not there) are fetched again – only that one
 * file from the area's current manifest, size + sha256 checked by [download], like the suggest files
 * ([com.onpath.app.suggest.app.SuggestFetch]). Blocking (network); call from a background thread; the caller decides
 * about Wi-Fi. A failure is reported and tried again at the next start.
 */
class AddressFetch(
    private val store: CellStore,
    private val manifest: (CellId) -> CellManifest,
    private val download: (CellManifest.File, File) -> Unit,
) {
    constructor(store: CellStore, api: CellApi) : this(store, { api.manifest(it) }, { f, part -> api.download(f, part) })

    enum class Outcome { FETCHED, NOT_ON_SERVER, FAILED }

    /** Every missing address file fetched once; what happened per area. */
    fun fetchMissing(check: () -> Unit = {}): Map<CellId, Outcome> {
        val out = LinkedHashMap<CellId, Outcome>()
        for (id in missing(store)) { check(); out[id] = fetchOne(id) }
        if (out.isNotEmpty()) Problems.info("cells", "Address files fetched again: ${out.entries.joinToString { "${it.key.id} ${it.value}" }}")
        return out
    }

    private fun fetchOne(id: CellId): Outcome {
        val dest = File(store.addressesDir, "${id.id}.sqlite")
        val part = File(store.addressesDir, ".${id.id}.sqlite.part")
        return try {
            val f = manifest(id).files.firstOrNull { it.name == "addresses/${id.id}.sqlite" } ?: return Outcome.NOT_ON_SERVER
            store.addressesDir.mkdirs()
            download(f, part)
            AtomicFiles.replace(part, dest)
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
