package com.onpath.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

/**
 * The index's signature names the files it holds: an address file that arrives while the index is being opened (new map
 * data) is not in it, so the next search sees a changed signature and opens the files again – never a new cell's
 * addresses unsearchable until the next change.
 */
class AddressIndexSignatureTest {
    private class NoRows : AddressDb {
        override fun rows(sql: String, vararg args: String): List<Array<Any?>> = emptyList()
        override fun close() {}
    }

    @Test fun aFileArrivingWhileOpeningIsNotInTheSignature() {
        val data = kotlin.io.path.createTempDirectory("addr-sig").toFile()
        try {
            val dir = File(data, AddressIndex.DIR).apply { mkdirs() }
            File(dir, "10-1.sqlite").writeText("a")
            val before = AddressIndex.signature(data)
            val opened = mutableListOf<String>()
            val idx = AddressIndex.open(data) { f ->
                opened += f.name
                // new map data lands while the first file is being opened
                if (f.name == "10-1.sqlite") File(dir, "10-2.sqlite").writeText("b")
                NoRows()
            }
            assertEquals(listOf("10-1.sqlite"), opened)
            assertEquals("the signature of the files opened", before, idx.signature)
            assertNotEquals("the next search opens again", AddressIndex.signature(data), idx.signature)
            idx.close()
        } finally { data.deleteRecursively() }
    }
}
