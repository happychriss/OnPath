package com.onpath.app.files

import com.onpath.app.data.AtomicFiles
import java.io.File

/** [Disk]'s JVM driver: `java.io.File`, writes through [AtomicFiles] (the same atomic replace as everywhere). */
object JvmDisk : DiskDriver {
    override fun isFile(path: String) = File(path).isFile
    override fun isDirectory(path: String) = File(path).isDirectory
    override fun exists(path: String) = File(path).exists()
    override fun readText(path: String) = File(path).readText()
    override fun writeText(path: String, text: String) = AtomicFiles.writeText(File(path), text)
    override fun delete(path: String) = File(path).delete()
    override fun mkdirs(path: String) = File(path).mkdirs()
}
