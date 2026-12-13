package com.onpath.app.e2e.suite

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.e2e.E2EBase
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runners.model.Statement

/**
 * One flow of the full test suite before a release (Chriss 2026-12-11, docs/team/full-suite.md): named steps a person
 * takes, run in order by `tools/test/full-suite.sh`. Each step writes one line to logcat (tag [TAG]) – the runner turns
 * those into bericht.md, one row per step:
 *   `<flow> <step> ok` · `<flow> <step> fail | expected … | seen … | <picture>` · `<flow> <step> skip`
 * and after a step that ran `<flow> <step> took <n> s` (its duration).
 * A red step ends its flow (the later steps say `skip`); the other flows still run. `-e step <name>[,<name>…]` runs only
 * those steps (to look at one red step again – never to make the suite green); a step that is not the first takes the
 * app as the earlier steps left it ([attach]), the first one starts it fresh ([launch]).
 * Places, test areas and times come from `-e cfg_<key>` – the runner passes tools/test/suite-config.properties; expected
 * texts come from the app's strings (Txt.s(Res.string.…)), never copied into a test.
 */
abstract class SuiteFlow : E2EBase() {

    /**
     * A step: [name] for the report and `-e step`, [expected] one sentence of what a person sees when it works.
     * [startsItself]: the step opens the app on its own (e.g. after the runner cleared its data) – never [attach]ed first.
     */
    protected class Step(val name: String, val expected: String, val startsItself: Boolean = false, val run: () -> Unit)

    protected fun step(name: String, expected: String, startsItself: Boolean = false, run: () -> Unit) = Step(name, expected, startsItself, run)

    /** The flow's name in the report (`flow1` …). */
    protected abstract val flow: String

    /** The steps in a person's order. */
    protected abstract fun steps(): List<Step>

    /**
     * GitHub's nightly E2E runs every class, without the suite's values: the flow is skipped and says why – never green, not
     * red every night. One value is enough to run: a single missing one is then a red step that names it ([cfg]). In the
     * full suite a flow without any step line is a red row (full-suite.sh rows_from_steps), so a lost config is not hidden.
     * A rule, not a line in [run]: it comes before the flows' @Before / @After, which need the values too.
     */
    @get:Rule val needsSuiteConfig = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                assumeTrue("needs suite-config.properties: runs in the full suite on donald",
                    InstrumentationRegistry.getArguments().keySet().any { it.startsWith("cfg_") })
                base.evaluate()
            }
        }
    }

    @Test fun run() {
        val all = steps()
        val only = arg("step")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
        only?.filter { n -> all.none { it.name == n } }?.let { require(it.isEmpty()) { "unknown step(s) $it – $flow has ${all.map { it.name }}" } }
        var red: String? = null
        for ((i, s) in all.withIndex()) {
            if (only != null && s.name !in only) continue
            if (red != null) { mark("${s.name} skip"); continue }
            val t0 = android.os.SystemClock.elapsedRealtime()
            try {
                if (!launched) { if (i == 0 || s.startsItself) Unit else attach() } // the first step launches itself (fresh app)
                s.run()
                mark("${s.name} ok")
            } catch (t: Throwable) {
                val pic = "suite-$flow-${s.name}"
                try { shot(pic) } catch (_: Throwable) {} // expected: no picture is still a report
                val seen = (t.message ?: t.javaClass.simpleName).replace('\n', ' ').take(400)
                mark("${s.name} fail | expected ${s.expected} | seen $seen | /sdcard/e2e/${javaClass.simpleName}-run-$pic.png")
                Log.e(TAG, "$flow ${s.name}", t)
                red = s.name
            }
            // the step's time for bericht.md (a line of its own: the result line's format stays)
            mark("${s.name} took ${(android.os.SystemClock.elapsedRealtime() - t0 + 500) / 1000} s")
        }
        if (red != null) fail("$flow: step $red red (see logcat $TAG)")
    }

    /** The app as the earlier steps left it: no data cleared, the activity opened again. */
    protected fun attach() {
        beforeAttach()
        wakeScreen()
        dismissSystemDialogs()
        scenario = androidx.test.core.app.ActivityScenario.launch(com.onpath.app.MainActivity::class.java)
        showOverLockScreen()
        waitForMap()
    }

    /**
     * Before a step run alone opens the app again (a new process): what the phone is like before the app starts – e.g.
     * the test GPS where the flow is (without it the emulator stands at its own default place, California, and the app
     * loads that map first).
     */
    protected open fun beforeAttach() {}

    /** The full suite: a wait that times out says where the app stood (its own text, else [state]). */
    override val stateOnTimeout = true

    /** A value of suite-config ([key] without `cfg_`); missing = a red step that names the key. */
    protected fun cfg(key: String): String = arg("cfg_$key") ?: error("„$key“ is missing in tools/test/suite-config.properties")
    protected fun cfgPoint(key: String): com.onpath.app.routing.GeoPoint =
        cfg(key).split(',').map { it.trim().toDouble() }.let { com.onpath.app.routing.GeoPoint(it[0], it[1]) }
    protected fun cfgSeconds(key: String): Long = cfg(key).toLong()

    private fun arg(key: String): String? = InstrumentationRegistry.getArguments().getString(key)

    private fun mark(line: String) = Log.i(TAG, "$flow $line")

    companion object { const val TAG = "ONPATH_STEP" }
}
