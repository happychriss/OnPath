package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Addresses after a failed finish step (backlog after 5946071da): a join whose address install failed keeps the map, the
 * area's address file is missing until its next version. At start the missing ones are fetched again from the area's
 * manifest – only that one file, like the suggest files ([com.onpath.app.suggest.app.SuggestFetch]).
 */
class AddressFetchTest {
    @get:Rule val tmp = TemporaryFolder()
    private val a = CellId(543, 361)
    private val b = CellId(544, 361)

    private fun download(store: CellStore, c: CellId, version: String): CellStore.Download {
        val dir = File(File(store.downloadDir, c.id), version)
        return CellStore.Download(CellFixtures.cell(dir, c, version, "$c@$version"), dir)
    }

    @Test fun aMissingAddressFileIsFetchedAgainAndNothingElse() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val da = download(store, a, "v1")
        val db = download(store, b, "v1")
        store.commitStep = { if (it.contains("addresses of map area $a")) throw IllegalStateException("injected: $it") }
        store.apply(add = listOf(da, db))
        store.commitStep = null
        assertFalse(File(data, "addresses/${a.id}.sqlite").exists())
        assertEquals("only the area whose install failed is missing", listOf(a), AddressFetch.missing(store))

        val addrName = "addresses/${a.id}.sqlite"
        val served = File(tmp.newFolder("server"), "a.sqlite").apply { writeText("addresses of $a") }
        val asked = ArrayList<String>()
        val fetch = AddressFetch(store, { id -> CellManifest(id, 2, "v1", null, null, listOf(CellManifest.File(addrName, served.length(), "0".repeat(64), "addresses")), 0, "{}") },
            { f, part -> asked += f.name; served.copyTo(part, overwrite = true) })
        val out = fetch.fetchMissing()
        assertEquals(mapOf(a to AddressFetch.Outcome.FETCHED), out)
        assertEquals("only the address file, never the map files", listOf(addrName), asked)
        assertEquals("addresses of $a", File(data, "addresses/${a.id}.sqlite").readText())
        assertTrue(AddressFetch.missing(store).isEmpty())
        assertTrue("nothing left over", store.addressesDir.list()!!.none { it.startsWith(".") })
    }

    @Test fun anAreaWithoutAddressesOnTheServerAndAFailedDownload() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        store.commitStep = { if (it.contains("addresses of map area")) throw IllegalStateException("injected") }
        store.apply(add = listOf(download(store, a, "v1"), download(store, b, "v1")))
        store.commitStep = null
        val fetch = AddressFetch(store, { id ->
            if (id == a) CellManifest(id, 2, "v1", null, null, emptyList(), 0, "{}") else throw CellApi.ApiException(CellApi.Failure.NOT_READY, "x") },
            { _, _ -> error("not asked") })
        val out = fetch.fetchMissing()
        assertEquals(AddressFetch.Outcome.NOT_ON_SERVER, out[a])
        assertEquals(AddressFetch.Outcome.FAILED, out[b])
        assertEquals("both still missing – tried again at the next start", setOf(a, b), AddressFetch.missing(store).toSet())
    }
    private fun broken(): CellStore {
        val store = CellStore(tmp.newFolder("data"))
        store.commitStep = { if (it.contains("addresses of map area $a")) throw IllegalStateException("injected") }
        store.apply(add = listOf(download(store, a, "v1"), download(store, b, "v1")))
        store.commitStep = null
        return store
    }
    private fun served(text: String) = File(tmp.newFolder(), "s.sqlite").apply { writeText(text) }
    private fun manifestOf(id: CellId, version: String, f: File) =
        CellManifest(id, 2, version, null, null, listOf(CellManifest.File("addresses/${id.id}.sqlite", f.length(), "0".repeat(64), "addresses")), 0, "{}")

    @Test fun aNewerVersionOnTheServerWaitsForTheNormalUpdate() {
        val store = broken()
        val out = AddressFetch(store, { id -> manifestOf(id, "v2", served("v2")) }, { _, _ -> error("not asked") }).fetchMissing()
        assertEquals(AddressFetch.Outcome.OTHER_VERSION, out[a])
        assertFalse(File(store.addressesDir, "${a.id}.sqlite").exists())
    }

    @Test fun theAreaRemovedWhileItsAddressesLoadLeavesNoFile() {
        val store = broken()
        val src = served("late")
        val out = AddressFetch(store, { id -> manifestOf(id, "v1", src) }, { _, part ->
            store.apply(remove = setOf(a)); src.copyTo(part, overwrite = true) }).fetchMissing()
        assertEquals(AddressFetch.Outcome.CHANGED, out[a])
        assertFalse("no orphan address file", File(store.addressesDir, "${a.id}.sqlite").exists())
        assertTrue("no .part left", store.addressesDir.list()!!.none { it.startsWith(".") })
    }

    @Test fun anUpdateThatBroughtItsOwnAddressesMeanwhileIsNotOverwritten() {
        val store = broken()
        val dest = File(store.addressesDir, "${a.id}.sqlite")
        val src = served("ours")
        val out = AddressFetch(store, { id -> manifestOf(id, "v1", src) }, { _, part ->
            dest.writeText("fresh from the update"); src.copyTo(part, overwrite = true) }).fetchMissing()
        assertEquals(AddressFetch.Outcome.CHANGED, out[a])
        assertEquals("fresh from the update", dest.readText())
        assertTrue(store.addressesDir.list()!!.none { it.startsWith(".") })
    }
}
