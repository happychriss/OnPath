package com.onpath.app.live

import com.onpath.app.debug.Problems
import com.onpath.app.files.Disk

/**
 * The shared tour's remembered state on disk: one text in `files/live/share.txt` (docs/design/live-tracking.md) –
 * or, with [name] [PLANNED], the tour's planned arrival ([PlannedArrivals]);
 * replaced atomically so a kill in the middle leaves the old or the new text, never half of one. Not in the Android
 * backup (the backup rules list what is included; `live/` is not) – a restored phone must not reuse a link.
 *
 * Never throws: a file that cannot be read is "no share" and a write that fails is reported – the uploader keeps its
 * memory copy for this process. Only the live lane's thread calls it.
 */
class LiveFiles(private val dir: String, private val name: String = FILE) : LiveStore {
    private val file get() = Disk.child(dir, name)

    override fun read(): String? = try {
        val f = file
        if (Disk.isFile(f)) Disk.readText(f).takeIf { it.isNotBlank() } else null
    } catch (e: Exception) {
        Problems.warn("live", "Live sharing: the saved $name could not be read – ${if (name == FILE) "sharing is off" else "taken as none"}", e)
        null
    }

    override fun write(text: String?) {
        try {
            val f = file
            if (text == null) {
                if (Disk.exists(f) && !Disk.delete(f)) Problems.warn("live", "Live sharing: the saved $name could not be removed")
                return
            }
            if (!Disk.isDirectory(dir) && !Disk.mkdirs(dir) && !Disk.isDirectory(dir)) {
                Problems.warn("live", "Live sharing: the folder for $name could not be made")
                return
            }
            Disk.writeText(f, text)
        } catch (e: Exception) {
            Problems.warn("live", "Live sharing: $name could not be saved (kept in memory while the app runs)", e)
        }
    }

    companion object {
        const val FILE = "share.txt"
        /** The planned arrival of the tour being shared ([PlannedArrivals]). */
        const val PLANNED = "planned.txt"
    }
}
