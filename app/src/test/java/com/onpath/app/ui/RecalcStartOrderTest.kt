package com.onpath.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The start-crash guard for `recalc`'s synchronous head in its new home (rebuild phase 2 piece 9b; the old guard,
 * `ViewModelInitOrderTest`, read the body in the view model). The big `init`'s first statement is `recalc()`: the head reads and
 * writes the view model's state through `PlanRecalcHost`. A delegated (`by mutableStateOf`) property declared BELOW that init has
 * a null `$delegate` while it runs – an NPE at app start (0.9.1). So every view-model member the head reaches must be declared
 * above that init, and the slice must read through at call time (a getter / setter pair, never a copy made at construction).
 *
 * What stays (2026-12-15): the walk of what `perform` reaches from the head (ClearRoute / NoCorridor – the app start with a saved
 * 2-point plan does not run them) and the read-through of the slice. The part "every member the head reaches is declared above the
 * init" and "the slice is declared above it, `recalc()` first" is seen by `StartSmokeE2ETest` (proof: `highlight` declared below the
 * init → the view model cannot be created, NullPointerException on the null delegate, the test goes red).
 */
class RecalcStartOrderTest {
    private val vm = File("src/main/java/com/onpath/app/ui/AppViewModel.kt").readLines()
    private val slice = File("../state/src/main/kotlin/com/onpath/app/ui/plan/PlanRecalcState.kt").readLines()

    private val initAt = vm.indices.first { vm[it] == "    init {" && vm.getOrNull(it + 1)?.trim() == "recalc()" }
    private val declRe = Regex("""^    (?:private |internal |public )?(?:val|var) (\w+)\b""")

    /** First declaration line of every class-level property of the view model. */
    private val decl: Map<String, Int> = HashMap<String, Int>().also { m ->
        vm.forEachIndexed { i, l -> declRe.find(l)?.let { m.putIfAbsent(it.groupValues[1], i) } }
    }

    /** slice forwarder name -> host member X, from `private var/val NAME …` followed by `get() = host.X` (own line or the next two). */
    private val forwarders: Map<String, String> get() = HashMap<String, String>().also { m ->
        slice.indices.forEach { i ->
            val n = Regex("""^    private (?:val|var) (\w+)\b""").find(slice[i])?.groupValues?.get(1) ?: return@forEach
            val text = slice.subList(i, minOf(i + 3, slice.size)).joinToString(" ")
            Regex("""get\(\)\s*=\s*host\.(\w+)""").find(text)?.let { m[n] = it.groupValues[1] }
        }
    }

    /** The lines of the app's adapter class (ui/plan/App*.kt) that took the place of the view model's anonymous host object. */
    private fun hostAdapter(cls: String): List<String> = File("src/main/java/com/onpath/app/ui/plan/$cls.kt").readLines()

    private fun above(what: String, name: String, via: String) {
        val at = decl[name] ?: return // a function: nothing delegated to be null
        assertTrue("$name (AppViewModel.kt line ${at + 1}, $via) must be declared above the init at line ${initAt + 1}: $what", at < initAt)
    }

    @Test fun whatPerformReachesSynchronouslyFromTheHeadIsDeclaredAboveTheInitToo() {
        // perform(effects) in the head: ClearRoute / NoCorridor through PlanRunHost (the other effects are not run by the head)
        val run = hostAdapter("AppPlanRunHost")
        for (m in listOf("clearRoute", "noCorridor")) {
            val line = run.first { it.contains("override fun $m(") }
            val names = Regex("""\b([a-z]\w*)\b""").findAll(line.substringAfter("$m()")).map { it.groupValues[1] }.toSet()
            val props = names.filter { it in decl }
            assertTrue("$m touches view-model properties: $line", props.isNotEmpty())
            props.forEach { above("PlanRunHost.$m", it, "PlanRunHost.$m") }
        }
    }

    @Test fun theSliceReadsThroughAtCallTimeNeverACopyMadeAtConstruction() {
        val fw = forwarders
        assertTrue("forwarders found: $fw", fw.keys.containsAll(listOf("route", "routeError", "highlight", "planReach", "planResult", "mode")))
        for (n in fw.keys) {
            val i = slice.indexOfFirst { Regex("""^    private (?:val|var) $n\b""").containsMatchIn(it) }
            assertFalse("slice line ${i + 1}: $n is a copy made at construction (`= host.`)", !slice[i].contains("get()") && Regex("""^    private (?:val|var) $n\b[^=]*=\s*host\.""").containsMatchIn(slice[i]))
        }
        slice.forEachIndexed { i, l ->
            assertFalse("slice line ${i + 1}: a constructor-time copy of the host: $l", !l.contains("get()") && Regex("""^    (?:private )?(?:val|var) \w+(?::[^=]+)? = host\.""").containsMatchIn(l))
        }
        // the writable ones are getter / setter pairs
        for (n in listOf("route", "routeError", "highlight", "planReach", "planResult")) {
            val i = slice.indexOfFirst { Regex("""^    private var $n\b""").containsMatchIn(it) }
            assertTrue("$n is a var with get() and set() reading through", i >= 0 && slice[i + 1].contains("get() = host.$n") && slice[i + 2].contains("set(v) { host.$n = v }"))
        }
    }
}
