package com.tufein.valkyr.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class SecretsCipherTest {

    private fun generateKey(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `round trip preserves ascii, unicode, and long values`() {
        val key = generateKey()
        val aad = "romm_token".toByteArray(Charsets.UTF_8)
        val samples = listOf(
            "rmm_0123456789abcdef",
            "p@ss word with spaces & symbols! 🚀 éàü",
            "-----BEGIN OPENSSH PRIVATE KEY-----\n" + "A".repeat(512) + "\n-----END OPENSSH PRIVATE KEY-----"
        )
        for (plain in samples) {
            val encrypted = AesGcmSecretCipher.encrypt(plain, key, aad)
            assertTrue(encrypted.startsWith(AesGcmSecretCipher.PREFIX))
            assertNotEquals(plain, encrypted)
            assertEquals(plain, AesGcmSecretCipher.decrypt(encrypted, key, aad))
        }
    }

    @Test
    fun `encrypt produces a fresh random iv on each call`() {
        val key = generateKey()
        val first = AesGcmSecretCipher.encrypt("same-secret", key)
        val second = AesGcmSecretCipher.encrypt("same-secret", key)
        assertNotEquals(first, second)
        assertEquals("same-secret", AesGcmSecretCipher.decrypt(first, key))
        assertEquals("same-secret", AesGcmSecretCipher.decrypt(second, key))
    }

    @Test
    fun `tampered ciphertext or iv returns null`() {
        val key = generateKey()
        val aad = "dav_password".toByteArray(Charsets.UTF_8)
        val encrypted = AesGcmSecretCipher.encrypt("hunter2", key, aad)
        val raw = Base64.getDecoder().decode(encrypted.removePrefix(AesGcmSecretCipher.PREFIX))

        val flippedCipher = raw.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0x01).toByte() }
        val flippedIv = raw.copyOf().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
        val truncated = raw.copyOf(AesGcmSecretCipher.IV_BYTES + 8)

        assertNull(AesGcmSecretCipher.decrypt(AesGcmSecretCipher.PREFIX + Base64.getEncoder().encodeToString(flippedCipher), key, aad))
        assertNull(AesGcmSecretCipher.decrypt(AesGcmSecretCipher.PREFIX + Base64.getEncoder().encodeToString(flippedIv), key, aad))
        assertNull(AesGcmSecretCipher.decrypt(AesGcmSecretCipher.PREFIX + Base64.getEncoder().encodeToString(truncated), key, aad))
    }

    @Test
    fun `garbage or plaintext-looking stored value returns null`() {
        val key = generateKey()
        listOf(
            "plain-api-key",
            "v1:",
            "v1:not-valid-base64!!!",
            "v2:AAAA",
            "v1:" + Base64.getEncoder().encodeToString(ByteArray(10))
        ).forEach { bad ->
            assertNull("Expected null for $bad", AesGcmSecretCipher.decrypt(bad, key))
        }
    }

    @Test
    fun `empty plaintext and empty stored value stay empty`() {
        val key = generateKey()
        assertEquals("", AesGcmSecretCipher.encrypt("", key))
        assertEquals("", AesGcmSecretCipher.decrypt("", key))
    }

    @Test
    fun `wrong key or mismatched associated data returns null`() {
        val keyA = generateKey()
        val keyB = generateKey()
        val encrypted = AesGcmSecretCipher.encrypt("secret", keyA, "torbox_api_key".toByteArray(Charsets.UTF_8))
        assertNull(AesGcmSecretCipher.decrypt(encrypted, keyB, "torbox_api_key".toByteArray(Charsets.UTF_8)))
        assertNull(AesGcmSecretCipher.decrypt(encrypted, keyA, "romm_token".toByteArray(Charsets.UTF_8)))
        assertNull(AesGcmSecretCipher.decrypt(encrypted, keyA))
    }
}
