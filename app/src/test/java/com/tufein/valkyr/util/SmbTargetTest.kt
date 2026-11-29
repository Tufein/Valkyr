package com.tufein.valkyr.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SmbTargetTest {
    @Test fun `the address of a share keeps its scheme, port, share and encoded folders`() {
        val t = SmbTarget.parse("SMB://NAS.local:4450/Games Share/retro roms")!!
        assertEquals("nas.local", t.host); assertEquals(4450, t.port); assertEquals("Games Share", t.share)
        assertEquals("smb://nas.local:4450/Games%20Share/retro%20roms/", t.baseUrl)
        assertEquals(t.baseUrl, SmbTarget.parse("smb://nas.local:4450/Games%20Share/retro%20roms/")!!.baseUrl)
        assertEquals(445, SmbTarget.parse("smb://nas/share")!!.port)
        assertEquals("smb://nas/share/", WebDavPaths.normalizeServer("smb://nas/share"))
        assertFalse(WebDavPaths.isCleartextRisk("smb://203.0.113.9/share"))
    }

    @Test fun `an address without a share or with tricks is refused`() {
        listOf("smb://", "smb://nas", "smb://nas/", "smb://user@nas/share", "smb://:445/share", "smb://nas:0/share", "smb://nas/share/../x", "smb://nas/a\\b", "sftp://nas/share", "https://nas/share").forEach {
            assertNull(it, SmbTarget.parse(it))
        }
    }
}
