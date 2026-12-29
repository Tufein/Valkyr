package com.tufein.valkyr.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.tufein.valkyr.util.AesGcmSecretCipher
import com.tufein.valkyr.util.CloudSettingKeys
import com.tufein.valkyr.util.CoverApis
import com.tufein.valkyr.util.RommRemoteInstall
import com.tufein.valkyr.util.ScreenScraper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class SecretStoreTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private class FakeKeyProvider(
        initialKey: SecretKey? = newAesKey(),
        var failEncryptOnce: Boolean = false
    ) : SecretStore.KeyProvider {
        var currentKey: SecretKey? = initialKey
        var resets = 0

        override fun getKeyOrNull(): SecretKey? = currentKey

        override fun getOrCreateKey(): SecretKey {
            if (failEncryptOnce) {
                failEncryptOnce = false
                throw GeneralSecurityException("Simulated KeyPermanentlyInvalidatedException")
            }
            return currentKey ?: newAesKey().also { currentKey = it }
        }

        override fun resetKey(): SecretKey {
            resets++
            return newAesKey().also { currentKey = it }
        }

        companion object {
            fun newAesKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        }
    }

    private fun store(name: String, scope: CoroutineScope): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { File(tempFolder.root, "$name.preferences_pb") }

    private fun fixture(
        keyProvider: FakeKeyProvider = FakeKeyProvider(),
        block: suspend (
            vault: SecretStore,
            secrets: DataStore<Preferences>,
            user: DataStore<Preferences>,
            dav: DataStore<Preferences>,
            mirror: DataStore<Preferences>
        ) -> Unit
    ) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val secrets = store("secrets", scope)
        val user = store("user_settings", scope)
        val dav = store("dav_device", scope)
        val mirror = store("dav_mirror", scope)
        val vault = SecretStore(secrets, user, dav, mirror, keyProvider, logWarning = {})
        try {
            block(vault, secrets, user, dav, mirror)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }

    @Test
    fun `migrates legacy plaintext secrets across stores and deletes them from legacy files`() = fixture { vault, secrets, user, dav, mirror ->
        val keepUserKey = stringPreferencesKey("romm_url")
        val keepDavKey = stringPreferencesKey("dav_device_name")
        val keepMirrorKey = stringPreferencesKey("mirror_url")

        val expected: Map<Preferences.Key<String>, String> = mapOf(
            Pair(SettingsKeys.TORBOX_API_KEY, "tb-key"),
            Pair(SettingsKeys.REAL_DEBRID_API_KEY, "rd-key"),
            Pair(SettingsKeys.ROMM_TOKEN, "rmm-token"),
            Pair(stringPreferencesKey("ra_api_key"), "ra-key"),
            Pair(stringPreferencesKey(CloudSettingKeys.PASSWORD), "dav-pw"),
            Pair(stringPreferencesKey(RommRemoteInstall.DEVICE_TOKEN_KEY), "rmm_dev"),
            Pair(stringPreferencesKey(ScreenScraper.DEV_PASSWORD_KEY), "ss-dev-pw"),
            Pair(stringPreferencesKey(ScreenScraper.PASSWORD_KEY), "ss-user-pw"),
            Pair(stringPreferencesKey(CoverApis.TGDB_KEY), "tgdb-key"),
            Pair(stringPreferencesKey(CoverApis.SGDB_KEY), "sgdb-key"),
            Pair(stringPreferencesKey(CoverApis.IGDB_CLIENT_SECRET_KEY), "igdb-secret")
        )
        user.edit { prefs ->
            expected.forEach { (k, v) -> prefs[k] = v }
            prefs[keepUserKey] = "https://romm.example"
        }
        val passphraseKey = stringPreferencesKey("dav_passphrase")
        dav.edit {
            it[passphraseKey] = "super-secret-passphrase"
            it[keepDavKey] = "Odin"
        }
        val mirrorPwKey = stringPreferencesKey("mirror_password")
        mirror.edit {
            it[mirrorPwKey] = "mirror-pw"
            it[keepMirrorKey] = "s3://example/bucket"
        }

        // First read triggers migration.
        assertEquals("tb-key", vault.flow(SettingsKeys.TORBOX_API_KEY).first())
        expected.forEach { (k, v) -> assertEquals(k.name, v, vault.get(k)) }
        assertEquals("super-secret-passphrase", vault.get(passphraseKey))
        assertEquals("mirror-pw", vault.get(mirrorPwKey))

        // Stored ciphertext in secrets must not be plaintext.
        val rawSecrets = secrets.data.first()
        expected.forEach { (k, v) ->
            val raw = rawSecrets[k]!!
            assertTrue(raw.startsWith(AesGcmSecretCipher.PREFIX))
            assertFalse(raw.contains(v))
        }

        // Legacy stores lost all secret keys while keeping non-secret keys intact.
        val userAfter = user.data.first()
        expected.keys.forEach { assertNull(it.name, userAfter[it]) }
        assertEquals("https://romm.example", userAfter[keepUserKey])

        val davAfter = dav.data.first()
        assertNull(davAfter[passphraseKey])
        assertEquals("Odin", davAfter[keepDavKey])

        val mirrorAfter = mirror.data.first()
        assertNull(mirrorAfter[mirrorPwKey])
        assertEquals("s3://example/bucket", mirrorAfter[keepMirrorKey])
    }

    @Test
    fun `migration is idempotent if re-run before marker is written`() = fixture { _, secrets, user, dav, mirror ->
        val keyProvider = FakeKeyProvider()
        val tokenKey = SettingsKeys.ROMM_TOKEN
        val firstVault = SecretStore(secrets, user, dav, mirror, keyProvider, logWarning = {})

        // Simulate partial crash: encrypted entry already in secrets, legacy still present, no marker yet.
        val preEncrypted = AesGcmSecretCipher.encrypt("migrated-token", keyProvider.getOrCreateKey(), tokenKey.name.toByteArray(Charsets.UTF_8))
        secrets.edit { it[tokenKey] = preEncrypted }
        user.edit { it[tokenKey] = "migrated-token" }

        assertEquals("migrated-token", firstVault.get(tokenKey))
        assertNull(user.data.first()[tokenKey])

        // New instance sees marker and reads cleanly.
        val secondVault = SecretStore(secrets, user, dav, mirror, keyProvider, logWarning = {})
        assertEquals("migrated-token", secondVault.get(tokenKey))
    }

    @Test
    fun `put, flow, get, remove, and empty removal work as expected`() = fixture { vault, secrets, _, _, _ ->
        val key = SettingsKeys.TORBOX_API_KEY
        assertEquals("", vault.get(key))
        assertEquals("", vault.flow(key).first())

        vault.put(key, "abc-123")
        assertEquals("abc-123", vault.get(key))
        assertEquals("abc-123", vault.flow(key).first())

        // Empty string removes the entry.
        vault.put(key, "")
        assertEquals("", vault.get(key))
        assertNull(secrets.data.first()[key])

        vault.put(key, "xyz-789")
        vault.remove(key)
        assertEquals("", vault.get(key))
    }

    @Test
    fun `missing or rotated keystore key fails soft and removes unreadable entries`() {
        val keys = FakeKeyProvider()
        fixture(keys) { vault, secrets, _, _, _ ->
            val key = SettingsKeys.ROMM_TOKEN
            vault.put(key, "secret-token")
            assertEquals("secret-token", vault.get(key))

            // Simulate OS transfer / backup restore where Keystore key is missing.
            keys.currentKey = null
            assertEquals("", vault.get(key))
            assertNull(secrets.data.first()[key])

            // Simulate corrupted/wrong-key entry observed via flow.
            val otherKey = FakeKeyProvider.newAesKey()
            keys.currentKey = FakeKeyProvider.newAesKey()
            secrets.edit {
                it[key] = AesGcmSecretCipher.encrypt("old", otherKey, key.name.toByteArray(Charsets.UTF_8))
                it[SettingsKeys.TORBOX_API_KEY] = "unencrypted-garbage"
            }
            assertEquals("", vault.flow(key).first())
            assertEquals("", vault.get(SettingsKeys.TORBOX_API_KEY))
            // Wait briefly for async flow cleanup to remove the unreadable key.
            var attempts = 0
            while (secrets.data.first()[key] != null && attempts++ < 50) delay(10)
            assertNull(secrets.data.first()[key])
            assertNull(secrets.data.first()[SettingsKeys.TORBOX_API_KEY])
        }
    }

    @Test
    fun `put resets and regenerates keystore key when encryption fails`() {
        val keys = FakeKeyProvider(failEncryptOnce = true)
        fixture(keys) { vault, _, _, _, _ ->
            vault.put(SettingsKeys.REAL_DEBRID_API_KEY, "rd-fresh")
            assertEquals(1, keys.resets)
            assertEquals("rd-fresh", vault.get(SettingsKeys.REAL_DEBRID_API_KEY))
        }
    }
}
