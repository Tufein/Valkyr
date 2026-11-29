package com.tufein.valkyr.data.service

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import com.tufein.valkyr.util.CertTrust
import com.tufein.valkyr.util.DavException
import com.tufein.valkyr.util.DavProblem
import com.tufein.valkyr.util.FsEntry
import com.tufein.valkyr.util.RemoteFs
import com.tufein.valkyr.util.SftpKey
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 10.4: SFTP as a [RemoteFs], with password or private-key login (10.9: a key text in the password slot, see [SftpKey]). The server's host key is pinned: [pinned] is the SHA-256 (hex) of the
 * key the user's first successful connection test saw; every later connection must present exactly that key. With
 * nothing pinned a key is only accepted while [learn] is on (the connection test), and is then offered through
 * [learnedFingerprint] to be saved; a background run never trusts an unknown key. One connection is kept for a
 * burst of calls and closed after [IDLE_MS] without one. Nothing here logs the user name, the password or a path.
 */
class SftpFs(
    private val host: String,
    private val port: Int,
    private val user: String,
    private val password: String,
    private val pinned: String,
    private val learn: Boolean
) : RemoteFs {

    /** The host key's SHA-256 (hex) seen while [learn] was on and nothing was pinned; null otherwise. */
    @Volatile var learnedFingerprint: String? = null
        private set

    private var session: Session? = null
    private var channel: ChannelSftp? = null
    private var idle: ScheduledFuture<*>? = null

    private inner class Pin : HostKeyRepository {
        override fun check(host: String?, key: ByteArray?): Int {
            if (key == null) return HostKeyRepository.NOT_INCLUDED
            val fingerprint = CertTrust.sha256Hex(key)
            return when {
                pinned.isNotEmpty() -> if (CertTrust.matches(pinned, fingerprint)) HostKeyRepository.OK else HostKeyRepository.CHANGED
                learn -> { learnedFingerprint = fingerprint; HostKeyRepository.OK }
                else -> HostKeyRepository.NOT_INCLUDED
            }
        }
        override fun add(hostkey: HostKey?, ui: UserInfo?) {}
        override fun remove(host: String?, type: String?) {}
        override fun remove(host: String?, type: String?, key: ByteArray?) {}
        override fun getKnownHostsRepositoryID(): String = "valkyr"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }

    /** Answers the password prompt, also when the server asks for it as "keyboard-interactive". */
    private class Login(private val password: String) : UserInfo, UIKeyboardInteractive {
        override fun getPassphrase(): String? = null
        override fun getPassword(): String = password
        override fun promptPassword(message: String?) = true
        override fun promptPassphrase(message: String?) = false
        override fun promptYesNo(message: String?) = false
        override fun showMessage(message: String?) {}
        override fun promptKeyboardInteractive(destination: String?, name: String?, instruction: String?, prompt: Array<out String>?, echo: BooleanArray?): Array<String> =
            Array(prompt?.size ?: 0) { password }
    }

    @Synchronized private fun connected(): ChannelSftp {
        channel?.takeIf { it.isConnected && session?.isConnected == true }?.let { return it }
        closeNow()
        try {
            val jsch = JSch()
            val (keyText, passphrase) = SftpKey.split(password)
            val key = if (SftpKey.isKey(keyText)) SftpKey.normalize(keyText) else null
            if (SftpKey.isKey(keyText)) {
                // A key that cannot be read, that needs a passphrase nobody saved, or whose passphrase is wrong.
                if (key == null || (SftpKey.isEncrypted(key) && (passphrase == null || !SftpKey.unlocks(key, passphrase)))) throw DavException(DavProblem.AUTH, 0, KEY_DETAIL)
                try { jsch.addIdentity("valkyr", key, null, passphrase?.toByteArray(Charsets.UTF_8)) } catch (e: JSchException) { throw DavException(DavProblem.AUTH, 0, KEY_DETAIL) }
                if (jsch.identityNames.isEmpty()) throw DavException(DavProblem.AUTH, 0, KEY_DETAIL)
            }
            val s = jsch.getSession(user, host, port)
            if (key == null) {
                s.setPassword(password)
                s.userInfo = Login(password)
            }
            s.setHostKeyRepository(Pin())
            s.setConfig("StrictHostKeyChecking", "yes")
            s.setConfig("PreferredAuthentications", if (key != null) "publickey" else "password,keyboard-interactive")
            s.timeout = READ_TIMEOUT_MS
            s.setServerAliveInterval(15_000)
            s.connect(CONNECT_TIMEOUT_MS)
            val c = s.openChannel("sftp") as ChannelSftp
            c.connect(CONNECT_TIMEOUT_MS)
            session = s
            channel = c
            return c
        } catch (e: JSchException) {
            closeNow()
            throw mapped(e)
        }
    }

    @Synchronized private fun closeNow() {
        idle?.cancel(false); idle = null
        runCatching { channel?.disconnect() }
        runCatching { session?.disconnect() }
        channel = null; session = null
    }

    @Synchronized override fun close() = closeNow()

    /** Runs [block] on the connection; a connection that went stale is opened again once. */
    @Synchronized private fun <T> op(block: (ChannelSftp) -> T): T {
        var again = true
        while (true) {
            val c = connected()
            try {
                return block(c).also { scheduleIdle() }
            } catch (e: DavException) {
                throw e
            } catch (e: SftpException) {
                if ((e.id == ChannelSftp.SSH_FX_NO_CONNECTION || e.id == ChannelSftp.SSH_FX_CONNECTION_LOST) && again) { again = false; closeNow(); continue }
                throw mapped(e)
            } catch (e: JSchException) {
                closeNow()
                if (again) { again = false; continue }
                throw mapped(e)
            } catch (e: IOException) {
                closeNow()
                if (again && e !is SocketTimeoutException) { again = false; continue }
                throw DavException(if (e is SocketTimeoutException) DavProblem.TIMEOUT else DavProblem.NETWORK, 0, e.javaClass.simpleName)
            }
        }
    }

    private fun scheduleIdle() {
        idle?.cancel(false)
        idle = TIMER.schedule({ close() }, IDLE_MS, TimeUnit.MILLISECONDS)
    }

    private fun mapped(e: SftpException): DavException {
        val text = e.message.orEmpty().lowercase()
        return when {
            e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE -> DavException(DavProblem.NOT_FOUND, 0, "not found")
            e.id == ChannelSftp.SSH_FX_PERMISSION_DENIED -> DavException(DavProblem.FORBIDDEN, 0, "permission denied")
            "space" in text || "quota" in text || "disk full" in text -> DavException(DavProblem.NO_SPACE, 0, "no space left")
            else -> DavException(DavProblem.SERVER, 0, "sftp error ${e.id}")
        }
    }

    private fun mapped(e: JSchException): DavException {
        val text = e.message.orEmpty()
        val cause = e.cause
        return when {
            text.startsWith("Auth") -> DavException(DavProblem.AUTH, 0, "login refused")
            text.contains("HostKey", ignoreCase = true) -> DavException(DavProblem.TLS, 0, HOST_KEY_DETAIL)
            cause is UnknownHostException || cause is ConnectException || cause is NoRouteToHostException -> DavException(DavProblem.NETWORK, 0, cause.javaClass.simpleName)
            cause is SocketTimeoutException || text.contains("timeout", ignoreCase = true) -> DavException(DavProblem.TIMEOUT, 0, "timeout")
            text.contains("Algorithm negotiation") -> DavException(DavProblem.SERVER, 0, "no common encryption")
            text.contains("Connection refused", ignoreCase = true) -> DavException(DavProblem.NETWORK, 0, "refused")
            else -> DavException(DavProblem.NETWORK, 0, cause?.javaClass?.simpleName ?: "connection failed")
        }
    }

    private fun entryOf(name: String, a: SftpATTRS) = FsEntry(name, a.isDir, a.size, a.mTime.toLong() * 1000L)

    override fun stat(path: String): FsEntry? = op { c ->
        try { entryOf(path.substringAfterLast('/'), c.stat(path)) } catch (e: SftpException) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else throw e }
    }

    override fun list(path: String): List<FsEntry> = op { c ->
        val out = ArrayList<FsEntry>()
        try {
            for (item in c.ls(path)) {
                val entry = item as ChannelSftp.LsEntry
                val name = entry.filename
                if (name == "." || name == "..") continue
                var attrs = entry.attrs
                // A link: what it points to decides whether it is a folder.
                if (attrs.isLink) runCatching { attrs = c.stat((if (path == "/") "" else path) + "/" + name) }
                out += entryOf(name, attrs)
                if (out.size >= MAX_ENTRIES) break
            }
        } catch (e: SftpException) { if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) throw e }
        out
    }

    override fun read(path: String, maxBytes: Long): ByteArray? = op { c ->
        val attrs = try { c.stat(path) } catch (e: SftpException) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return@op null else throw e }
        if (attrs.isDir) throw DavException(DavProblem.CONFLICT, 0, "a folder, not a file")
        if (attrs.size > maxBytes) throw DavException(DavProblem.TOO_LARGE, 0, "the file is larger than ${maxBytes} bytes")
        c.get(path).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > maxBytes) throw DavException(DavProblem.TOO_LARGE, 0, "the file is larger than ${maxBytes} bytes")
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    }

    override fun <T> readStream(path: String, read: (InputStream) -> T): T? = op { c ->
        try { c.stat(path) } catch (e: SftpException) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return@op null else throw e }
        c.get(path).use { read(it) }
    }

    override fun write(path: String, bytes: ByteArray) = op { c ->
        c.put(path, ChannelSftp.OVERWRITE).use { it.write(bytes) }
    }

    override fun writeStream(path: String, size: Long, open: () -> InputStream) = op { c ->
        c.put(path, ChannelSftp.OVERWRITE).use { out -> open().use { it.copyTo(out) } }
        val written = c.stat(path).size
        if (written != size) throw DavException(DavProblem.BAD_RESPONSE, 0, "the server stored $written of $size bytes")
    }

    override fun mkdir(path: String) = op { c -> c.mkdir(path) }

    override fun rename(from: String, to: String, replace: Boolean): Boolean = op { c ->
        val exists = try { c.stat(to); true } catch (e: SftpException) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) false else throw e }
        if (exists) {
            if (!replace) return@op false
            c.rm(to)
        }
        c.rename(from, to)
        true
    }

    override fun delete(path: String) = op { c ->
        val attrs = try { c.stat(path) } catch (e: SftpException) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return@op else throw e }
        if (attrs.isDir) c.rmdir(path) else c.rm(path)
    }

    companion object {
        /** What a [DavException] with problem TLS carries when the host key is not the pinned one (or none is pinned). */
        const val HOST_KEY_DETAIL = "host key"

        /** 10.9: the private key could not be used (passphrase missing or wrong, or a format this device cannot read). */
        const val KEY_DETAIL = "private key"

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val IDLE_MS = 20_000L
        private const val MAX_ENTRIES = 20_000

        private val TIMER = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sftp-idle").apply { isDaemon = true } }
    }
}
