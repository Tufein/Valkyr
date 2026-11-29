package com.tufein.valkyr.util

import com.tufein.valkyr.data.service.SmbFs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs against a real SMB share when VALKYR_SMB_URL (smb://host:port/share/folder), VALKYR_SMB_USER and VALKYR_SMB_PASS are
 * set (the folder must exist); skipped everywhere else, so CI never needs a server.
 */
class SmbLiveTest {
    private val url = System.getenv("VALKYR_SMB_URL")
    private val user = System.getenv("VALKYR_SMB_USER").orEmpty()
    private val pass = System.getenv("VALKYR_SMB_PASS").orEmpty()

    @Test fun `a real share is used for everything the app does and refuses a wrong password`() {
        assumeTrue(url != null)
        val t = SmbTarget.parse(url)!!
        val fs = SmbFs(t.host, t.port, t.share, user, pass)
        val store = FsDavStore(fs, t.baseUrl)
        val connection = CloudBackupEngine.connectFs(store, t.baseUrl, "ValkyrLiveTest")
        val file = WebDavPaths.child(connection.rootUrl, "hello world.txt")
        store.put(file, "héllo".toByteArray(), "text/plain")
        assertEquals("héllo", store.get(file, 100)!!.bytes.toString(Charsets.UTF_8))
        assertTrue(store.list(connection.rootUrl).any { it.name == "hello world.txt" && it.size == 6L })
        try { store.moveNoReplace(file, file); fail() } catch (e: DavException) { assertEquals(DavProblem.PRECONDITION, e.problem) }
        assertTrue(store.moveNoReplace(file, WebDavPaths.child(connection.rootUrl, "moved.txt")))
        store.putStream(file, 4, { byteArrayOf(1, 2, 3, 4).inputStream() })
        assertEquals(4, store.getStream(file) { it.readBytes().size })
        val local = FakeLocal(SyncLibrary(favourites = mapOf("snes|Zelda.sfc" to 1L)))
        val engine = DeviceSyncEngine(store, t.baseUrl, connection.rootUrl, local)
        assertTrue(kotlinx.coroutines.runBlocking { engine.sync(DeviceSyncEngine.Device("id", "Live")) } is DeviceSyncEngine.Outcome.Synced)
        store.delete(connection.rootUrl)
        assertTrue(!store.exists(connection.rootUrl))
        fs.close()

        try { FsDavStore(SmbFs(t.host, t.port, t.share, user, pass + "x"), t.baseUrl).exists(t.baseUrl); fail() } catch (e: DavException) { assertEquals(DavProblem.AUTH, e.problem) }
        try { FsDavStore(SmbFs(t.host, t.port, "nosuchshare", user, pass), t.baseUrl).exists(t.baseUrl); fail() } catch (e: DavException) { assertEquals(DavProblem.NOT_FOUND, e.problem) }
    }

    /** 10.9: with VALKYR_SMB_GUEST_URL (a share that lets guests in) an empty user name and "guest" connect without a password. */
    @Test fun `a share that allows guests is reached without an account`() {
        val guestUrl = System.getenv("VALKYR_SMB_GUEST_URL")
        assumeTrue(guestUrl != null)
        val t = SmbTarget.parse(guestUrl)!!
        for (name in listOf("", "guest", "Guest")) {
            val fs = SmbFs(t.host, t.port, t.share, name, "")
            val store = FsDavStore(fs, t.baseUrl)
            assertTrue("user '$name'", store.exists(t.baseUrl))
            fs.close()
        }
    }
}
