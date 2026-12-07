package com.onpath.app.search

import com.onpath.app.ui.search.SearchContext
import com.onpath.app.ui.search.SearchSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * An address db that is opened but not closed leaks its SQLiteConnection. Every one opened must be closed: a file that opens but cannot be read, a replaced index, and the session's end.
 */
class AddressDbClosingTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Remembers every db handed out and whether it was closed. */
    private class Counting(private val inner: AddressDb) : AddressDb {
        @Volatile var closed = 0
        override fun rows(sql: String, vararg args: String) = inner.rows(sql, *args)
        override fun close() { closed++; inner.close() }
    }

    private fun fixtureInto(dir: File, name: String) {
        val src = File(AddressDbClosingTest::class.java.getResource("/search/addresses-fixture.sqlite")!!.toURI())
        dir.mkdirs(); src.copyTo(File(dir, name), overwrite = true)
    }

    @Test fun fileThatOpensButCannotBeReadIsClosed() {
        val d = tmp.newFolder("data")
        File(d, AddressIndex.DIR).mkdirs()
        File(File(d, AddressIndex.DIR), "10-1.sqlite").writeBytes(ByteArray(0)) // opens as an empty db, no tables
        val opened = CopyOnWriteArrayList<Counting>()
        val idx = AddressIndex.open(d) { Counting(JdbcAddressDb(it)).also(opened::add) }
        assertEquals(0, idx.files.size) // skipped, as before
        assertEquals(1, opened.size)
        assertTrue("the db of a skipped file must be closed", opened.all { it.closed >= 1 })
    }

    private fun session(data: File, opened: MutableList<Counting>, scope: CoroutineScope) = SearchSession(
        scope, data, tmp.newFolder("files"), SearchStore(object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
        }), null,
        openAddresses = { Counting(JdbcAddressDb(it)).also(opened::add) },
        openIndex = JdbcSearchDb.opener,
        context = { SearchContext(46.68, 11.13, null) })

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what"); Thread.sleep(10) }
    }

    @Test fun replacedIndexAndEndedSessionCloseTheirDbs() {
        val data = tmp.newFolder("data2")
        fixtureInto(File(data, AddressIndex.DIR), "10-1.sqlite")
        val opened = CopyOnWriteArrayList<Counting>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val s = session(data, opened, scope)
        try {
            s.onQuery("laurinstrasse 5")
            waitFor("first open") { opened.size == 1 }
            // the file changes (new map data) → the next open replaces the index and closes the old db
            fixtureInto(File(data, AddressIndex.DIR), "10-2.sqlite")
            s.onQuery("laurinstrasse 7")
            waitFor("re-open ${opened.size}") { opened.size == 3 }
            assertTrue("old index closed when replaced", opened[0].closed >= 1)
            scope.cancel() // the view model ends: its scope ends
            waitFor("every db closed at the session's end") { opened.all { it.closed >= 1 } }
        } finally { scope.cancel() }
    }
}
