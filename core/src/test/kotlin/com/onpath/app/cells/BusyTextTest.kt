package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

/**
 * Field report 2026-12-02 (owner's Pixel 8): a 429 said „Der Kartenserver ist ausgelastet“ – wrong, the network's
 * limit of calls a minute was reached. The doorman's `code` says which limit, Retry-After / retry_at say when;
 * each case has its own text (owner's choice 1B / 2B / 3A).
 */
class BusyTextTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun <T> inLocale(l: Locale, block: () -> T): T {
        val old = Locale.getDefault()
        Locale.setDefault(l)
        try { return block() } finally { Locale.setDefault(old) }
    }

    @Test fun rateLimitIsAShortPauseWithItsMinutes() = inLocale(Locale.ENGLISH) {
        assertEquals("Short pause loading maps – continues in 1 minute.",
            CellApi.busyText("""{"error":"too many requests","code":"rate"}""", 60, berlin))
        assertEquals("Short pause loading maps – continues in 2 minutes.",
            CellApi.busyText("""{"error":"too many requests","code":"rate"}""", 90, berlin))
    }

    @Test fun dailyQuotaSaysTheQuotaAndTheLocalTime() {
        val body = """{"error":"Daily limit for new map areas reached.","code":"ip-day","quota":"ip-day","limit":150,"retry_at":"2026-12-03T00:00:00.000Z"}"""
        inLocale(Locale.GERMANY) {
            assertEquals("Heute schon 150 neue Gebiete angefragt – mehr ab 1:00 Uhr.", CellApi.busyText(body, 10_800, berlin))
        }
        inLocale(Locale.ENGLISH) {
            assertEquals("150 new areas asked for today – more from 1:00.", CellApi.busyText(body, 10_800, berlin))
        }
    }

    @Test fun fullQueueSaysTheNextTry() = inLocale(Locale.GERMANY) {
        assertEquals("Der Kartenserver hat gerade zu viele Gebiete in Arbeit – neuer Versuch in 10 Minuten.",
            CellApi.busyText("""{"error":"The map server is busy – please try again later.","code":"queue"}""", 600, berlin))
    }

    @Test fun anOlderServerWithoutCodeOrNoBodyIsAPause() = inLocale(Locale.ENGLISH) {
        // a doorman before the code field: its queue answer is told by its error text, the rest is the rate limit
        assertEquals("The map server has too many areas in progress – retrying in 10 minutes.",
            CellApi.busyText("""{"error":"The map server is busy – please try again later."}""", 600, berlin))
        assertEquals("Short pause loading maps – continues in 1 minute.", CellApi.busyText("""{"error":"too many requests"}""", null, berlin))
        assertEquals("Short pause loading maps – continues in 1 minute.", CellApi.busyText(null, null, berlin))
        assertEquals("Short pause loading maps – continues in 1 minute.", CellApi.busyText("not json", 60, berlin))
    }
}
