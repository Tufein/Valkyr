package com.tufein.valkyr.util

import java.io.InputStream

/** One file or folder on a remote file system (SFTP, SMB); [modifiedMs] is 0 when the server did not say. */
data class FsEntry(val name: String, val isDirectory: Boolean, val size: Long, val modifiedMs: Long)

/**
 * 10.4: what a remote file system must offer so the cloud backup and the syncs can run on it ([FsDavStore] turns it into
 * a [DavStore]). Paths are decoded and absolute (`/home/stefan/Valkyr/sync/library.json`). Every call is blocking and
 * fails with a [DavException]: a wrong login is [DavProblem.AUTH], an unknown or changed host key [DavProblem.TLS],
 * no connection [DavProblem.NETWORK], a refused folder [DavProblem.FORBIDDEN].
 */
interface RemoteFs {
    /** The entry at [path], or null when there is none. */
    fun stat(path: String): FsEntry?

    /** The members of the folder [path] (itself left out); empty when it does not exist. */
    fun list(path: String): List<FsEntry>

    /** The file's bytes; null when there is none; fails with [DavProblem.TOO_LARGE] above [maxBytes]. */
    fun read(path: String, maxBytes: Long): ByteArray?

    /** Reads the file through [read] without holding it in memory; null when there is none. */
    fun <T> readStream(path: String, read: (InputStream) -> T): T?

    /** Creates or replaces the file [path] (its folder must exist). */
    fun write(path: String, bytes: ByteArray)

    /** Creates or replaces the file [path] with [size] bytes taken from [open]. */
    fun writeStream(path: String, size: Long, open: () -> InputStream)

    /** Creates the folder [path] (its parent must exist). */
    fun mkdir(path: String)

    /** Renames [from] to [to]; with [replace] an existing [to] is replaced, without it false is returned when [to] exists. */
    fun rename(from: String, to: String, replace: Boolean): Boolean

    /** Removes a file or an empty folder; one that is already gone counts as done. */
    fun delete(path: String)

    /** Drops the connection (it is opened again on the next call). */
    fun close() {}
}
