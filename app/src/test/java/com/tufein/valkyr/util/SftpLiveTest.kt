package com.tufein.valkyr.util

import com.tufein.valkyr.data.service.SftpFs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs against a real SFTP server when VALKYR_SFTP_URL (sftp://host:port/path), VALKYR_SFTP_USER and VALKYR_SFTP_PASS are
 * set (the folder must exist); skipped everywhere else, so CI never needs a server.
 */
class SftpLiveTest {
    private val url = System.getenv("VALKYR_SFTP_URL")
    private val user = System.getenv("VALKYR_SFTP_USER").orEmpty()
    private val pass = System.getenv("VALKYR_SFTP_PASS").orEmpty()

    private fun target() = SftpTarget.parse(url)!!

    @Test fun `a real server is pinned, used and refused with another key`() {
        assumeTrue(url != null)
        val t = target()
        val learning = SftpFs(t.host, t.port, user, pass, pinned = "", learn = true)
        val store = FsDavStore(learning, t.baseUrl)
        val connection = CloudBackupEngine.connectFs(store, t.baseUrl, "ValkyrLiveTest")
        val key = learning.learnedFingerprint
        assertNotNull(key)
        // Unpinned and not learning: refused.
        try { FsDavStore(SftpFs(t.host, t.port, user, pass, "", false), t.baseUrl).exists(t.baseUrl); fail() } catch (e: DavException) { assertEquals(DavProblem.TLS, e.problem) }
        // A wrong key: refused. A wrong password: AUTH.
        try { FsDavStore(SftpFs(t.host, t.port, user, pass, "00".repeat(32), false), t.baseUrl).exists(t.baseUrl); fail() } catch (e: DavException) { assertEquals(DavProblem.TLS, e.problem) }
        try { FsDavStore(SftpFs(t.host, t.port, user, pass + "x", key!!, false), t.baseUrl).exists(t.baseUrl); fail() } catch (e: DavException) { assertEquals(DavProblem.AUTH, e.problem) }

        // The pinned key works for everything the app does.
        val pinned = FsDavStore(SftpFs(t.host, t.port, user, pass, key!!, false), t.baseUrl)
        val file = WebDavPaths.child(connection.rootUrl, "hello world.txt")
        pinned.put(file, "héllo".toByteArray(), "text/plain")
        assertEquals("héllo", pinned.get(file, 100)!!.bytes.toString(Charsets.UTF_8))
        assertTrue(pinned.list(connection.rootUrl).any { it.name == "hello world.txt" && it.size == 6L })
        assertTrue(pinned.moveNoReplace(file, WebDavPaths.child(connection.rootUrl, "moved.txt")))
        pinned.putStream(file, 4, { byteArrayOf(1, 2, 3, 4).inputStream() })
        assertEquals(4, pinned.getStream(file) { it.readBytes().size })
        val local = FakeLocal(SyncLibrary(favourites = mapOf("snes|Zelda.sfc" to 1L)))
        val engine = DeviceSyncEngine(pinned, t.baseUrl, connection.rootUrl, local)
        assertTrue(kotlinx.coroutines.runBlocking { engine.sync(DeviceSyncEngine.Device("id", "Live")) } is DeviceSyncEngine.Outcome.Synced)
        pinned.delete(connection.rootUrl)
        assertTrue(!pinned.exists(connection.rootUrl))
        (pinned.fs as SftpFs).close()
    }

    /** 10.9: with VALKYR_SFTP_KEY (the path of a private key the server accepts for the user) the key logs in, a damaged one is refused. */
    @Test fun `a private key logs in`() {
        val keyPath = System.getenv("VALKYR_SFTP_KEY")
        assumeTrue(url != null && keyPath != null)
        val key = java.io.File(keyPath!!).readText()
        val t = target()
        val learning = SftpFs(t.host, t.port, user, key, pinned = "", learn = true)
        val store = FsDavStore(learning, t.baseUrl)
        assertTrue(store.exists(t.baseUrl))
        val fingerprint = learning.learnedFingerprint!!
        // Pasted onto one line it still works.
        val flat = key.trim().replace("\n", " ")
        assertTrue(FsDavStore(SftpFs(t.host, t.port, user, flat, fingerprint, false), t.baseUrl).exists(t.baseUrl))
        // A key the server does not know, and a broken one.
        val other = System.getenv("VALKYR_SFTP_OTHER_KEY")
        if (other != null) {
            try { FsDavStore(SftpFs(t.host, t.port, user, java.io.File(other).readText(), fingerprint, false), t.baseUrl).exists(t.baseUrl); fail() } catch (e: DavException) { assertEquals(DavProblem.AUTH, e.problem) }
        }
        try {
            FsDavStore(SftpFs(t.host, t.port, user, "-----BEGIN OPENSSH PRIVATE KEY-----\nAAAA\n-----END OPENSSH PRIVATE KEY-----", fingerprint, false), t.baseUrl).exists(t.baseUrl); fail()
        } catch (e: DavException) { assertEquals(DavProblem.AUTH, e.problem); assertEquals(SftpFs.KEY_DETAIL, e.detail) }
        (store.fs as SftpFs).close()
    }

    /** 11.0: with VALKYR_SFTP_ENC_KEY and VALKYR_SFTP_ENC_PASS a key with a passphrase logs in; a wrong or missing passphrase is refused. */
    @Test fun `a key with a passphrase logs in`() {
        val keyPath = System.getenv("VALKYR_SFTP_ENC_KEY")
        val phrase = System.getenv("VALKYR_SFTP_ENC_PASS")
        assumeTrue(url != null && keyPath != null && phrase != null)
        val key = String(SftpKey.normalize(java.io.File(keyPath!!).readText())!!)
        assertTrue(SftpKey.isEncrypted(key.toByteArray()))
        assertTrue(SftpKey.unlocks(key.toByteArray(), phrase!!))
        assertTrue(!SftpKey.unlocks(key.toByteArray(), phrase + "x"))
        val t = target()
        val learning = SftpFs(t.host, t.port, user, SftpKey.withPassphrase(key, phrase), pinned = "", learn = true)
        val store = FsDavStore(learning, t.baseUrl)
        assertTrue(store.exists(t.baseUrl))
        val fingerprint = learning.learnedFingerprint!!
        (store.fs as SftpFs).close()
        for (saved in listOf(key, SftpKey.withPassphrase(key, phrase + "x"))) {
            try { FsDavStore(SftpFs(t.host, t.port, user, saved, fingerprint, false), t.baseUrl).exists(t.baseUrl); fail() } catch (e: DavException) { assertEquals(DavProblem.AUTH, e.problem); assertEquals(SftpFs.KEY_DETAIL, e.detail) }
        }
    }
}
