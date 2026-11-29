package com.tufein.valkyr.util

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 10.3: the library sync with two clouds: one engine per cloud, one base per cloud, one library on the device. */
class DeviceSyncTwoCloudsTest {
    private val serverA = "https://a.example/dav/"
    private val rootA = "https://a.example/dav/Dogmatix/"
    private val serverB = "https://b.example/dav/"
    private val rootB = "https://b.example/dav/Dogmatix/"
    private var now = 1_800_000_000_000L

    private val chrono = DeviceSyncMerge.itemKey("snes", "Chrono Trigger (USA).sfc")
    private val zelda = DeviceSyncMerge.itemKey("snes", "Zelda (USA).sfc")
    private val thor = DeviceSyncEngine.Device("id-thor", "Thor")
    private val odin = DeviceSyncEngine.Device("id-odin", "Odin")

    /** One handheld: a single library, and a separate base for each cloud. */
    private class Handheld(var library: SyncLibrary = SyncLibrary.EMPTY) {
        var baseA: DeviceSyncJson.Base? = null
        var baseB: DeviceSyncJson.Base? = null
        private fun view(get: () -> DeviceSyncJson.Base?, set: (DeviceSyncJson.Base) -> Unit) = object : DeviceSyncEngine.Local {
            override suspend fun snapshot() = library
            override suspend fun apply(diff: DeviceSyncMerge.Diff) { library = DeviceSyncMerge.applyTo(library, diff) }
            override suspend fun readBase() = get()
            override suspend fun writeBase(base: DeviceSyncJson.Base) = set(base)
        }
        val a = view({ baseA }) { baseA = it }
        val b = view({ baseB }) { baseB = it }
    }

    private fun favs(vararg keys: String) = SyncLibrary(favourites = keys.associateWith { 100L })

    private suspend fun syncBoth(h: Handheld, device: DeviceSyncEngine.Device, a: DavStore, b: DavStore) {
        DeviceSyncEngine(a, serverA, rootA, h.a) { now++ }.sync(device)
        DeviceSyncEngine(b, serverB, rootB, h.b) { now++ }.sync(device)
    }

    private fun remote(store: FakeDavStore, root: String): Set<String> =
        (DeviceSyncJson.read(store.text(root + "sync/library.json")!!) as DeviceSyncJson.Parsed.Ok).document.library.favourites.keys

    @Test fun `a new second cloud starts as a union and takes nothing away`() = runBlocking {
        val a = FakeDavStore("/dav"); val b = FakeDavStore("/dav")
        val h = Handheld(favs(chrono, zelda))
        syncBoth(h, thor, a, b)
        assertEquals(setOf(chrono, zelda), remote(a, rootA))
        assertEquals(setOf(chrono, zelda), remote(b, rootB))
        assertEquals(setOf(chrono, zelda), h.library.favourites.keys)
        assertTrue(h.baseA!!.remoteUrl != h.baseB!!.remoteUrl)
    }

    @Test fun `a removal reaches both clouds and another handheld that only knows one of them`() = runBlocking {
        val a = FakeDavStore("/dav"); val b = FakeDavStore("/dav")
        val thorHand = Handheld(favs(chrono, zelda))
        syncBoth(thorHand, thor, a, b)
        val odinHand = Handheld()
        DeviceSyncEngine(b, serverB, rootB, odinHand.b) { now++ }.sync(odin) // Odin only uses the second cloud
        assertEquals(setOf(chrono, zelda), odinHand.library.favourites.keys)

        thorHand.library = favs(zelda)                                        // Thor un-stars Chrono
        syncBoth(thorHand, thor, a, b)
        assertEquals(setOf(zelda), remote(a, rootA))
        assertEquals(setOf(zelda), remote(b, rootB))

        DeviceSyncEngine(b, serverB, rootB, odinHand.b) { now++ }.sync(odin)
        assertEquals(setOf(zelda), odinHand.library.favourites.keys)
    }

    @Test fun `a wiped second cloud is a fresh start, not a removal here`() = runBlocking {
        val a = FakeDavStore("/dav"); val b = FakeDavStore("/dav")
        val h = Handheld(favs(chrono, zelda))
        syncBoth(h, thor, a, b)
        b.delete(rootB + "sync/library.json")
        syncBoth(h, thor, a, b)
        assertEquals(setOf(chrono, zelda), h.library.favourites.keys)
        assertEquals(setOf(chrono, zelda), remote(b, rootB))
    }

    @Test fun `a cloud that is behind catches up from the other one`() = runBlocking {
        val a = FakeDavStore("/dav"); val b = FakeDavStore("/dav")
        val h = Handheld(favs(chrono))
        syncBoth(h, thor, a, b)
        val other = Handheld()
        DeviceSyncEngine(a, serverA, rootA, other.a) { now++ }.sync(odin)    // Odin adds Zelda on cloud A only
        other.library = favs(chrono, zelda)
        DeviceSyncEngine(a, serverA, rootA, other.a) { now++ }.sync(odin)
        syncBoth(h, thor, a, b)
        assertEquals(setOf(chrono, zelda), h.library.favourites.keys)
        assertEquals(setOf(chrono, zelda), remote(b, rootB))
    }

    @Test fun `the setting key is typed for backups`() {
        assertEquals("b", SettingSchema.types["mirror_sync_library"])
    }
}
