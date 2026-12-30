package com.onpath.app.cells

import com.onpath.app.debug.Problems
import java.io.File

/**
 * Copies the installed version's [f] (addresses, suggest file – [CellStore.installedFile]) to [dest] in the download
 * folder when it is the same file: only a copy with the manifest's size and sha256 counts. False = download it
 * (not the same file, changed on the phone, or the copy failed – reported).
 */
internal fun CellStore.copyInstalled(c: CellId, f: CellManifest.File, dest: File): Boolean {
    val src = installedFile(c, f) ?: return false
    val tmp = File(dest.path + ".reuse") // never the ".part" a download resumes from
    try {
        dest.parentFile?.mkdirs()
        src.copyTo(tmp, overwrite = true)
        if (tmp.length() == f.size && com.onpath.app.net.HttpDownload.sha256Of(tmp) == f.sha256) {
            if (!tmp.renameTo(dest)) throw java.io.IOException("could not save ${f.name}")
            return true
        }
        Problems.warn("cells", "Map area $c: ${f.name} on the phone is not what was installed; downloaded again")
    } catch (e: Exception) {
        Problems.warn("cells", "Map area $c: ${f.name} on the phone could not be reused; downloaded again", e)
    }
    tmp.delete()
    return false
}
