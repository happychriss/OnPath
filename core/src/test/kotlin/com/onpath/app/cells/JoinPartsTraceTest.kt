package com.onpath.app.cells

import com.onpath.app.debug.Problems
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Captain 2026-12-04 (S10 18:52: 7 small areas, then a join of 750 MB in 37.8 s – only the total was in the log): every
 * part of a join writes its own trace with its time and size – each tile layer, pois.geojson, pois.pmtiles and the
 * finish (store.json, rename, folder syncs) – so a phone's log says where the time goes before anything is changed.
 */
class JoinPartsTraceTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun clear() = Problems.clear()

    @Test fun everyPartOfAJoinSaysItsTimeAndSize() {
        val data = tmp.newFolder("data")
        val dl = tmp.newFolder("dl")
        val m = CellFixtures.cell(dl, CellId(543, 361), "v1", pois = 500)
        CellStore(data).apply(listOf(CellStore.Download(m, dl)))
        val lines = Problems.events().map { it.message }.filter { it.startsWith("Join part ") }
        val part = Regex("""Join part (\S+) of g\d{6}: \d+ ms \(merge \d+ ms, verify \d+ ms\), \d+\.\d MB, \d+ tiles in \d+ copies""")
        for (f in listOf("base.pmtiles", "pois.geojson", "pois.pmtiles"))
            assertTrue("no line for $f in $lines", lines.any { it.startsWith("Join part $f ") })
        assertTrue(lines.toString(), lines.filter { it.contains(".pmtiles") && it.startsWith("Join part ") && !it.contains("pois.") }
            .all { part.matches(it) })
        assertTrue("the finish: $lines", lines.any { Regex("""Join part finish of g\d{6}: \d+ ms""").containsMatchIn(it) })
    }
}
