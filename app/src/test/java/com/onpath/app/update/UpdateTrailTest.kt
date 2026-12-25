package com.onpath.app.update

import android.app.Activity
import android.app.Application
import com.onpath.app.data.Prefs
import com.onpath.app.debug.Problems
import com.onpath.app.ui.AppUpdates
import com.onpath.app.ui.AppViewModel.UpdateState
import com.onpath.app.ui.NoticeKind
import com.onpath.strings.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * The in-app update leaves a trail in events.log (backlog item 2026-12-06, point 1): one line per step – asked during a
 * tour / put off, permission screen opened and back, download started / done with the sha, installer opened, back from
 * the installer without installing, stopped. A field report then shows where an update stopped.
 * And the check itself while GitHub is in trouble: one more try, then its own sentence.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // native SQLite would load a native runtime that breaks Paparazzi (layoutlib) in the same test JVM
class UpdateTrailTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Job())
    private var allowed = true
    private var touring = false
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val apk = ByteArray(2_000) { (it * 7).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    /** What the server answers next: a status, or [SILENT] = the request hangs. Empty = 200 with the APK. */
    private val answers = java.util.concurrent.ConcurrentLinkedQueue<Int>()
    private val held = java.util.concurrent.ConcurrentLinkedQueue<java.net.Socket>()
    @Volatile private var latestTag = "v99.0.0"
    private val latest get() = """{"tag_name":"$latestTag","assets":[{"name":"onpath.apk","browser_download_url":"https://x/onpath.apk","size":1}]}"""
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val s = try { socket.accept() } catch (_: Exception) { break } // expected: closed at the end of the test
                val code = answers.poll()
                if (code == SILENT) { held += s; continue }
                s.use { c ->
                    val r = c.getInputStream().bufferedReader()
                    while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break }
                    val body = when (code) { null -> apk; 200 -> latest.toByteArray(); else -> ByteArray(0) }
                    c.getOutputStream().apply {
                        write("HTTP/1.1 ${code ?: 200} X\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush()
                    }
                }
            }
        }
    }

    @After fun stop() { scope.cancel(); socket.close(); held.forEach { it.close() } }

    private fun updates(rel: AppUpdater.Release) = AppUpdates(app, scope, Prefs(app), recording = { touring },
        say = { _: String, _: NoticeKind -> }, unsay = {}, canInstall = { allowed },
        api = AppUpdater.Api("http://127.0.0.1:${socket.localPort}", retryPauseMs = 1, readTimeoutMs = 300)).also { it.update = UpdateState.Available(rel) }

    private fun trail(since: Long) = Problems.events().filter { it.area == "update" && it.time >= since }.map { it.message }.reversed()

    /** Wait for a state, not a pause (testing.md): the download runs on IO, its end posts to the main looper. */
    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!cond()) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            check(System.currentTimeMillis() < end) { "timeout: $what" }
            Thread.sleep(10)
        }
    }

    @Test fun duringATourAskedThenPutOff() {
        val t0 = System.currentTimeMillis()
        touring = true
        val u = updates(AppUpdater.Release("9.9.9", "", "https://invalid.invalid/x.apk", 1, ""))
        u.install(from = activity)
        u.putOffUntilAfterTour()
        u.putOffUntilAfterTour() // a second dismiss writes nothing more
        assertEquals(listOf("install tapped during a tour: asked first", "install v9.9.9: put off until after the tour"), trail(t0))
    }

    @Test fun permissionScreenOpenedAndBack() {
        val t0 = System.currentTimeMillis()
        allowed = false
        val u = updates(AppUpdater.Release("9.9.9", "", "https://invalid.invalid/x.apk", 1, ""))
        u.install(from = activity)
        u.backFromPermission(activity)
        val t = trail(t0)
        assertEquals(2, t.size)
        assertTrue(t[0], t[0].startsWith("install v9.9.9: permission missing, Android's screen opened (in OnPath's task)"))
        assertEquals("back from the permission screen: not allowed, nothing done", t[1])
    }

    @Test fun downloadDoneWithShaInstallerOpenedAndBackWithoutInstalling() {
        val t0 = System.currentTimeMillis()
        val u = updates(AppUpdater.Release("9.9.9", "", "http://127.0.0.1:${socket.localPort}/onpath.apk", apk.size.toLong(), "", apkSha256 = sha))
        u.install(from = activity)
        waitFor("installer opened") { trail(t0).any { it.endsWith("Android installer opened") } }
        u.backFromPermission(activity) // OnPath on screen again: the installer was cancelled
        u.backFromPermission(activity) // a later return writes nothing more
        assertEquals(listOf(
            "install v9.9.9: download started (2000 bytes, sha256 ${sha.take(12)})",
            "install v9.9.9: download done (2000 bytes, sha256 ${sha.take(12)} matches)",
            "install v9.9.9: Android installer opened",
            "back from Android's installer: v9.9.9 not installed (cancelled there or failed), current version kept",
        ), trail(t0))
    }

    /** Field bug 2026-12-25: GitHub answered 504 for minutes and the app told the user to check the internet connection. */
    @Test fun theCheckTriesABusyServerOnceMoreAndNamesIt() {
        val u = updates(AppUpdater.Release("9.9.9", "", "https://invalid.invalid/x.apk", 1, ""))
        fun check(vararg server: Int): UpdateState {
            answers += server.toList()
            u.check(manual = true)
            waitFor("check done, now ${u.update}") { u.update != UpdateState.Checking }
            assertTrue("every answer asked for, left: $answers", answers.isEmpty())
            return u.update
        }
        val busy = UpdateState.Failed(Txt.s(Res.string.msg_update_server_busy))
        assertEquals("busy twice", busy, check(504, 504))
        assertEquals("no answer in time, twice", busy, check(SILENT, SILENT))
        assertEquals("busy once", "99.0.0", (check(504, 200) as? UpdateState.Available)?.release?.version)
        assertEquals("an answer nobody can read (the APK's bytes)", busy, check())
        // „Interne Updates“ on: the list is asked first, then the latest release
        Prefs(app).internalUpdates = true
        assertEquals("the list busy, a newer release there", "99.0.0", (check(504, 504, 200) as? UpdateState.Available)?.release?.version)
        latestTag = "v0.0.1"
        assertEquals("the list busy, no newer release: never up to date", busy, check(504, 504, 200))
        assertEquals("the list unreadable (one release, no list)", busy, check(200, 200))
        socket.close()
        assertEquals("no connection at all", UpdateState.Failed(Txt.s(Res.string.msg_update_check_failed)), check())
    }

    @Test fun aFailedDownloadSaysStopped() {
        val t0 = System.currentTimeMillis()
        val u = updates(AppUpdater.Release("9.9.9", "", "http://127.0.0.1:1/none.apk", 10, ""))
        u.install(from = activity)
        waitFor("stopped") { trail(t0).any { "stopped" in it } }
        assertTrue(trail(t0).last(), trail(t0).last().startsWith("install v9.9.9: stopped ("))
        assertTrue("the error is in Problems too", Problems.snapshot().any { it.area == "update" && "current version kept" in it.message })
    }
}

/** The server takes the request and never answers. */
private const val SILENT = 0
