package com.onpath.app.data

import com.onpath.app.cells.NetworkStatus
import com.onpath.app.debug.Problems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Flow 7's question for the routing data (captain 2026-12-05, F-OFF-03): with „Karten nur im WLAN“ the routing data never comes
 * over mobile data – also when the Wi-Fi goes while a download runs: before the next batch and within a batch (its progress), not
 * only when the run starts ([RoutingDataLoader] start). What is on its way may arrive; the partial file stays; Wi-Fi back, it goes on.
 * The loader is driven as the app drives it: [RoutingDataLoader.ensure], the network callback's [RoutingDataLoader.retry].
 */
class RoutingDataWifiOnlyTest {
    private class Net(@Volatile var wifi: Boolean = true) : NetworkStatus {
        override fun connected() = true
        override fun unmetered() = wifi
    }

    private val dir: File = Files.createTempDirectory("seg").toFile()

    @Before fun clean() = Problems.clear()

    /** Two whole 5° files = two batches; the Wi-Fi goes while the first one loads (its last bytes still come). */
    @Test fun wifiGoneDuringABatch_theNextBatchWaitsForWifi() {
        val net = Net()
        val calls = mutableListOf<String>()
        val l = RoutingDataLoader(dir, net, { true }, launch = { it() },
            download = { names, d, progress, _ ->
                calls += names.joinToString("+")
                progress(50, 100)
                if (calls.size == 1) net.wifi = false // the radio drops; this batch's rest is on its way
                progress(100, 100)
                names.forEach { File(d, it).writeText("downloaded") }
            })
        l.ensure(listOf("E5_N45.rd5", "E10_N45.rd5"))
        assertEquals("with „Karten nur im WLAN“ no further batch over mobile data", listOf("E5_N45.rd5"), calls)
        assertEquals("the rest waits for Wi-Fi", RoutingDataLoader.Phase.WIFI, l.status?.phase)
        assertTrue(Problems.snapshot().map { it.message }.toString(), Problems.snapshot().any { it.message.startsWith("Routing data download paused: no Wi-Fi") })

        net.wifi = true
        l.retry() // the phone's network callback
        assertEquals(listOf("E5_N45.rd5", "E10_N45.rd5"), calls)
        assertTrue(File(dir, "E10_N45.rd5").isFile)
    }

    /** Within one batch: once the Wi-Fi is gone the download is told to stop (its cancel signal), the partial file stays. */
    @Test fun wifiGoneWithinABatch_theDownloadStops() {
        val net = Net()
        var seenAfterDrop: Boolean? = null
        val l = RoutingDataLoader(dir, net, { true }, launch = { it() },
            download = { _, _, progress, cancelled ->
                progress(10, 100)
                net.wifi = false
                progress(20, 100)
                seenAfterDrop = cancelled()
                if (seenAfterDrop == true) throw Rd5PartStore.Cancelled()
            })
        l.ensure(listOf("E5_N45.rd5"))
        assertEquals("the running download is told to stop once the Wi-Fi is gone", true, seenAfterDrop)
        assertEquals("it waits for Wi-Fi", RoutingDataLoader.Phase.WIFI, l.status?.phase)
    }
}
