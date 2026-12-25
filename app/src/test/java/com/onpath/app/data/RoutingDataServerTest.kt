package com.onpath.app.data

import com.onpath.app.net.UserAgent
import com.onpath.app.routing.Rd5Parts.Part
import com.onpath.app.routing.Rd5PartsTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Routing data comes from our server (web/host/src/segments.js) over real HTTP: parts, the date check, a whole file, the server down. */
class RoutingDataServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val base = "http://127.0.0.1:${socket.localPort}/segments/"
    @Volatile private var file = File("")
    @Volatile private var down = false
    /** Each request as "METHOD path user-agent". */
    private val log = java.util.Collections.synchronizedList(ArrayList<String>())

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val s = try { socket.accept() } catch (_: Exception) { break } // expected: closed at the end of the test
                s.use { c ->
                    val reader = c.getInputStream().bufferedReader()
                    val (method, path) = reader.readLine()?.split(' ') ?: return@use
                    val h = generateSequence { reader.readLine()?.ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    log += "$method $path ${h["user-agent"]}"
                    val all = if (down) ByteArray(0) else file.readBytes()
                    val range = h["range"]?.removePrefix("bytes=")?.split('-')?.takeIf { !down }
                    val body = if (range == null) all else all.copyOfRange(range[0].toInt(), range[1].toInt() + 1)
                    val status = if (down) "503 Down" else if (range == null) "200 OK" else "206 Partial Content"
                    val more = if (range == null) "" else "Content-Range: bytes ${range[0]}-${range[1]}/${all.size}\r\n"
                    c.getOutputStream().apply {
                        write(("HTTP/1.1 $status\r\nContent-Length: ${body.size}\r\n${more}ETag: \"v1\"\r\n" +
                            "Last-Modified: Fri, 19 Dec 2025 02:00:00 GMT\r\nConnection: close\r\n\r\n").toByteArray())
                        if (method != "HEAD") write(body)
                        flush()
                    }
                }
            }
        }
    }

    @After fun stop() = socket.close()

    @Test fun theAddressIsOurPlannersAndEveryRequestSaysWhoAsks() {
        assertEquals("https://plan-test.onpath.earth/segments/", SegmentDownloader.BASE_URL)
        assertEquals("OnPath/0.14.0 (+https://onpath.earth)", UserAgent.of("0.14.0"))
        file = Rd5PartsTest.fakeRemoteFile(tmp.newFolder("server"), Rd5PartsTest.sizes()).first
        val seg = tmp.newFolder("segments")
        SegmentDownloader.download("E10_N45.rd5", seg, baseUrl = base)
        assertArrayEquals(file.readBytes(), File(seg, "E10_N45.rd5").readBytes())
        // just loaded: the server's date is not newer, nothing is loaded again
        assertFalse(SegmentDownloader.refreshIfNewer("E10_N45.rd5", seg, base))
        val me = UserAgent.of(com.onpath.app.BuildConfig.VERSION_NAME)
        assertEquals(listOf("GET /segments/E10_N45.rd5 $me", "HEAD /segments/E10_N45.rd5 $me"), log.toList())
    }

    /** Meran is on the phone, then the server is down: the next part fails with a plain message, Meran stays and stays usable. */
    @Test fun serverDownKeepsWhatIsHere() {
        file = Rd5PartsTest.fakeRemoteFile(tmp.newFolder("server"), Rd5PartsTest.sizes()).first
        val meran = Part(11, 46); val ulten = Part(10, 46)
        val seg = tmp.newFolder("segments")
        Rd5PartStore(seg, HttpRd5Remote(base)).download(listOf(meran))
        val before = File(seg, "E10_N45.rd5").readBytes()

        down = true; log.clear()
        val store = Rd5PartStore(seg, HttpRd5Remote(base)) // the app started again
        try {
            store.download(listOf(ulten)); fail("expected an error")
        } catch (e: java.io.IOException) {
            assertTrue(e.message, e.message.orEmpty().contains("503"))
        }
        assertEquals(1, log.size)
        assertTrue(store.has(meran)); assertFalse(store.has(ulten))
        assertArrayEquals(before, File(seg, "E10_N45.rd5").readBytes())

        down = false
        store.download(listOf(ulten))
        assertTrue(store.has(meran) && store.has(ulten))
        assertTrue(log.all { it.endsWith(UserAgent.of(com.onpath.app.BuildConfig.VERSION_NAME)) })
    }
}
