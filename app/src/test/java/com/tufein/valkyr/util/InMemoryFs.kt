package com.tufein.valkyr.util

import java.io.ByteArrayInputStream
import java.io.InputStream

/** A [RemoteFs] in memory for the tests: folders are paths ending in "/" internally, the root always exists. */
class InMemoryFs : RemoteFs {
    private val files = LinkedHashMap<String, ByteArray>()
    private val dirs = linkedSetOf("/")
    val calls = ArrayList<String>()
    var clock = 1_000_000L

    private fun parent(path: String) = path.substringBeforeLast('/').ifEmpty { "/" }

    override fun stat(path: String): FsEntry? {
        calls += "stat $path"
        return when {
            path in dirs -> FsEntry(path.substringAfterLast('/'), true, 0, clock)
            path in files -> FsEntry(path.substringAfterLast('/'), false, files.getValue(path).size.toLong(), clock)
            else -> null
        }
    }

    override fun list(path: String): List<FsEntry> {
        calls += "list $path"
        val prefix = if (path == "/") "/" else "$path/"
        return (dirs.filter { it != path && parent(it) == path }.map { FsEntry(it.removePrefix(prefix), true, 0, clock) } +
            files.filter { parent(it.key) == path }.map { FsEntry(it.key.removePrefix(prefix), false, it.value.size.toLong(), clock) })
    }

    override fun read(path: String, maxBytes: Long): ByteArray? {
        val bytes = files[path] ?: return null
        if (bytes.size > maxBytes) throw DavException(DavProblem.TOO_LARGE)
        return bytes
    }

    override fun <T> readStream(path: String, read: (InputStream) -> T): T? = files[path]?.let { read(ByteArrayInputStream(it)) }

    override fun write(path: String, bytes: ByteArray) {
        calls += "write $path"
        if (parent(path) !in dirs) throw DavException(DavProblem.NOT_FOUND)
        files[path] = bytes
    }

    override fun writeStream(path: String, size: Long, open: () -> InputStream) = write(path, open().use { it.readBytes() })

    override fun mkdir(path: String) {
        calls += "mkdir $path"
        if (parent(path) !in dirs) throw DavException(DavProblem.NOT_FOUND)
        dirs += path
    }

    override fun rename(from: String, to: String, replace: Boolean): Boolean {
        calls += "rename $from $to"
        val bytes = files[from] ?: throw DavException(DavProblem.NOT_FOUND)
        if (to in files && !replace) return false
        files.remove(from); files[to] = bytes
        return true
    }

    override fun delete(path: String) {
        calls += "delete $path"
        if (files.remove(path) != null) return
        if (path in dirs) {
            if (files.keys.any { parent(it) == path } || dirs.any { it != path && parent(it) == path }) throw DavException(DavProblem.CONFLICT, 0, "not empty")
            dirs.remove(path)
        }
    }

    fun text(path: String): String? = files[path]?.toString(Charsets.UTF_8)
    fun names(): Set<String> = files.keys + dirs
}
