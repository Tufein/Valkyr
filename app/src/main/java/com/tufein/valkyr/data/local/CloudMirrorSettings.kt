package com.tufein.valkyr.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tufein.valkyr.util.CertTrust
import com.tufein.valkyr.util.WebDavPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

internal val Context.mirrorStore by preferencesDataStore(name = "dav_mirror")

/** What the second cloud last did; the error is encoded the way the main cloud's errors are. */
data class MirrorRecords(
    val lastCopyAt: Long = 0L,
    val lastCopyName: String = "",
    val lastCopyBytes: Long = 0L,
    val lastTestAt: Long = 0L,
    val lastError: String = ""
)

/**
 * 9.5: the login of the second cloud (a WebDAV server or an S3 bucket) that gets a copy of every
 * backup. Kept on this device only, like the backup passphrase: it is not part of an app backup and
 * a restore never touches it. Its folder holds the same `backups` layout as the main cloud.
 */
@Singleton
class CloudMirrorSettings @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val secretStore: SecretStore
) {
    private object Keys {
        val URL = stringPreferencesKey("mirror_url")
        val USER = stringPreferencesKey("mirror_user")
        val PASSWORD = stringPreferencesKey("mirror_password")
        val FOLDER = stringPreferencesKey("mirror_folder")
        val TRUST = stringPreferencesKey("mirror_trust")
        val COPY_AT = longPreferencesKey("mirror_copy_at")
        val COPY_NAME = stringPreferencesKey("mirror_copy_name")
        val COPY_BYTES = longPreferencesKey("mirror_copy_bytes")
        val TEST_AT = longPreferencesKey("mirror_test_at")
        val ERROR = stringPreferencesKey("mirror_error")
        val SYNC_DOCS = booleanPreferencesKey("mirror_sync_docs")
        val SYNC_LIBRARY = booleanPreferencesKey("mirror_sync_library")
    }

    private val store get() = context.mirrorStore

    val config: Flow<CloudConfig> = combine(store.data, secretStore.flow(Keys.PASSWORD)) { p, pwd ->
        CloudConfig(
            server = p[Keys.URL] ?: "",
            user = p[Keys.USER] ?: "",
            password = pwd,
            folder = p[Keys.FOLDER] ?: WebDavPaths.DEFAULT_FOLDER,
            trustFingerprint = p[Keys.TRUST] ?: ""
        )
    }.distinctUntilChanged()

    val records: Flow<MirrorRecords> = store.data.map { p ->
        MirrorRecords(p[Keys.COPY_AT] ?: 0L, p[Keys.COPY_NAME].orEmpty(), p[Keys.COPY_BYTES] ?: 0L, p[Keys.TEST_AT] ?: 0L, p[Keys.ERROR].orEmpty())
    }.distinctUntilChanged()

    /** 10.0: whether the small synced documents (Up next, progress, notes, play history, profiles) also go to this cloud. Off until chosen. */
    val syncDocs: Flow<Boolean> = store.data.map { it[Keys.SYNC_DOCS] ?: false }.distinctUntilChanged()

    suspend fun setSyncDocs(value: Boolean) = store.edit { it[Keys.SYNC_DOCS] = value }

    /** 10.3: whether the library sync (favourites and wishlist) also runs with this cloud, with a base of its own. Off until chosen. */
    val syncLibrary: Flow<Boolean> = store.data.map { it[Keys.SYNC_LIBRARY] ?: false }.distinctUntilChanged()

    suspend fun setSyncLibrary(value: Boolean) = store.edit { it[Keys.SYNC_LIBRARY] = value }

    /** Changing the address or login makes the earlier result meaningless. */
    private fun androidx.datastore.preferences.core.MutablePreferences.forgetResult() {
        remove(Keys.TEST_AT); remove(Keys.ERROR)
    }

    suspend fun setServer(value: String) = store.edit {
        val clean = WebDavPaths.stripCredentials(value)
        // A new address also forgets the key or certificate pinned for the old one.
        fun origin(address: String) = WebDavPaths.normalizeServer(address)?.let { s -> WebDavPaths.originOf(s) }.orEmpty()
        if (origin(it[Keys.URL].orEmpty()) != origin(clean)) it.remove(Keys.TRUST)
        it[Keys.URL] = clean
        it.forgetResult()
    }

    /** 10.4: pins the SHA-256 (hex) of the SFTP host key (or certificate) the user's test saw; empty forgets it. */
    suspend fun setTrust(value: String) = store.edit {
        if (CertTrust.isValid(value)) it[Keys.TRUST] = CertTrust.normalize(value) else it.remove(Keys.TRUST)
    }

    suspend fun setUser(value: String) = store.edit { it[Keys.USER] = value.trim(); it.forgetResult() }
    suspend fun setPassword(value: String) {
        secretStore.put(Keys.PASSWORD, value)
        store.edit { it.forgetResult() }
    }
    suspend fun setFolder(value: String) = store.edit {
        it[Keys.FOLDER] = WebDavPaths.folderSegments(value).joinToString("/").ifEmpty { WebDavPaths.DEFAULT_FOLDER }
        it.forgetResult()
    }

    /** Stops copying: the login and the record go; what is already stored there stays. */
    suspend fun clear() {
        secretStore.remove(Keys.PASSWORD)
        store.edit { it.clear() }
    }

    suspend fun recordCopy(at: Long, name: String, bytes: Long) = store.edit {
        it[Keys.COPY_AT] = at; it[Keys.COPY_NAME] = name; it[Keys.COPY_BYTES] = bytes; it[Keys.TEST_AT] = at; it.remove(Keys.ERROR)
    }

    suspend fun recordTest(at: Long, error: String?) = store.edit {
        it[Keys.TEST_AT] = at
        if (error == null) it.remove(Keys.ERROR) else it[Keys.ERROR] = error.take(300)
    }
}
