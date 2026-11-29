package com.tufein.valkyr.util

import java.io.InputStream

/**
 * 10.4: a [DavStore] on top of a [RemoteFs] (SFTP, SMB), so the cloud backup, device sync and document sync run on a
 * plain file share exactly as they do on WebDAV. Addresses stay URLs (`sftp://host/path/…`); only their decoded paths
 * reach the file system.
 *
 * A file system gives no ETag that would hold up against two writers, so files come back without one: the sync engines
 * then read the file again before the write and read it back after it ([DavConditionalWriter]), and a write is made as
 * `<name>.valkyr-tmp` and renamed into place so a reader never sees half a file. Pure JVM for the tests.
 */
class FsDavStore(val fs: RemoteFs, private val baseUrl: String) : DavStore {

    @Volatile private var last = baseUrl
    override val lastUrl: String get() = last

    private val origin = WebDavPaths.originOf(baseUrl)

    private fun pathOf(url: String): String { last = url; return WebDavPaths.pathKey(url) }

    private fun hrefOf(path: String, directory: Boolean): String {
        val segments = path.split('/').filter { it.isNotEmpty() }
        return WebDavPaths.join("$origin/", segments, asCollection = directory)
    }

    private fun entryOf(parent: String, e: FsEntry): WebDavXml.Entry {
        val path = (if (parent == "/") "" else parent) + "/" + e.name
        val href = hrefOf(path, e.isDirectory)
        return WebDavXml.Entry(href, WebDavPaths.pathKey(href), e.name, e.isDirectory, if (e.isDirectory) null else e.size, e.modifiedMs.takeIf { it > 0 })
    }

    override fun propfind(url: String, depth: Int): List<WebDavXml.Entry> {
        val path = pathOf(url)
        val self = fs.stat(path) ?: throw DavException(DavProblem.NOT_FOUND, 0, "not found")
        val parent = path.substringBeforeLast('/', "").ifEmpty { "/" }
        val me = if (path == "/") WebDavXml.Entry(hrefOf("/", true), "/", "", true) else entryOf(parent, self.copy(name = path.substringAfterLast('/')))
        return if (self.isDirectory && depth > 0) listOf(me) + list(url) else listOf(me)
    }

    override fun list(url: String): List<WebDavXml.Entry> {
        val path = pathOf(url)
        return fs.list(path).filter { it.name.isNotEmpty() && it.name != "." && it.name != ".." && !it.name.endsWith(TEMP_SUFFIX) }.map { entryOf(path, it) }
    }

    override fun exists(url: String): Boolean = fs.stat(pathOf(url)) != null

    override fun get(url: String, maxBytes: Long): DavFile? = fs.read(pathOf(url), maxBytes)?.let { DavFile(it, null) }

    override fun put(url: String, bytes: ByteArray, contentType: String, ifMatch: String?, ifNoneMatch: Boolean): String? {
        val path = pathOf(url)
        // No ETags here: a condition that cannot be checked is never taken as met.
        if (ifMatch != null) throw DavException(DavProblem.PRECONDITION, 0, "a file share has no ETag")
        if (ifNoneMatch && fs.stat(path) != null) throw DavException(DavProblem.PRECONDITION, 0, "the file exists")
        val temp = path + TEMP_SUFFIX
        fs.write(temp, bytes)
        try {
            if (!fs.rename(temp, path, replace = true)) throw DavException(DavProblem.SERVER, 0, "rename failed")
        } catch (e: Exception) {
            runCatching { fs.delete(temp) }
            throw e
        }
        return null
    }

    override fun ensureCollection(url: String, root: String): Boolean {
        val target = pathOf(url)
        val top = WebDavPaths.pathKey(root)
        var created = false
        var current = if (top == "/") "" else top
        val rest = target.removePrefix(top).split('/').filter { it.isNotEmpty() }
        // The folders from the root down: the root itself must exist already.
        for (name in rest) {
            current = "$current/$name"
            val found = fs.stat(current)
            if (found == null) { fs.mkdir(current); created = true }
            else if (!found.isDirectory) throw DavException(DavProblem.CONFLICT, 0, "a file is in the way")
        }
        return created
    }

    override fun move(from: String, to: String): Boolean = fs.rename(pathOf(from), pathOf(to), replace = true)

    override fun moveNoReplace(from: String, to: String): Boolean {
        if (!fs.rename(pathOf(from), pathOf(to), replace = false)) throw DavException(DavProblem.PRECONDITION, 0, "the target exists")
        return true
    }

    override fun delete(url: String) = deleteTree(pathOf(url), 0)

    private fun deleteTree(path: String, depth: Int) {
        val found = fs.stat(path) ?: return
        if (found.isDirectory) {
            if (depth > MAX_DEPTH) throw DavException(DavProblem.BAD_RESPONSE, 0, "too deep")
            fs.list(path).filter { it.name != "." && it.name != ".." }.forEach { deleteTree((if (path == "/") "" else path) + "/" + it.name, depth + 1) }
        }
        fs.delete(path)
    }

    override fun putStream(url: String, size: Long, open: () -> InputStream, ifNoneMatch: Boolean) {
        val path = pathOf(url)
        if (ifNoneMatch && fs.stat(path) != null) throw DavException(DavProblem.PRECONDITION, 0, "the file exists")
        val temp = path + TEMP_SUFFIX
        fs.writeStream(temp, size, open)
        try {
            if (!fs.rename(temp, path, replace = !ifNoneMatch)) throw DavException(DavProblem.PRECONDITION, 0, "the file exists")
        } catch (e: Exception) {
            runCatching { fs.delete(temp) }
            throw e
        }
    }

    override fun <T> getStream(url: String, read: (InputStream) -> T): T? = fs.readStream(pathOf(url), read)

    companion object {
        const val TEMP_SUFFIX = ".valkyr-tmp"
        private const val MAX_DEPTH = 8
    }
}
