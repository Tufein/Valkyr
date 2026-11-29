package com.tufein.valkyr.data.service

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.auth.NtlmAuthenticator
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.tufein.valkyr.util.DavException
import com.tufein.valkyr.util.DavProblem
import com.tufein.valkyr.util.FsEntry
import com.tufein.valkyr.util.RemoteFs
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 10.5: an SMB share (Windows, Samba, a NAS) as a [RemoteFs], with NTLM login (SMB 2 and 3, signing as the server
 * asks). The first path segment is the share, the rest are folders inside it. One connection is kept for a burst of
 * calls and closed after [IDLE_MS] without one. Nothing here logs the user name, the password or a path.
 */
class SmbFs(
    private val host: String,
    private val port: Int,
    private val share: String,
    private val user: String,
    private val password: String
) : RemoteFs {

    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var session: Session? = null
    private var disk: DiskShare? = null
    private var idle: ScheduledFuture<*>? = null

    /** `DOMAIN\user` names a domain; `user@domain` and a plain name are passed as they are. */
    private fun context(): AuthenticationContext {
        // 10.9: no user name = anonymous, the name "guest" = the guest account; both without a password.
        if (user.isBlank()) return AuthenticationContext.anonymous()
        if (user.equals("guest", ignoreCase = true)) return AuthenticationContext.guest()
        val domain = user.substringBefore('\\', "")
        val name = user.substringAfter('\\')
        return AuthenticationContext(name, password.toCharArray(), domain)
    }

    @Synchronized private fun share(): DiskShare {
        disk?.takeIf { it.isConnected && connection?.isConnected == true }?.let { return it }
        closeNow()
        try {
            val config = SmbConfig.builder()
                .withTimeout(30, TimeUnit.SECONDS)
                .withSoTimeout(30, TimeUnit.SECONDS)
                .withMultiProtocolNegotiate(true)
                .withAuthenticators(NtlmAuthenticator.Factory())
                .build()
            val c = SMBClient(config)
            client = c
            val conn = c.connect(host, port)
            connection = conn
            val s = conn.authenticate(context())
            session = s
            val d = s.connectShare(share) as? DiskShare ?: throw DavException(DavProblem.NOT_FOUND, 0, "not a disk share")
            disk = d
            return d
        } catch (e: Exception) {
            closeNow()
            throw mapped(e)
        }
    }

    @Synchronized private fun closeNow() {
        idle?.cancel(false); idle = null
        runCatching { disk?.close() }
        runCatching { session?.close() }
        runCatching { connection?.close() }
        runCatching { client?.close() }
        disk = null; session = null; connection = null; client = null
    }

    @Synchronized override fun close() = closeNow()

    /** Runs [block] on the share; a connection that went stale is opened again once. */
    @Synchronized private fun <T> op(block: (DiskShare) -> T): T {
        var again = true
        while (true) {
            val d = share()
            try {
                return block(d).also { scheduleIdle() }
            } catch (e: DavException) {
                throw e
            } catch (e: Exception) {
                val problem = mapped(e)
                if (problem.problem == DavProblem.NETWORK && again) { again = false; closeNow(); continue }
                if (problem.problem == DavProblem.NETWORK || problem.problem == DavProblem.TIMEOUT) closeNow()
                throw problem
            }
        }
    }

    private fun scheduleIdle() {
        idle?.cancel(false)
        idle = TIMER.schedule({ close() }, IDLE_MS, TimeUnit.MILLISECONDS)
    }

    private fun mapped(e: Throwable): DavException = when (e) {
        is DavException -> e
        is SMBApiException -> when (e.status) {
            NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_ACCOUNT_DISABLED, NtStatus.STATUS_PASSWORD_EXPIRED,
            NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED -> DavException(DavProblem.AUTH, 0, "login refused")
            NtStatus.STATUS_ACCESS_DENIED -> DavException(DavProblem.FORBIDDEN, 0, "access denied")
            NtStatus.STATUS_BAD_NETWORK_NAME -> DavException(DavProblem.NOT_FOUND, 0, "no such share")
            NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE, NtStatus.STATUS_NOT_FOUND ->
                DavException(DavProblem.NOT_FOUND, 0, "not found")
            NtStatus.STATUS_DISK_FULL -> DavException(DavProblem.NO_SPACE, 0, "disk full")
            NtStatus.STATUS_SHARING_VIOLATION -> DavException(DavProblem.LOCKED, 0, "file in use")
            NtStatus.STATUS_DIRECTORY_NOT_EMPTY, NtStatus.STATUS_OBJECT_NAME_COLLISION -> DavException(DavProblem.CONFLICT, 0, "in the way")
            else -> DavException(DavProblem.SERVER, 0, "smb ${e.status.name.lowercase()}")
        }
        is SocketTimeoutException -> DavException(DavProblem.TIMEOUT, 0, "timeout")
        is UnknownHostException, is ConnectException, is NoRouteToHostException -> DavException(DavProblem.NETWORK, 0, e.javaClass.simpleName)
        is IOException -> DavException(DavProblem.NETWORK, 0, e.javaClass.simpleName)
        is SMBRuntimeException -> {
            val cause = e.cause
            when {
                cause != null && cause !== e -> mapped(cause)
                e.message.orEmpty().contains("auth", ignoreCase = true) -> DavException(DavProblem.AUTH, 0, "login refused")
                else -> DavException(DavProblem.SERVER, 0, "smb error")
            }
        }
        else -> DavException(DavProblem.SERVER, 0, e.javaClass.simpleName)
    }

    /** `/share/a/b` → `a\b` (the share root is the empty string). */
    private fun rel(path: String): String {
        val inShare = path.removePrefix("/").removePrefix(share).trim('/')
        return inShare.replace('/', '\\')
    }

    private fun isNotFound(e: SMBApiException) = e.status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND || e.status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND ||
        e.status == NtStatus.STATUS_NO_SUCH_FILE || e.status == NtStatus.STATUS_NOT_FOUND

    /** What is at [relative] (a share-relative path), or null; servers differ in the "not found" status they answer with. */
    private fun entryAt(d: DiskShare, relative: String, name: String): FsEntry? = try {
        val info = d.getFileInformation(relative)
        FsEntry(name, info.standardInformation.isDirectory, info.standardInformation.endOfFile, info.basicInformation.lastWriteTime.toEpochMillis())
    } catch (e: SMBApiException) { if (isNotFound(e)) null else throw e }

    override fun stat(path: String): FsEntry? = op { d -> entryAt(d, rel(path), path.substringAfterLast('/')) }

    override fun list(path: String): List<FsEntry> = op { d ->
        try {
            d.list(rel(path)).asSequence().filter { it.fileName != "." && it.fileName != ".." }.take(MAX_ENTRIES).map {
                FsEntry(it.fileName, it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L, it.endOfFile, it.lastWriteTime.toEpochMillis())
            }.toList()
        } catch (e: SMBApiException) { if (isNotFound(e)) emptyList() else throw e }
    }

    private fun openRead(d: DiskShare, path: String) =
        d.openFile(rel(path), EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)

    /** Reads exactly [size] bytes of [file] and then reports the end without asking the server for more (not every server answers a read past the end the same way). */
    private class SizedInput(private val file: com.hierynomus.smbj.share.File, private val size: Long) : InputStream() {
        private var position = 0L
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (position >= size) return -1
            val n = file.read(buffer, position, offset, minOf(length.toLong(), size - position).toInt())
            if (n <= 0) return -1
            position += n
            return n
        }
    }

    override fun read(path: String, maxBytes: Long): ByteArray? = op { d ->
        val found = entryAt(d, rel(path), path.substringAfterLast('/')) ?: return@op null
        if (found.isDirectory) throw DavException(DavProblem.CONFLICT, 0, "a folder, not a file")
        if (found.size > maxBytes) throw DavException(DavProblem.TOO_LARGE, 0, "the file is larger than $maxBytes bytes")
        openRead(d, path).use { f -> SizedInput(f, found.size).use { it.readBytes() } }
    }

    override fun <T> readStream(path: String, read: (InputStream) -> T): T? = op { d ->
        val found = entryAt(d, rel(path), path.substringAfterLast('/')) ?: return@op null
        if (found.isDirectory) throw DavException(DavProblem.CONFLICT, 0, "a folder, not a file")
        openRead(d, path).use { f -> SizedInput(f, found.size).use { read(it) } }
    }

    private fun openWrite(d: DiskShare, path: String) = d.openFile(
        rel(path), EnumSet.of(AccessMask.GENERIC_WRITE), EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
        EnumSet.noneOf(SMB2ShareAccess::class.java), SMB2CreateDisposition.FILE_OVERWRITE_IF, null
    )

    override fun write(path: String, bytes: ByteArray) = op { d -> openWrite(d, path).use { f -> f.outputStream.use { it.write(bytes) } } }

    override fun writeStream(path: String, size: Long, open: () -> InputStream) = op { d ->
        openWrite(d, path).use { f -> f.outputStream.use { out -> open().use { it.copyTo(out) } } }
        val written = d.getFileInformation(rel(path)).standardInformation.endOfFile
        if (written != size) throw DavException(DavProblem.BAD_RESPONSE, 0, "the server stored $written of $size bytes")
    }

    override fun mkdir(path: String) = op { d -> d.mkdir(rel(path)) }

    override fun rename(from: String, to: String, replace: Boolean): Boolean = op { d ->
        val exists = entryAt(d, rel(to), "") != null
        if (exists && !replace) return@op false
        d.open(rel(from), EnumSet.of(AccessMask.DELETE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null).use { it.rename(rel(to), replace) }
        true
    }

    override fun delete(path: String) = op { d ->
        val r = rel(path)
        val found = entryAt(d, r, "") ?: return@op
        if (found.isDirectory) d.rmdir(r, false) else d.rm(r)
    }

    companion object {
        private const val IDLE_MS = 20_000L
        private const val MAX_ENTRIES = 20_000

        private val TIMER = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "smb-idle").apply { isDaemon = true } }
    }
}
