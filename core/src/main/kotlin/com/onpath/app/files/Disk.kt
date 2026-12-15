package com.onpath.app.files

import java.io.IOException

/**
 * The one place :core reads and writes WHOLE small files by (port for "files", docs/design/multiplatform.md req. 2): a file is
 * a path text, the calls are the ones a small store needs – exists / read all / write all (atomic) / delete / make folders.
 * The default driver is [JvmDisk] (java.io.File + AtomicFiles: the phone, the unit tests); a target without `java.io.File`
 * (iOS) sets its own. Only the stores that read and write one whole text through it are on it; streams, random access,
 * folders listings and the map store keep `java.io.File` for now (SharedCoreRuleTest.jvmCallsInCore says which files).
 */
interface DiskDriver {
    fun isFile(path: String): Boolean
    fun isDirectory(path: String): Boolean
    fun exists(path: String): Boolean
    /** The whole file as UTF-8 text; throws [IOException] when it cannot be read. */
    @Throws(IOException::class) fun readText(path: String): String
    /** Replaces the file atomically (old or new, never half); makes its folder; throws [IOException] on failure. */
    @Throws(IOException::class) fun writeText(path: String, text: String)
    /** True when the file is gone after the call (as `File.delete`: false when it could not be removed). */
    fun delete(path: String): Boolean
    /** As `File.mkdirs`. */
    fun mkdirs(path: String): Boolean
}

object Disk : DiskDriver {
    @Volatile var driver: DiskDriver = JvmDisk

    /** [name] inside the folder [dir]. */
    fun child(dir: String, name: String): String = "$dir/$name"

    /** The last part of [path]. */
    fun nameOf(path: String): String = path.substringAfterLast('/')

    override fun isFile(path: String) = driver.isFile(path)
    override fun isDirectory(path: String) = driver.isDirectory(path)
    override fun exists(path: String) = driver.exists(path)
    override fun readText(path: String) = driver.readText(path)
    override fun writeText(path: String, text: String) = driver.writeText(path, text)
    override fun delete(path: String) = driver.delete(path)
    override fun mkdirs(path: String) = driver.mkdirs(path)
}
