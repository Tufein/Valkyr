package com.tufein.valkyr.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SftpKeyTest {
    private val body = "b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZWQyNTUxOQAAACD".repeat(3)
    private val multiline = "-----BEGIN OPENSSH PRIVATE KEY-----\n" + body.chunked(64).joinToString("\n") + "\n-----END OPENSSH PRIVATE KEY-----\n"

    @Test fun `a private key is recognised and a password is not`() {
        assertTrue(SftpKey.isKey(multiline))
        assertTrue(SftpKey.isKey("  \n" + multiline))
        assertTrue(SftpKey.isKey("-----BEGIN RSA PRIVATE KEY-----\nabc\n-----END RSA PRIVATE KEY-----"))
        assertFalse(SftpKey.isKey("hunter2"))
        assertFalse(SftpKey.isKey(""))
        assertFalse(SftpKey.isKey("-----BEGIN CERTIFICATE-----\nabc\n-----END CERTIFICATE-----"))
    }

    @Test fun `a well formed key keeps its lines and gets a closing line break`() {
        val out = String(SftpKey.normalize(multiline)!!)
        assertEquals(multiline, out)
        assertEquals(multiline, String(SftpKey.normalize(multiline.replace("\n", "\r\n"))!!))
    }

    @Test fun `a key flattened onto one line is put back together`() {
        val flat = "-----BEGIN OPENSSH PRIVATE KEY----- " + body.chunked(64).joinToString(" ") + " -----END OPENSSH PRIVATE KEY-----"
        val out = String(SftpKey.normalize(flat)!!)
        assertEquals(multiline, out)
    }

    @Test fun `old pem headers stay on their own lines`() {
        val flat = "-----BEGIN RSA PRIVATE KEY----- Proc-Type: 4,ENCRYPTED DEK-Info: AES-128-CBC,0123456789ABCDEF AAAA BBBB -----END RSA PRIVATE KEY-----"
        val out = String(SftpKey.normalize(flat)!!)
        assertTrue(out.contains("Proc-Type: 4,ENCRYPTED\n"))
        assertTrue(out.contains("DEK-Info: AES-128-CBC,0123456789ABCDEF\n\nAAAABBBB\n"))
        assertTrue(SftpKey.looksEncrypted(out))
    }

    @Test fun `text that is no key gives nothing`() {
        assertNull(SftpKey.normalize("hello"))
        assertNull(SftpKey.normalize("-----BEGIN OPENSSH PRIVATE KEY-----\nabc"))
        assertNull(SftpKey.normalize("note\n" + multiline))
        assertNull(SftpKey.normalize("-----BEGIN OPENSSH PRIVATE KEY----------END OPENSSH PRIVATE KEY-----"))
        assertNotNull(SftpKey.normalize(multiline))
        assertFalse(SftpKey.looksEncrypted(multiline))
    }

    @Test fun `a passphrase is saved after the key and split off again`() {
        val saved = SftpKey.withPassphrase(multiline, "pw 123")
        assertTrue(SftpKey.isKey(saved))
        val (key, pass) = SftpKey.split(saved)
        assertEquals(multiline, key)
        assertEquals("pw 123", pass)
        assertEquals(multiline to null, SftpKey.split(multiline))
        // A line break in a passphrase cannot break the format.
        assertEquals("ab", SftpKey.split(SftpKey.withPassphrase(multiline, "a\nb")).second)
    }
}
