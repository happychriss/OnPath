package com.onpath.app.ui.suggest

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.suggest.SuggestAbout
import com.onpath.app.suggest.SuggestAsk
import com.onpath.app.suggest.SuggestCard
import com.onpath.app.suggest.SuggestCards
import com.onpath.app.suggest.SuggestPill
import com.onpath.app.testkit.OwnComposeSnapshot
import com.onpath.app.testkit.ProblemsRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The round-trip suggestions' slice (docs/design/tour-suggestions.md stage 4) with a fake runner: menu row → wish
 * sheet → OK → cards (the first chosen, its loop on the map) → „Übernehmen“ hands the loop with the wish's activity to the
 * plan and closes; routing data in reach loads first; cells without a suggest file are fetched and the run made once
 * again; a failing run is a line in the panel, never a crash.
 */
class SuggestSliceTest {
    @get:Rule val composeState = OwnComposeSnapshot()
    @get:Rule val problems = ProblemsRule()

    private val hilden = GeoPoint(51.168, 6.9395)

    private fun card(id: Int, km: Double, lon: Double) = SuggestCard(id, "Runde $id", if (id == 2) "Rundweg" else null, if (id == 2) 3.5 else null,
        km, km / 4, 120, "über Feld und Wald", listOf(SuggestPill("grün", true, 2), SuggestPill("lauter", false, 1)),
        doubleArrayOf(6.9395, 51.168, lon, 51.17, 6.9395, 51.168))

    private fun result(vararg cards: SuggestCard, notes: List<String> = emptyList(), fetch: List<IntArray> = emptyList()) =
        SuggestCards(cards.toList(), notes, fetch.isNotEmpty(), doubleArrayOf(2.0, 3.0), intArrayOf(0, 400), 12, emptyMap(), fetch)

    private class Fake(val answers: ArrayDeque<() -> SuggestCards>) : SuggestHost {
        val asks = ArrayList<SuggestAsk>()
        val ensured = ArrayList<List<String>>()
        val fetched = ArrayList<List<IntArray>>()
        val fits = ArrayList<List<GeoPoint>>()
        var taken: Triple<List<GeoPoint>, Activity, Int>? = null
        var missing = 0
        var takeOk = true
        /** Set: a run waits for it (the search is on while the test presses the map). */
        var gate: CompletableDeferred<Unit>? = null
        var cancelled = 0
        /** The method's phases each run reports as they end. */
        var phases = emptyList<String>()
        override suspend fun suggest(ask: SuggestAsk, lapped: (String, Double) -> Unit): SuggestCards {
            asks += ask
            phases.forEach { lapped(it, 0.5) }
            try { gate?.await() } catch (e: CancellationException) { cancelled++; throw e }
            return answers.removeFirst()()
        }
        override fun ensureRouting(parts: List<String>): List<String> { ensured += parts; return parts }
        override fun missingRouting(parts: List<String>): List<String> = if (missing-- > 0) parts else emptyList()
        override suspend fun fetchCells(cells: List<IntArray>): Boolean { fetched += cells; return true }
        override fun fit(points: List<GeoPoint>) { fits += points }
        override fun take(points: List<GeoPoint>, activity: Activity, sac: Int, done: (Boolean) -> Unit) {
            taken = Triple(points, activity, sac)
            if (holdTake) heldTake = done else { done(takeOk); if (takeOk) planEdits++ }
        }
        /** The plan's edits so far – as TrackToPlanState, a take's own change comes just after its done(true). */
        var planEdits = 0
        var planActivity = "HIKE|2"
        override fun planMark(): Any = planEdits to planActivity
        /** Set: „Übernehmen“ does not answer by itself – the test calls [heldTake] (the plan is routed meanwhile). */
        var holdTake = false
        var heldTake: ((Boolean) -> Unit)? = null
    }

    /** „Rundtour von hier“ with the one tap on the time's + that a search needs („etwa 2 h“). */
    private fun SuggestSlice.open2h(at: GeoPoint, a: Activity, sac: Int) { open(at, a, sac); wish = wish!!.stepHours(+1) }

    private fun slice(fake: Fake, block: SuggestSlice.() -> Unit): SuggestSlice {
        lateinit var s: SuggestSlice
        runBlocking { s = SuggestSlice(this, fake, on = true); s.block() } // runBlocking waits for the run it started
        return s
    }

    @Test fun wishToCardsToPlan() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95), card(2, 10.1, 6.96)) })))
        val s = slice(fake) {
            open(hilden, Activity.HIKE, 3)
            assertTrue("the wish sheet", wishOpen)
            assertEquals(SuggestWish.of(hilden, Activity.HIKE, 3), wish)
            wish = wish!!.withActivity(Activity.MTB).copy(hours = 2.0, ziel = setOf("wasser", "gipfel"))
            ok()
            assertFalse(wishOpen)
        }
        val ask = fake.asks.single()
        assertEquals(Activity.MTB, ask.activity)
        assertEquals(listOf("gipfel", "wasser"), ask.ziel) // the chips' order, as the planner sends them
        assertEquals(SuggestPhase.CARDS, s.phase)
        assertEquals(2, s.cards.size)
        assertEquals("the first card is chosen", 0, s.chosen)
        assertEquals("its loop is the one line on the map", s.cards[0].points(), s.loop)
        assertEquals("the camera fits it", s.cards[0].points(), fake.fits.last())

        s.choose(1)
        assertEquals(s.cards[1].points(), s.loop)
        val want = s.cards[1].points()
        s.take(1)
        val (pts, act, sac) = fake.taken!!
        assertEquals("the loop goes to the plan", want, pts)
        assertEquals(Activity.MTB, act); assertEquals(3, sac)
        assertNull("the suggestions close with the plan", s.phase)
        assertNull(s.loop)
        assertTrue(s.cards.isEmpty())
    }

    /**
     * „Übernehmen“, then ✕ while the plan is still being made, then a new round trip with its cards: the old take's late
     * "done" must not close the new cards (release hardening 0.18.2).
     */
    @Test fun aLateAnswerOfATakeClosedMeanwhileDoesNotCloseTheNextSearchsCards() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) }, { result(card(1, 9.0, 6.95), card(2, 10.1, 6.96)) }))).apply { holdTake = true }
        runBlocking {
            val s = SuggestSlice(this, fake, on = true)
            suspend fun cards(n: Int) { while (s.phase != SuggestPhase.CARDS) kotlinx.coroutines.yield(); assertEquals(n, s.cards.size) }
            s.open2h(hilden, Activity.HIKE, 2); s.ok(); cards(1)
            s.take(0)
            assertTrue(s.taking)
            val late = fake.heldTake!!
            s.close()
            assertFalse(s.taking)
            s.open2h(hilden, Activity.HIKE, 2); s.ok(); cards(2)
            late(true)
            assertEquals("the new cards stay", SuggestPhase.CARDS, s.phase)
            assertEquals(2, s.cards.size)
            assertFalse(s.taking)
            // and a take of the new cards still works
            s.take(1); fake.heldTake!!(true)
            assertNull(s.phase)
        }
    }

    @Test fun aFailedTakeKeepsTheCards() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) }))).apply { takeOk = false }
        val s = slice(fake) { open2h(hilden, Activity.HIKE, 2); ok() }
        s.take(0)
        assertEquals(SuggestPhase.CARDS, s.phase)
        assertFalse(s.taking)
    }

    @Test fun routingDataLoadsFirstThenTheRun() {
        val fake = Fake(ArrayDeque(listOf({ SuggestCards.loadRouting(listOf("E5_N50/3")) }, { result(card(1, 8.4, 6.95)) }))).apply { missing = 1 }
        val s = slice(fake) { open2h(hilden, Activity.HIKE, 2); ok() }
        assertEquals(listOf(listOf("E5_N50/3")), fake.ensured)
        assertEquals("run again once the data is there", 2, fake.asks.size)
        assertEquals(SuggestPhase.CARDS, s.phase)
        assertEquals(1, s.cards.size)
    }

    @Test fun cellsWithoutASuggestFileAreFetchedAndTheRunMadeOnceAgain() {
        val note = "Die Karte wird hier gerade aktualisiert …"
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95), notes = listOf(note), fetch = listOf(intArrayOf(531, 341))) },
            { result(card(1, 8.4, 6.95), card(2, 9.0, 6.96), notes = listOf(note), fetch = listOf(intArrayOf(531, 341))) })))
        val s = slice(fake) { open2h(hilden, Activity.HIKE, 2); ok() }
        assertArrayEquals(intArrayOf(531, 341), fake.fetched.single().single())
        assertEquals("one run again, not a loop", 2, fake.asks.size)
        assertEquals(2, s.cards.size)
        assertEquals(listOf(note), s.notes)
    }

    @Test fun aFailingRunIsALineNotACrash() {
        val fake = Fake(ArrayDeque(listOf({ throw IllegalStateException("broken suggest file") })))
        val s = slice(fake) { open2h(hilden, Activity.HIKE, 2); ok() }
        assertEquals(SuggestPhase.FAILED, s.phase)
        assertTrue(problems.said("suggest").any { it.contains("failed") })
    }

    @Test fun cancelKeepsCardsAndChangeReopensTheLastWish() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) })))
        val s = slice(fake) { open(hilden, Activity.HIKE, 2); wish = wish!!.copy(hours = 1.5); ok() }
        s.change()
        assertTrue(s.wishOpen)
        assertEquals(1.5, s.wish!!.hours, 0.0)
        s.cancelWish()
        assertEquals("the cards stay under a cancelled sheet", SuggestPhase.CARDS, s.phase)
        s.open(hilden, Activity.BIKE_TOURING, 2)
        assertEquals("the same spot keeps the last wish", 1.5, s.wish!!.hours, 0.0)
        s.close()
        assertNull(s.phase); assertFalse(s.wishOpen)
    }

    /**
     * Owner 2026-11-19: „Wenn ich irgendwo draufklicke, bricht sie ab und ersetzt den Punkt.“ While the search runs, a
     * hold on the map („Rundtour von hier“ at another spot) changes nothing: the search keeps running for the same start,
     * no wish sheet opens; its cards come as usual.
     */
    @Test fun aMapPressDuringTheSearchChangesNothing() {
        val other = GeoPoint(51.20, 6.99)
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) }))).apply { gate = CompletableDeferred() }
        lateinit var s: SuggestSlice
        runBlocking {
            s = SuggestSlice(this, fake, on = true)
            s.open2h(hilden, Activity.HIKE, 2); s.ok()
            yield() // the run starts and waits
            assertEquals(SuggestPhase.WAIT, s.phase)
            s.open(other, Activity.MTB, 2) // the map's hold menu → „Rundtour von hier“ elsewhere
            assertFalse("no wish sheet over the search", s.wishOpen)
            assertEquals("the start point stays", hilden, s.wish!!.at)
            assertEquals(SuggestPhase.WAIT, s.phase)
            assertEquals("the search runs on", 0, fake.cancelled)
            fake.gate!!.complete(Unit)
        }
        assertEquals("one run, for the first spot", 1, fake.asks.size)
        assertEquals(hilden.lat, fake.asks.single().lat, 0.0)
        assertEquals(SuggestPhase.CARDS, s.phase)
        assertEquals(1, s.cards.size)
    }

    /** „Abbrechen“ in the wait window: the run's coroutine is cancelled, nothing of it is left, the map as before. */
    @Test fun cancelStopsTheSearchCleanly() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) }))).apply { gate = CompletableDeferred(); phases = listOf("network") }
        lateinit var s: SuggestSlice
        runBlocking {
            s = SuggestSlice(this, fake, on = true)
            s.open2h(hilden, Activity.HIKE, 2); s.ok()
            yield()
            assertTrue(s.searching)
            assertEquals("the window's steps hear the phases", listOf("network"), s.laps.map { it.first })
            s.cancel()
            assertFalse(s.searching)
        }
        assertEquals("the run was cancelled, not finished", 1, fake.cancelled)
        assertNull(s.phase); assertNull(s.loop); assertTrue(s.cards.isEmpty()); assertTrue(s.laps.isEmpty())
        assertTrue("the camera did not move", fake.fits.isEmpty())
        assertFalse(s.wishOpen)
        assertEquals("the wish stays for the same spot", hilden, s.wish!!.at)
        assertTrue(problems.traced("suggest").any { it.startsWith("Search cancelled") })
        assertTrue("a cancel is no problem", problems.none("suggest"))
        s.cancel() // nothing runs: nothing happens
        assertNull(s.phase)
    }

    /** A rerun (routing data, fetched cells) adds its phases after the first run's: the window's steps never go back. */
    @Test fun lapsAddUpOverTheRuns() {
        val fake = Fake(ArrayDeque(listOf({ SuggestCards.loadRouting(listOf("E5_N50/3")) }, { result(card(1, 8.4, 6.95)) })))
            .apply { missing = 1; phases = listOf("network", "facts") }
        val s = slice(fake) { open2h(hilden, Activity.HIKE, 2); ok() }
        assertEquals(4, s.laps.size)
        assertFalse(s.searching)
    }

    /** On for everyone since 2026-11-18 (owner): a slice without a stored choice offers „Rundtour von hier“. */
    @Test fun onByDefault() {
        runBlocking { assertTrue(SuggestSlice(this, Fake(ArrayDeque())).on) }
    }

    @Test fun theSwitchOffClosesEverything() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) })))
        var stored: Boolean? = null
        lateinit var s: SuggestSlice
        runBlocking { s = SuggestSlice(this, fake, on = true) { stored = it }; s.open2h(hilden, Activity.HIKE, 2); s.ok() }
        s.switch(false)
        assertFalse(s.on); assertEquals(false, stored); assertNull(s.phase)
    }

    @Test fun theWishAsTheMethodsQuestion() {
        for (a in Activity.entries) SuggestWish.of(hilden, a, 2).let { w ->
            assertEquals("all „egal“ at first (owner 2026-12-13)", listOf(0.0, 0.0, 0.0), listOf(w.hours, w.km, w.ascent))
            assertFalse(w.valid)
        }
        val w = SuggestWish.of(hilden, Activity.HIKE, 2).stepHours(+1)
        assertEquals("the first + = the usual time", 2.0, w.hours, 0.0)
        // one value each with − / + (owner 2026-12-13): the span is the shared rule (SuggestAbout), the planner's too
        assertArrayEquals(doubleArrayOf(1.5, 2.5), w.ask().hours, 0.0)
        assertNull("„egal“", w.ask().ascent)
        assertArrayEquals(arrayOf<Double?>(300.0, 500.0), w.copy(ascent = 400.0).ask().ascent)
        assertArrayEquals(SuggestAbout.hours(3.5), w.copy(hours = 3.5).ask().hours, 0.0)
        val l = w.stepKm(+1).ask()
        assertNull(l.hours); assertArrayEquals(doubleArrayOf(6.0, 10.0), l.km, 0.0)
    }

    /** Setting one of time and length makes the other „egal“ – 2 h and 15 km cannot both be asked for. */
    @Test fun timeAndLengthExcludeEachOther() {
        val time = SuggestWish.of(hilden, Activity.HIKE, 2).stepHours(+1)
        val length = time.stepKm(+1)
        assertEquals(listOf(0.0, 8.0), listOf(length.hours, length.km))
        assertEquals(listOf(2.0, 0.0), length.stepHours(+1).let { listOf(it.hours, it.km) })
        assertEquals("− on the „egal“ time: 1,5 h (owner 2026-12-20), the length „egal“", listOf(1.5, 0.0), length.stepHours(-1).let { listOf(it.hours, it.km) })
        assertEquals("the ascent is a wish of its own", listOf(8.0, SuggestAbout.FLAT), length.stepAscent(+1).let { listOf(it.km, it.ascent) })
        assertEquals("on wheels the usual length there", 25.0, length.withActivity(Activity.MTB).km, 0.0)
    }

    /** OK with time and length „egal“ (owner: „Länge oder Zeit festlegen“): the sheet stays and says so until one is set. */
    @Test fun okWithoutTimeOrLengthKeepsTheSheetAndSaysSo() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) })))
        val s = slice(fake) {
            open(hilden, Activity.HIKE, 2)
            assertFalse("no hint before OK", sizeMissing)
            wish = wish!!.stepAscent(+1)
            ok()
            assertTrue(sizeMissing); assertTrue("the sheet stays", wishOpen); assertNull("no search", phase)
            wish = wish!!.stepAscent(+1)
            assertTrue("still missing", sizeMissing)
            ok()
            assertTrue("OK answers each tap", sizeMissing && wishOpen)
            wish = wish!!.stepKm(+1)
            assertFalse("a length is enough: the hint goes", sizeMissing)
            ok()
            assertFalse(wishOpen)
        }
        assertEquals(1, fake.asks.size)
        assertEquals(SuggestPhase.CARDS, s.phase)
    }

    @Test fun theHintIsGoneWhenTheSheetOpensAgain() {
        slice(Fake(ArrayDeque())) {
            for (leave in listOf<SuggestSlice.() -> Unit>({ cancelWish() }, { back() })) {
                open(hilden, Activity.HIKE, 2); ok()
                assertTrue(sizeMissing)
                leave()
                open(hilden, Activity.HIKE, 2)
                assertFalse(sizeMissing)
                cancelWish()
            }
        }
    }

    /** The slice's own queued work runs (the mark of a taken plan is read once the take's change is in). */
    private suspend fun settle() = repeat(3) { yield() }

    // ---- Back goes exactly one step back (owner Chriss 2026-12-13, tester feedback 9 + 10) ----

    /** The cards → Back = „Wunsch ändern“: the wish sheet with the values of the last search; Back there closes it all. */
    @Test fun backOnTheCardsOpensTheWishWithItsValuesAndBackThereClosesAll() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95), card(2, 10.1, 6.96)) })))
        val s = slice(fake) { open(hilden, Activity.HIKE, 3); wish = wish!!.copy(hours = 1.5, ziel = setOf("wasser")); ok() }
        assertEquals(SuggestPhase.CARDS, s.phase)
        s.back()
        assertTrue("Back on the cards opens the wish", s.wishOpen)
        assertEquals("with the values searched for", 1.5, s.wish!!.hours, 0.0)
        assertEquals(setOf("wasser"), s.wish!!.ziel)
        assertEquals("the cards stay under it", SuggestPhase.CARDS, s.phase)
        s.back()
        assertFalse("Back in the wish closes it all – no loop back to the cards", s.wishOpen)
        assertNull(s.phase); assertTrue(s.cards.isEmpty()); assertNull(s.loop)
        assertEquals("one search only", 1, fake.asks.size)
    }

    /** „Übernehmen“, then Back in the plan (unchanged): the same cards again, the taken one chosen – no new search. */
    @Test fun backInTheUnchangedPlanAfterATakeBringsTheCardsWithoutANewSearch() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95), card(2, 10.1, 6.96), card(3, 12.0, 6.97)) })))
        runBlocking {
            val s = SuggestSlice(this, fake, on = true)
            s.open2h(hilden, Activity.HIKE, 2); s.ok()
            while (s.phase != SuggestPhase.CARDS) yield()
            val shown = s.cards
            s.choose(1); s.take(1)
            assertNull("the plan sheet as after any take", s.phase)
            settle() // the take's own plan change is done (TrackToPlanState: just after done(true)); the plan's mark is taken
            assertTrue("Back in the plan goes to the cards", s.canGoBack(fake.planMark()))
            assertTrue(s.backToCards(fake.planMark()))
            assertEquals(SuggestPhase.CARDS, s.phase)
            assertEquals("the same cards", shown, s.cards)
            assertEquals("the taken card chosen", 1, s.chosen)
            assertEquals(s.cards[1].points(), s.loop)
            assertEquals("no new search", 1, fake.asks.size)
            // the panel over the unchanged taken plan stays; Back on it is „Wunsch ändern“ again
            s.planNow(planned = true, mark = fake.planMark())
            assertEquals(SuggestPhase.CARDS, s.phase)
            s.back()
            assertTrue(s.wishOpen)
        }
    }

    /** The plan changed after the take (a point, the activity, …): Back does not bring the old cards; the plan stays. */
    @Test fun aPlanChangedAfterTheTakeDoesNotBringTheOldCards() {
        for (edit in listOf<(Fake) -> Unit>({ it.planEdits++ }, { it.planActivity = "MTB|0" })) {
            val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95), card(2, 10.1, 6.96)) })))
            runBlocking {
                val s = SuggestSlice(this, fake, on = true)
                s.open2h(hilden, Activity.HIKE, 2); s.ok()
                while (s.phase != SuggestPhase.CARDS) yield()
                s.take(0)
                settle()
                edit(fake)
                assertFalse("a changed plan: Back is the plan's own", s.canGoBack(fake.planMark()))
                assertFalse(s.backToCards(fake.planMark()))
                assertNull(s.phase)
                assertEquals(1, fake.asks.size)
            }
        }
    }

    /** Back to the cards, then the plan changes (a point set on the map): the panel gives the sheet back, as before. */
    @Test fun theCardsBackOverTheTakenPlanCloseWhenThePlanChanges() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) })))
        runBlocking {
            val s = SuggestSlice(this, fake, on = true)
            s.open2h(hilden, Activity.HIKE, 2); s.ok()
            while (s.phase != SuggestPhase.CARDS) yield()
            s.take(0); settle()
            assertTrue(s.backToCards(fake.planMark()))
            fake.planEdits++
            s.planNow(planned = true, mark = fake.planMark())
            assertNull(s.phase)
            assertFalse("and no way back to them any more", s.canGoBack(fake.planMark()))
        }
    }

    /** ✕ after a take's way back: the cards are gone for good – Back in the plan is the plan's own again. */
    @Test fun closeForgetsTheTakenCards() {
        val fake = Fake(ArrayDeque(listOf({ result(card(1, 8.4, 6.95)) })))
        runBlocking {
            val s = SuggestSlice(this, fake, on = true)
            s.open2h(hilden, Activity.HIKE, 2); s.ok()
            while (s.phase != SuggestPhase.CARDS) yield()
            s.take(0); settle()
            assertTrue(s.backToCards(fake.planMark()))
            s.close()
            assertFalse(s.canGoBack(fake.planMark()))
        }
    }
}
