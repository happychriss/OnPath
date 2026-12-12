package com.onpath.app.search

import com.onpath.app.ui.search.SearchContext
import com.onpath.app.ui.search.SearchSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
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
        // whole or not at all, as new map data arrives: a half-copied file would be read, then replaced once more
        dir.mkdirs(); val part = File(dir.parentFile, "$name.part"); src.copyTo(part, overwrite = true)
        java.nio.file.Files.move(part.toPath(), File(dir, name).toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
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

    /** Waits for [cond]; on a timeout the message names what it waited for and the state it saw ([state]). */
    private fun waitFor(what: String, state: () -> String, cond: () -> Boolean) {
        val end = System.nanoTime() + 30_000_000_000L
        while (!cond()) {
            if (System.nanoTime() > end) throw AssertionError("timeout waiting for $what – state: ${state()}")
            Thread.sleep(10)
        }
    }

    private fun stateOf(opened: List<Counting>) = "${opened.size} opened, closed ${opened.map { it.closed }}"
    /** The text the offline answer on screen is for, read on the session's thread. */
    private fun answeredFor(main: kotlinx.coroutines.CoroutineDispatcher, s: SearchSession) =
        kotlinx.coroutines.runBlocking(main) { s.ui.offlineFor }

    @Test fun replacedIndexAndEndedSessionCloseTheirDbs() = kotlinx.coroutines.runBlocking {
        val data = tmp.newFolder("data2")
        fixtureInto(File(data, AddressIndex.DIR), "10-1.sqlite")
        val opened = CopyOnWriteArrayList<Counting>()
        // the session's state belongs to one thread, as the app's main thread: every call and its coroutines run there
        val main = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val job = SupervisorJob()
        val s = kotlinx.coroutines.withContext(main) { session(data, opened, CoroutineScope(job + main)) }
        try {
            kotlinx.coroutines.withContext(main) { s.onQuery("laurinstrasse 5") }
            // the first answer is there: the files are open and the index knows which ones it holds
            waitFor("the first answer", { stateOf(opened) + ", answered for " + answeredFor(main, s) }) {
                answeredFor(main, s)?.startsWith("laurinstrasse 5") == true
            }
            assertEquals("one file, one open: ${stateOf(opened)}", 1, opened.size)
            // the files change (new map data) → the next open replaces the index and closes the old db
            fixtureInto(File(data, AddressIndex.DIR), "10-2.sqlite")
            kotlinx.coroutines.withContext(main) { s.onQuery("laurinstrasse 7") }
            waitFor("the re-open of both files", { stateOf(opened) }) { opened.size >= 3 }
            waitFor("the replaced index closed", { stateOf(opened) }) { opened[0].closed >= 1 }
            assertEquals("the re-open opens each of the two files once: ${stateOf(opened)}", 3, opened.size)
            // the view model ends: its scope is cancelled; once it has ended the session's files are closed
            job.cancelAndJoin()
            assertTrue("every db closed at the session's end: ${stateOf(opened)}", opened.all { it.closed >= 1 })
        } finally { job.cancel(); main.close() }
    }
}
