package com.onpath.app.e2e.suite

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.e2e.E2EBase
import org.junit.Assert.fail
import org.junit.Test

/**
 * One flow of the full test suite before a release (Chriss 2026-12-11, docs/team/full-suite.md): named steps a person
 * takes, run in order by `tools/test/full-suite.sh`. Each step writes one line to logcat (tag [TAG]) – the runner turns
 * those into bericht.md, one row per step:
 *   `<flow> <step> ok` · `<flow> <step> fail | expected … | seen … | <picture>` · `<flow> <step> skip`
 * A red step ends its flow (the later steps say `skip`); the other flows still run. `-e step <name>[,<name>…]` runs only
 * those steps (to look at one red step again – never to make the suite green); a step that is not the first takes the
 * app as the earlier steps left it ([attach]), the first one starts it fresh ([launch]).
 * Places, test areas and times come from `-e cfg_<key>` – the runner passes tools/test/suite-config.properties; expected
 * texts come from the app's strings (Txt.s(Res.string.…)), never copied into a test.
 */
abstract class SuiteFlow : E2EBase() {

    /** A step: [name] for the report and `-e step`, [expected] one sentence of what a person sees when it works. */
    protected class Step(val name: String, val expected: String, val run: () -> Unit)

    protected fun step(name: String, expected: String, run: () -> Unit) = Step(name, expected, run)

    /** The flow's name in the report (`flow1` …). */
    protected abstract val flow: String

    /** The steps in a person's order. */
    protected abstract fun steps(): List<Step>

    @Test fun run() {
        val all = steps()
        val only = arg("step")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
        only?.filter { n -> all.none { it.name == n } }?.let { require(it.isEmpty()) { "unknown step(s) $it – $flow has ${all.map { it.name }}" } }
        var red: String? = null
        for ((i, s) in all.withIndex()) {
            if (only != null && s.name !in only) continue
            if (red != null) { mark("${s.name} skip"); continue }
            try {
                if (!launched) { if (i == 0) Unit else attach() } // the first step launches itself (fresh app)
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
        }
        if (red != null) fail("$flow: step $red red (see logcat $TAG)")
    }

    /** The app as the earlier steps left it: no data cleared, the activity opened again. */
    protected fun attach() {
        wakeScreen()
        dismissSystemDialogs()
        scenario = androidx.test.core.app.ActivityScenario.launch(com.onpath.app.MainActivity::class.java)
        showOverLockScreen()
        waitForMap()
    }

    /** A value of suite-config ([key] without `cfg_`); missing = a red step that names the key. */
    protected fun cfg(key: String): String = arg("cfg_$key") ?: error("„$key“ is missing in tools/test/suite-config.properties")
    protected fun cfgPoint(key: String): com.onpath.app.routing.GeoPoint =
        cfg(key).split(',').map { it.trim().toDouble() }.let { com.onpath.app.routing.GeoPoint(it[0], it[1]) }
    protected fun cfgSeconds(key: String): Long = cfg(key).toLong()

    /**
     * E2EBase's helpers for a steps file of its own (TrailLevelSteps …), so one set of steps serves several flows: the
     * helpers are protected, a steps class gets them through this.
     */
    inner class Hands {
        val device get() = this@SuiteFlow.device
        fun onActivity(block: (com.onpath.app.MainActivity) -> Unit) { scenario.onActivity(block) }
        fun vm(a: com.onpath.app.MainActivity) = this@SuiteFlow.vm(a)
        fun mapView(a: com.onpath.app.MainActivity) = this@SuiteFlow.mapView(a)
        fun onMap(block: (org.maplibre.android.maps.MapLibreMap) -> Unit) = this@SuiteFlow.onMap(block)
        fun mapSize() = this@SuiteFlow.mapSize()
        fun hold(x: Float, y: Float, takeAddMenu: Boolean) = this@SuiteFlow.hold(x, y, takeAddMenu = takeAddMenu)
        fun quickTap(o: androidx.test.uiautomator.UiObject2?) = this@SuiteFlow.quickTap(o)
        fun clickText(text: String) = this@SuiteFlow.clickText(text)
        fun findFresh(s: androidx.test.uiautomator.BySelector, timeoutMs: Long) = this@SuiteFlow.findFresh(s, timeoutMs)
        fun goneFresh(s: androidx.test.uiautomator.BySelector, timeoutMs: Long) = this@SuiteFlow.goneFresh(s, timeoutMs)
        fun waitUntil(what: String, timeoutMs: Long, onTimeout: () -> String = { "" }, cond: () -> Boolean) =
            this@SuiteFlow.waitUntil(what, timeoutMs, onTimeout, cond)
        fun pause(ms: Long, why: String) = this@SuiteFlow.pause(ms, why)
        fun shot(name: String) = this@SuiteFlow.shot(name)
        fun state() = this@SuiteFlow.state()
        fun seenDescriptions() = this@SuiteFlow.seenDescriptions()
        fun waypointCount() = this@SuiteFlow.waypointCount()
        fun cfgPoint(key: String) = this@SuiteFlow.cfgPoint(key)
    }

    protected val hands by lazy { Hands() }

    private fun arg(key: String): String? = InstrumentationRegistry.getArguments().getString(key)

    private fun mark(line: String) = Log.i(TAG, "$flow $line")

    companion object { const val TAG = "ONPATH_STEP" }
}
