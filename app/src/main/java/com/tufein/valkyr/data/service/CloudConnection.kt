package com.tufein.valkyr.data.service

import android.util.Log
import com.tufein.valkyr.data.local.CloudConfig
import com.tufein.valkyr.data.local.CloudSettings
import com.tufein.valkyr.util.CloudBackupEngine
import com.tufein.valkyr.util.CloudErrors
import com.tufein.valkyr.util.CloudNotConfiguredException
import com.tufein.valkyr.util.DavException
import com.tufein.valkyr.util.DavProblem
import com.tufein.valkyr.util.DavStore
import com.tufein.valkyr.util.CertTrust
import com.tufein.valkyr.util.FsDavStore
import com.tufein.valkyr.util.S3Target
import com.tufein.valkyr.util.SftpTarget
import com.tufein.valkyr.util.SmbTarget
import com.tufein.valkyr.util.WebDavPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The WebDAV connection the cloud backup and device sync share: the connection test (find the
 * working address, prepare the folder, prove it can be written) and a ready [Session] for the
 * saved settings. Settings that passed a test are used directly; untested or changed ones are
 * tested first, so a background run never writes to a half-typed address. Nothing here logs the
 * user name or password.
 */
@Singleton
class CloudConnection @Inject constructor(
    private val settings: CloudSettings
) {
    /** A client for the saved login, the server address that answers and the app's folder there. */
    class Session(
        val store: DavStore, val serverUrl: String, val rootUrl: String,
        /** 10.4: the SFTP host key (SHA-256, hex) seen while testing with none pinned; the caller saves it. */
        val learnedFingerprint: String? = null
    )

    /**
     * Tests [config]: tries the addresses it may mean, creates the folder (with `backups` and
     * `sync`) when missing and writes a test file. When another address worked (Nextcloud's
     * `/remote.php/dav/files/<user>/`, a redirect) it is saved as the server address. The result
     * is recorded either way; throws what went wrong.
     */
    suspend fun test(config: CloudConfig? = null): CloudBackupEngine.Connection = withContext(Dispatchers.IO) {
        val tested = config ?: settings.config.first()
        if (!tested.isConfigured) throw CloudNotConfiguredException()
        val now = System.currentTimeMillis()
        try {
            val (connection, learned) = connectWith(tested, learn = tested.trustFingerprint.isEmpty())
            var saved = tested
            // 10.4: the first successful test of an SFTP server pins its host key; later connections must match it.
            if (learned != null && tested.trustFingerprint.isEmpty()) {
                settings.setTrustFingerprint(learned)
                saved = saved.copy(trustFingerprint = CertTrust.normalize(learned))
            }
            if (connection.serverUrl != WebDavPaths.normalizeServer(tested.server)) {
                settings.setServer(connection.serverUrl)
                saved = saved.copy(server = connection.serverUrl)
            }
            settings.recordTest(now, null, keyOf(saved))
            Log.i(TAG, "Connection test passed")
            connection
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            settings.recordTest(now, CloudErrors.encode(e), keyOf(tested))
            Log.w(TAG, "Connection test failed: ${problemOf(e)}")
            throw e
        }
    }

    /**
     * 9.5: a tested session for any login, used for the second cloud. Unlike [test] it records
     * nothing about the main cloud and saves nothing.
     */
    suspend fun connect(config: CloudConfig, learn: Boolean = false): Session = withContext(Dispatchers.IO) {
        if (!config.isConfigured) throw CloudNotConfiguredException()
        val store = clientFor(config, learn)
        val connection = connectStore(store, config)
        Session(store, connection.serverUrl, connection.rootUrl, learnedKey(store))
    }

    private fun connectWith(config: CloudConfig, learn: Boolean): Pair<CloudBackupEngine.Connection, String?> {
        val store = clientFor(config, learn)
        val connection = connectStore(store, config)
        return connection to learnedKey(store)
    }

    private fun connectStore(store: DavStore, config: CloudConfig): CloudBackupEngine.Connection {
        S3Target.parse(config.server)?.let { return CloudBackupEngine.connectS3(store, it, config.folder) }
        SftpTarget.parse(config.server)?.let { return CloudBackupEngine.connectFs(store, it.baseUrl, config.folder) }
        SmbTarget.parse(config.server)?.let { return CloudBackupEngine.connectFs(store, it.baseUrl, config.folder) }
        return CloudBackupEngine.connect(store, config.server, config.user, config.folder)
    }

    private fun learnedKey(store: DavStore): String? = ((store as? FsDavStore)?.fs as? SftpFs)?.learnedFingerprint

    /**
     * The store for [config]: an S3 bucket when the address is `s3://…` (access key = user, secret key = password), an
     * SFTP server when it is `sftp://…` (host key pinned by the trust fingerprint; [learn] lets a test see the key), an SMB share when it is `smb://host/share` (NTLM login), otherwise WebDAV.
     */
    private fun clientFor(config: CloudConfig, learn: Boolean = false): DavStore {
        S3Target.parse(config.server)?.let { return S3Client(it, config.user.trim(), config.password) }
        SftpTarget.parse(config.server)?.let {
            val pinned = if (CertTrust.isValid(config.trustFingerprint)) CertTrust.normalize(config.trustFingerprint) else ""
            return FsDavStore(SftpFs(it.host, it.port, config.user.trim(), config.password, pinned, learn && pinned.isEmpty()), it.baseUrl)
        }
        SmbTarget.parse(config.server)?.let { return FsDavStore(SmbFs(it.host, it.port, it.share, config.user.trim(), config.password), it.baseUrl) }
        val host = CertTrust.hostOf(WebDavPaths.normalizeServer(config.server) ?: config.server)
        return WebDavClient(config.user, config.password, config.trustFingerprint, host)
    }

    /** A session for the saved settings; runs [test] first when they were not tested as they are now. */
    suspend fun open(): Session = withContext(Dispatchers.IO) {
        val config = settings.config.first()
        if (!config.isConfigured) throw CloudNotConfiguredException()
        val records = settings.records.first()
        val tested = records.lastTestAt > 0 && records.lastTestError.isEmpty() && records.lastTestKey == keyOf(config)
        if (tested) {
            val server = WebDavPaths.normalizeServer(config.server) ?: throw DavException(DavProblem.BAD_URL)
            val root = config.rootUrl ?: throw DavException(DavProblem.BAD_URL)
            Session(clientFor(config), server, root)
        } else {
            val connection = test(config)
            Session(clientFor(config), connection.serverUrl, connection.rootUrl)
        }
    }

    /**
     * A later call failed in a way that says the settings stopped working (password changed,
     * certificate replaced…): the test result is marked failed so the screen and the hub show it.
     */
    suspend fun noteFailure(error: Throwable) {
        if (!CloudMessages.isConnectionProblem(error)) return
        val config = settings.config.first()
        settings.recordTest(System.currentTimeMillis(), CloudErrors.encode(error), keyOf(config))
    }

    /**
     * Identifies the settings a test was made with, so a test of other settings is never taken
     * for this one. A truncated SHA-256: the password itself is never stored a second time.
     */
    fun keyOf(config: CloudConfig): String {
        val text = listOf(config.server.trim(), config.user.trim(), config.password, config.folder, config.trustFingerprint).joinToString("\u0000")
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun problemOf(e: Throwable): String = (e as? DavException)?.problem?.name ?: e.javaClass.simpleName

    private companion object {
        const val TAG = "CloudConnection"
    }
}
