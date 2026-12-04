package com.onpath.app.cells

import com.onpath.app.data.AtomicFiles
import com.onpath.app.debug.Problems

/**
 * What [CellStore.apply] does once the rename committed generation [gen] (repair of today's path, captain 2026-12-04).
 * From the rename on the generation is in use, so nothing here fails the join: every step is guarded on its own, a
 * failure is reported naming the map area it concerns, and the next step runs anyway – one area's broken address file
 * never keeps another area's addresses, the suggest files or the clean-up from running. [gone] = the areas removed
 * (not replaced), [keep] = the generation numbers the clean-up keeps, [f0] / [t0] = when the finish / the join began.
 */
internal fun CellStore.finishCommit(gen: CellStore.Generation, add: List<CellStore.Download>, gone: Set<CellId>,
                                    keep: Set<Int>, f0: Long, t0: Long) {
    val name = gen.dir.name
    fun step(what: String, block: () -> Unit) = try { commitStep?.invoke(what); block() } catch (e: Exception) {
        Problems.error("cells", "Map store $name is in use; $what failed (the next step runs anyway)", e)
    }
    // the generation's folder and the store's entry for it on disk too (captain 2026-12-04); reported, never thrown
    step("syncing its folders") { AtomicFiles.syncDir(gen.dir); AtomicFiles.syncDir(storeDir) }
    step("the finish trace") {
        Problems.trace("cells", "Join part finish of $name: ${System.currentTimeMillis() - f0} ms (store.json, rename, folder syncs)")
    }
    // the cells' addresses go where the search reads them; only after the generation is active
    for (d in add) step("installing the addresses of map area ${d.manifest.cell}") { installAddresses(d) }
    for (c in gone) step("removing the addresses of map area $c") { deleteAddresses(c) }
    for (d in add) step("installing the suggest file of map area ${d.manifest.cell}") { installSuggest(d) }
    for (c in gone) step("removing the suggest file of map area $c") { deleteSuggest(c) }
    step("the clean-up of older generations") { prune(keep) }
    // the cost of each generation in the event log (a whole region is rewritten per generation)
    step("the generation trace") {
        val mb = 1_048_576L
        Problems.trace("cells", "Generation $name: +${add.size} −${gone.size} cells (${gen.cells.size} total), " +
            "${gen.files.values.sum() / mb} MB written in ${System.currentTimeMillis() - t0} ms (POIs ${(gen.files[CellStore.POIS] ?: 0L) / mb} MB)")
    }
}
