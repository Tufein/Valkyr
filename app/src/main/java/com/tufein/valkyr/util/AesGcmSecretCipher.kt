package com.tufein.valkyr.util

import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM envelope for individual secret values stored in `secrets.preferences_pb`.
 *
 * Format: `"v1:" + Base64(iv[12] || ciphertext_with_tag)` using `AES/GCM/NoPadding` and a
 * 128-bit authentication tag. Passing the preference key name as [associatedData] binds each
 * ciphertext to its key so entries cannot be swapped across keys. Pure JVM (`javax.crypto` +
 * `java.util.Base64`) for unit testing without Android.
 */
object AesGcmSecretCipher {

    const val PREFIX = "v1:"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    private const val TAG_BYTES = TAG_BITS / 8

    /** Encrypts [plaintext] with [key]. Empty strings stay empty without invoking the cipher. */
    fun encrypt(plaintext: String, key: SecretKey, associatedData: ByteArray? = null): String {
        if (plaintext.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Android Keystore requires randomized encryption to choose its own IV.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        if (associatedData != null) cipher.updateAAD(associatedData)
        val iv = cipher.iv
        require(iv != null && iv.size == IV_BYTES) { "Unexpected GCM IV length: ${iv?.size}" }
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val payload = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, payload, 0, iv.size)
        System.arraycopy(ciphertext, 0, payload, iv.size, ciphertext.size)
        return PREFIX + Base64.getEncoder().encodeToString(payload)
    }

    /**
     * Decrypts a value produced by [encrypt]. Returns `""` when [stored] is empty, or `null`
     * when [stored] is malformed, unauthenticated, or encrypted with a different key.
     */
    fun decrypt(stored: String, key: SecretKey, associatedData: ByteArray? = null): String? {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(PREFIX)) return null
        val payload = runCatching { Base64.getDecoder().decode(stored.substring(PREFIX.length)) }.getOrNull() ?: return null
        if (payload.size < IV_BYTES + TAG_BYTES) return null
        val iv = payload.copyOfRange(0, IV_BYTES)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            if (associatedData != null) cipher.updateAAD(associatedData)
            cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES).toString(Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        }
    }
}
