package com.tufein.valkyr.data.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingListImportTest {
    @Test fun `a submitted list is handed over exactly once`() {
        val pending = PendingListImport()
        val request = ListImportRequest(listOf("Tetris", "Dr. Mario"), "nintendo_gameboy")
        assertNull(pending.consume())
        pending.submit(request)
        assertEquals(request, pending.consume())
        assertNull(pending.consume())
    }
}
