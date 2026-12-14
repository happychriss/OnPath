package com.onpath.app.data

import com.onpath.app.debug.Problems
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.NoSuchFileException
import java.nio.file.StandardOpenOption
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The fsync of files written on the main thread, a moment later on a thread of its own: the file is written and renamed at
 * once (`AtomicFiles.write(sync = false)` – a crash or kill of the app loses nothing, the system holds the data), only the
 * wait for the storage moves. Measured on the Pixel 7 2026-12-14 for the navigation's two files: up to 3.5 s on the main
 * thread while a 750 MB map file was written, 0.8 s at most until the later fsync was done. What can be lost: the phone
 * goes OFF within that moment – then the file may be old, empty or missing (`navigation/FollowMemory` notices that).
 *
 * Files asked for again before their turn are synced once, as they are then. [exec] runs one task at a time.
 */
class SyncLater(private val exec: Executor) {
    private val waiting = LinkedHashSet<File>()

    /** [file] (just renamed into place) is synced soon, its folder after it. Never blocks, never throws. */
    fun later(file: File) {
        val first = synchronized(waiting) { waiting.add(file.absoluteFile) && waiting.size == 1 }
        if (first) try { exec.execute { syncWaiting() } } catch (e: Exception) {
            Problems.warn("data", "${file.name}: the later sync could not be queued (written; a power loss now could lose it)", e)
            synchronized(waiting) { waiting.clear() }
        }
    }

    private fun syncWaiting() {
        val files = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
        for (f in files) try {
            AtomicFiles.noteSync(f)
            FileChannel.open(f.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: NoSuchFileException) {
            // expected: deleted since (the guidance ended) – nothing to sync but the folder below
        } catch (e: Exception) {
            Problems.warn("data", "${f.name}: not synced (written; a power loss now could lose it)", e)
        }
        files.mapNotNull { it.parentFile }.distinct().forEach { AtomicFiles.syncDir(it) }
    }

    companion object {
        /** The app's one. A daemon thread: it never keeps the process alive, and what it has not synced yet is written. */
        val shared by lazy { SyncLater(Executors.newSingleThreadExecutor { r -> Thread(r, "onpath-sync-later").apply { isDaemon = true } }) }
    }
}
