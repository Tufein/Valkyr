package com.tufein.valkyr.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tufein.valkyr.util.AesGcmSecretCipher
import com.tufein.valkyr.util.CloudSettingKeys
import com.tufein.valkyr.util.CoverApis
import com.tufein.valkyr.util.RommRemoteInstall
import com.tufein.valkyr.util.ScreenScraper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.inject.Inject
import javax.inject.Singleton

private val Context.secretStore by preferencesDataStore(name = "secrets")

/**
 * Encrypted DataStore (`secrets.preferences_pb`) for credentials and API secrets.
 *
 * Each value is encrypted with an Android Keystore AES-256-GCM key (`valkyr.secrets.v1`) via
 * [AesGcmSecretCipher], without user-authentication gating so background sync continues to work.
 * If the Keystore key is missing or invalidated (for example after an OS transfer or restore),
 * decryption fails soft by returning `""` and removing the unreadable entry instead of crashing.
 *
 * On first use, any plaintext secrets remaining in `user_settings`, `dav_device` or `dav_mirror`
 * are encrypted into `secrets` and then removed from their legacy stores.
 */
@Singleton
class SecretStore internal constructor(
    private val secrets: DataStore<Preferences>,
    private val userPrefs: DataStore<Preferences>,
    private val davDevicePrefs: DataStore<Preferences>,
    private val mirrorPrefs: DataStore<Preferences>,
    private val keyProvider: KeyProvider,
    private val logWarning: (String) -> Unit
) {

    @Inject constructor(@ApplicationContext context: Context) : this(
        secrets = context.secretStore,
        userPrefs = context.dataStore,
        davDevicePrefs = context.davDeviceStore,
        mirrorPrefs = context.mirrorStore,
        keyProvider = AndroidKeyStoreKeyProvider,
        logWarning = { msg -> Log.w(TAG, msg) }
    )

    internal interface KeyProvider {
        fun getKeyOrNull(): SecretKey?
        fun getOrCreateKey(): SecretKey
        fun resetKey(): SecretKey
    }

    @Volatile
    private var migrated = false
    private val migrateMutex = Mutex()
    private val cleanupMutex = Mutex()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Decrypted value of [key], or `""` when unset or unreadable. */
    fun flow(key: Preferences.Key<String>): Flow<String> = flow {
        migrateIfNeeded()
        emitAll(
            secrets.data.map { prefs ->
                val stored = prefs[key]
                val (plain, unreadable) = decryptEntry(key.name, stored)
                if (unreadable) scheduleCleanup(key)
                plain
            }.distinctUntilChanged()
        )
    }

    /** Current decrypted value of [key], or `""` when unset or unreadable. */
    suspend fun get(key: Preferences.Key<String>): String {
        migrateIfNeeded()
        val stored = secrets.data.first()[key]
        val (plain, unreadable) = decryptEntry(key.name, stored)
        if (unreadable) removeIfUnreadable(key)
        return plain
    }

    /** Encrypts and stores [value] under [key], or removes [key] when [value] is empty. */
    suspend fun put(key: Preferences.Key<String>, value: String): Preferences {
        migrateIfNeeded()
        if (value.isEmpty()) return remove(key)
        val encrypted = encryptWithRecovery(key.name, value)
        return secrets.edit { it[key] = encrypted }
    }

    /** Removes [key] from the secret vault. */
    suspend fun remove(key: Preferences.Key<String>): Preferences {
        migrateIfNeeded()
        return secrets.edit { it.remove(key) }
    }

    private suspend fun migrateIfNeeded() {
        if (migrated) return
        migrateMutex.withLock {
            if (migrated) return
            val currentSecrets = secrets.data.first()
            if ((currentSecrets[MIGRATION_VERSION_KEY] ?: 0) >= MIGRATION_VERSION) {
                migrated = true
                return
            }
            val ok = migrateFromLegacyStores(currentSecrets)
            if (ok) {
                secrets.edit { it[MIGRATION_VERSION_KEY] = MIGRATION_VERSION }
                migrated = true
            }
        }
    }

    private suspend fun migrateFromLegacyStores(currentSecrets: Preferences): Boolean {
        val sources = listOf(
            userPrefs to USER_SETTINGS_KEYS,
            davDevicePrefs to DAV_DEVICE_KEYS,
            mirrorPrefs to MIRROR_KEYS
        )
        val encryptedWrites = mutableListOf<Pair<Preferences.Key<String>, String>>()
        val removalsByStore = mutableListOf<Pair<DataStore<Preferences>, List<Preferences.Key<String>>>>()

        for ((store, keys) in sources) {
            val prefs = store.data.first()
            val map = prefs.asMap()
            val toRemove = mutableListOf<Preferences.Key<String>>()
            for (key in keys) {
                if (!map.containsKey(key)) continue
                val value = map[key] as? String
                if (!value.isNullOrEmpty() && currentSecrets[key] == null) {
                    val encrypted = try {
                        encryptWithRecovery(key.name, value)
                    } catch (e: GeneralSecurityException) {
                        logWarning("Secret migration skipped ${key.name}: ${e.javaClass.simpleName}")
                        return false
                    }
                    encryptedWrites.add(Pair(key, encrypted))
                }
                toRemove.add(key)
            }
            if (toRemove.isNotEmpty()) removalsByStore.add(store to toRemove)
        }

        // Write encrypted values durably before removing plaintext keys from any legacy store.
        if (encryptedWrites.isNotEmpty()) {
            secrets.edit { prefs ->
                encryptedWrites.forEach { (key, encrypted) -> prefs[key] = encrypted }
            }
        }
        removalsByStore.forEach { (store, keys) ->
            store.edit { prefs -> keys.forEach { prefs.remove(it) } }
        }
        return true
    }

    private fun encryptWithRecovery(keyName: String, plaintext: String): String {
        val aad = keyName.toByteArray(Charsets.UTF_8)
        return try {
            AesGcmSecretCipher.encrypt(plaintext, keyProvider.getOrCreateKey(), aad)
        } catch (e: GeneralSecurityException) {
            logWarning("Keystore secret key unusable; regenerating: ${e.javaClass.simpleName}")
            AesGcmSecretCipher.encrypt(plaintext, keyProvider.resetKey(), aad)
        }
    }

    private fun decryptEntry(keyName: String, stored: String?): Pair<String, Boolean> {
        if (stored.isNullOrEmpty()) return "" to false
        val key = keyProvider.getKeyOrNull() ?: return "" to true
        val plain = AesGcmSecretCipher.decrypt(stored, key, keyName.toByteArray(Charsets.UTF_8))
        return if (plain != null) plain to false else "" to true
    }

    private fun scheduleCleanup(key: Preferences.Key<String>) {
        cleanupScope.launch { removeIfUnreadable(key) }
    }

    private suspend fun removeIfUnreadable(key: Preferences.Key<String>) {
        cleanupMutex.withLock {
            secrets.edit { prefs ->
                val stored = prefs[key]
                if (stored != null && decryptEntry(key.name, stored).second) {
                    prefs.remove(key)
                }
            }
        }
    }

    private object AndroidKeyStoreKeyProvider : KeyProvider {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "valkyr.secrets.v1"
        private const val KEY_SIZE_BITS = 256
        private val lock = Any()

        override fun getKeyOrNull(): SecretKey? = synchronized(lock) {
            runCatching {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                ks.getKey(KEY_ALIAS, null) as? SecretKey
            }.getOrNull()
        }

        override fun getOrCreateKey(): SecretKey = synchronized(lock) {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            generateKey()
        }

        override fun resetKey(): SecretKey = synchronized(lock) {
            runCatching {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
            }
            generateKey()
        }

        private fun generateKey(): SecretKey {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setUserAuthenticationRequired(false)
                .build()
            generator.init(spec)
            return generator.generateKey()
        }
    }

    internal companion object {
        private const val TAG = "SecretStore"
        private const val MIGRATION_VERSION = 1
        private val MIGRATION_VERSION_KEY = intPreferencesKey("secrets_migration_version")

        val USER_SETTINGS_KEYS: List<Preferences.Key<String>> = listOf(
            SettingsKeys.TORBOX_API_KEY,
            SettingsKeys.REAL_DEBRID_API_KEY,
            SettingsKeys.ROMM_TOKEN,
            stringPreferencesKey("ra_api_key"),
            stringPreferencesKey(CloudSettingKeys.PASSWORD),
            stringPreferencesKey(RommRemoteInstall.DEVICE_TOKEN_KEY),
            stringPreferencesKey(ScreenScraper.DEV_PASSWORD_KEY),
            stringPreferencesKey(ScreenScraper.PASSWORD_KEY),
            stringPreferencesKey(CoverApis.TGDB_KEY),
            stringPreferencesKey(CoverApis.SGDB_KEY),
            stringPreferencesKey(CoverApis.IGDB_CLIENT_SECRET_KEY)
        )

        val DAV_DEVICE_KEYS: List<Preferences.Key<String>> = listOf(
            stringPreferencesKey("dav_passphrase")
        )

        val MIRROR_KEYS: List<Preferences.Key<String>> = listOf(
            stringPreferencesKey("mirror_password")
        )
    }
}
