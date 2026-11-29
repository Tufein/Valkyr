package com.tufein.valkyr.util

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FsDavStoreTest {
    private val base = "sftp://nas.local/home/stefan/"
    private fun store(fs: InMemoryFs = InMemoryFs().also { it.mkdir("/home"); it.mkdir("/home/stefan") }) = FsDavStore(fs, base) to fs

    @Test fun `the address of an sftp server keeps its scheme, port and encoded path`() {
        val t = SftpTarget.parse("SFTP://NAS.local:2222/home/my docs/")!!
        assertEquals("nas.local", t.host); assertEquals(2222, t.port)
        assertEquals("sftp://nas.local:2222/home/my%20docs/", t.baseUrl)
        assertEquals(t.baseUrl, SftpTarget.parse("sftp://nas.local:2222/home/my%20docs")!!.baseUrl)
        assertEquals(22, SftpTarget.parse("sftp://nas.local")!!.port)
        assertEquals("sftp://nas.local/", SftpTarget.parse("sftp://nas.local")!!.baseUrl)
        assertEquals(t.baseUrl, WebDavPaths.normalizeServer("sftp://nas.local:2222/home/my docs"))
        assertFalse(WebDavPaths.isCleartextRisk("sftp://203.0.113.9/data"))
    }

    @Test fun `bad sftp addresses are refused`() {
        listOf("sftp://", "sftp://user@host/x", "sftp://:22/x", "sftp://host:99999/x", "sftp://host/../etc", "ftp://host/x", "https://host/").forEach {
            assertNull(it, SftpTarget.parse(it))
        }
    }

    @Test fun `put writes through a temporary file and leaves none behind`() {
        val (s, fs) = store()
        val url = base + "Valkyr/sync/library.json"
        s.ensureCollection(WebDavPaths.folderUrl(base, "Valkyr/sync")!!, base)
        assertNull(s.put(url, "{}".toByteArray(), "application/json"))
        assertEquals("{}", fs.text("/home/stefan/Valkyr/sync/library.json"))
        assertTrue(fs.names().none { it.endsWith(FsDavStore.TEMP_SUFFIX) })
        assertTrue(fs.calls.any { it.startsWith("rename") && it.contains(FsDavStore.TEMP_SUFFIX) })
        assertEquals("{}", s.get(url, 100)!!.bytes.toString(Charsets.UTF_8))
        assertNull(s.get(url, 100)!!.etag)
    }

    @Test fun `if-none-match refuses an existing file and a condition on an etag is never taken as met`() {
        val (s, _) = store()
        val url = base + "a.txt"
        s.put(url, "1".toByteArray(), "text/plain", ifNoneMatch = true)
        try { s.put(url, "2".toByteArray(), "text/plain", ifNoneMatch = true); fail() } catch (e: DavException) { assertEquals(DavProblem.PRECONDITION, e.problem) }
        try { s.put(url, "2".toByteArray(), "text/plain", ifMatch = "\"x\""); fail() } catch (e: DavException) { assertEquals(DavProblem.PRECONDITION, e.problem) }
        assertEquals("1", s.get(url, 10)!!.bytes.toString(Charsets.UTF_8))
    }

    @Test fun `folders are made from the root down and a file in the way is a conflict`() {
        val (s, fs) = store()
        val deep = WebDavPaths.folderUrl(base, "Valkyr/backups")!!
        assertTrue(s.ensureCollection(deep, base))
        assertFalse(s.ensureCollection(deep, base))
        assertTrue("/home/stefan/Valkyr/backups" in fs.names())
        fs.write("/home/stefan/blocked", byteArrayOf(1))
        try { s.ensureCollection(WebDavPaths.folderUrl(base, "blocked/x")!!, base); fail() } catch (e: DavException) { assertEquals(DavProblem.CONFLICT, e.problem) }
    }

    @Test fun `listing gives encoded hrefs, sizes and folders, and hides temporary files`() {
        val (s, fs) = store()
        s.put(base + "my game.zip", ByteArray(5), "application/zip")
        fs.write("/home/stefan/x" + FsDavStore.TEMP_SUFFIX, ByteArray(1))
        fs.mkdir("/home/stefan/sub")
        val entries = s.list(base).associateBy { it.name }
        assertEquals(setOf("my game.zip", "sub"), entries.keys)
        assertEquals(5L, entries.getValue("my game.zip").size)
        assertEquals("sftp://nas.local/home/stefan/my%20game.zip", entries.getValue("my game.zip").href)
        assertTrue(entries.getValue("sub").isCollection)
        assertEquals(WebDavPaths.pathKey(base + "my game.zip"), entries.getValue("my game.zip").path)
    }

    @Test fun `propfind of a missing file is not found and depth one lists a folder`() {
        val (s, _) = store()
        try { s.propfind(base + "nope", 0); fail() } catch (e: DavException) { assertEquals(DavProblem.NOT_FOUND, e.problem) }
        s.put(base + "a", ByteArray(1), "x")
        assertEquals(2, s.propfind(base, 1).size)
        assertEquals(1, s.propfind(base, 0).size)
    }

    @Test fun `moves replace or refuse, deletes go through a folder tree, a missing file is done`() {
        val (s, fs) = store()
        s.put(base + "a.part", "new".toByteArray(), "x"); s.put(base + "a", "old".toByteArray(), "x")
        assertTrue(s.move(base + "a.part", base + "a"))
        assertEquals("new", fs.text("/home/stefan/a"))
        s.put(base + "b", "b".toByteArray(), "x")
        try { s.moveNoReplace(base + "b", base + "a"); fail() } catch (e: DavException) { assertEquals(DavProblem.PRECONDITION, e.problem) }
        assertTrue(s.moveNoReplace(base + "b", base + "c"))
        s.ensureCollection(base + "d/e/", base); s.put(base + "d/e/f", "f".toByteArray(), "x")
        s.delete(base + "d/")
        assertFalse(s.exists(base + "d/"))
        s.delete(base + "never-there")
    }

    @Test fun `streams are written through a temporary file and read back`() {
        val (s, fs) = store()
        s.putStream(base + "big.bin", 3, { byteArrayOf(1, 2, 3).inputStream() })
        assertEquals(3, s.getStream(base + "big.bin") { it.readBytes().size })
        try { s.putStream(base + "big.bin", 3, { byteArrayOf(9).inputStream() }, ifNoneMatch = true); fail() } catch (e: DavException) { assertEquals(DavProblem.PRECONDITION, e.problem) }
        assertTrue(fs.names().none { it.endsWith(FsDavStore.TEMP_SUFFIX) })
    }

    @Test fun `the connection test creates the folder and cleans up its probe`() {
        val (s, fs) = store()
        val c = CloudBackupEngine.connectFs(s, base, "Valkyr")
        assertEquals("sftp://nas.local/home/stefan/Valkyr/", c.rootUrl)
        assertTrue(c.createdFolder)
        assertTrue("/home/stefan/Valkyr" in fs.names())
        assertTrue(fs.names().none { it.contains("probe", ignoreCase = true) || it.endsWith(FsDavStore.TEMP_SUFFIX) })
    }

    @Test fun `a backup upload and the device sync work on a file share`() = runBlocking {
        val (s, fs) = store()
        val c = CloudBackupEngine.connectFs(s, base, "Valkyr")
        val up = CloudBackupEngine.upload(s, base, c.rootUrl, "sealed".toByteArray(), "Thor", 3, java.time.Instant.parse("2026-11-29T10:00:00Z"), "id-thor")
        assertTrue(up.name.isNotEmpty())
        assertTrue(fs.names().any { it.startsWith("/home/stefan/Valkyr/backups/") && !it.endsWith(".part") })
        val local = FakeLocal(SyncLibrary(favourites = mapOf("snes|Zelda.sfc" to 1L)))
        val engine = DeviceSyncEngine(s, base, c.rootUrl, local)
        assertEquals(DeviceSyncEngine.Outcome.Synced(0, 0, true), engine.sync(DeviceSyncEngine.Device("id-thor", "Thor")))
        val other = FakeLocal()
        assertEquals(DeviceSyncEngine.Outcome.Synced(1, 0, false), DeviceSyncEngine(s, base, c.rootUrl, other).sync(DeviceSyncEngine.Device("id-odin", "Odin")))
        assertEquals(setOf("snes|Zelda.sfc"), other.library.favourites.keys)
    }
}
