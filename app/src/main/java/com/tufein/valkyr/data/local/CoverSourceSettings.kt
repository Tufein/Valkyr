package com.tufein.valkyr.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.tufein.valkyr.BuildConfig
import com.tufein.valkyr.data.service.CoverSourceStats
import com.tufein.valkyr.util.CoverApis
import com.tufein.valkyr.util.CoverArtwork
import com.tufein.valkyr.util.CoverSources
import com.tufein.valkyr.util.ScreenScraper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cover sources (4.3.0): the order and switches of the sources, whether title screens and snaps may
 * stand in for box art, and the ScreenScraper credentials. Non-secret preferences stay in
 * `user_settings`; passwords and API keys live encrypted in [SecretStore] (and stay out of backup
 * files and problem reports). 4.4.0: the API keys of TheGamesDB, SteamGridDB and IGDB ([CoverApis])
 * follow the same split (only the Twitch client id stays in `user_settings` and may be backed up).
 */
@Singleton
class CoverSourceSettings @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val stats: CoverSourceStats,
    private val secretStore: SecretStore
) {
    private val editMutex = Mutex()

    private val orderKey = stringPreferencesKey(CoverSources.ORDER_KEY)
    private val disabledKey = stringSetPreferencesKey(CoverSources.DISABLED_KEY)
    private val nonBoxKey = booleanPreferencesKey(CoverSources.NON_BOX_KEY)
    private val artOrderKey = stringPreferencesKey(CoverArtwork.ORDER_KEY)
    private val artDisabledKey = stringSetPreferencesKey(CoverArtwork.DISABLED_KEY)
    private val devIdKey = stringPreferencesKey(ScreenScraper.DEV_ID_KEY)
    private val devPasswordKey = stringPreferencesKey(ScreenScraper.DEV_PASSWORD_KEY)
    private val softNameKey = stringPreferencesKey(ScreenScraper.SOFT_NAME_KEY)
    private val userKey = stringPreferencesKey(ScreenScraper.USER_KEY)
    private val passwordKey = stringPreferencesKey(ScreenScraper.PASSWORD_KEY)
    private val tgdbKey = stringPreferencesKey(CoverApis.TGDB_KEY)
    private val sgdbKey = stringPreferencesKey(CoverApis.SGDB_KEY)
    private val igdbIdKey = stringPreferencesKey(CoverApis.IGDB_CLIENT_ID_KEY)
    private val igdbSecretKey = stringPreferencesKey(CoverApis.IGDB_CLIENT_SECRET_KEY)

    val credentials: Flow<ScreenScraper.Credentials> = combine(
        context.dataStore.data,
        secretStore.flow(devPasswordKey),
        secretStore.flow(passwordKey)
    ) { p, devPassword, password ->
        ScreenScraper.Credentials(
            devId = p[devIdKey].orEmpty(),
            devPassword = devPassword,
            softName = p[softNameKey].orEmpty(),
            user = p[userKey].orEmpty(),
            password = password
        )
    }.distinctUntilChanged()

    /** The API keys of the 4.4.0 sources (and the TheGamesDB key the app was built with, see [CoverApis.Keys]). */
    val apiKeys: Flow<CoverApis.Keys> = combine(
        context.dataStore.data,
        secretStore.flow(tgdbKey),
        secretStore.flow(sgdbKey),
        secretStore.flow(igdbSecretKey)
    ) { p, tgdb, sgdb, igdbSecret ->
        CoverApis.Keys(
            tgdb = tgdb,
            sgdb = sgdb,
            igdbId = p[igdbIdKey].orEmpty(),
            igdbSecret = igdbSecret,
            tgdbBuiltIn = BuildConfig.THEGAMESDB_API_KEY
        )
    }.distinctUntilChanged()

    val chain: Flow<CoverSources.Chain> = combine(context.dataStore.data, apiKeys) { p, keys ->
        CoverSources.Chain(
            order = CoverSources.orderOf(p[orderKey]),
            disabled = CoverSources.disabledOf(p[disabledKey], withKey(keys)),
            nonBoxArt = p[nonBoxKey] ?: false
        )
    }.distinctUntilChanged()

    /** 5.6.0: the order and switches of the second field, screenshots and title screens ([CoverArtwork]). */
    val artworkChain: Flow<CoverArtwork.Chain> = combine(context.dataStore.data, apiKeys) { p, keys ->
        CoverArtwork.Chain(
            order = CoverArtwork.orderOf(p[artOrderKey]),
            disabled = CoverArtwork.disabledOf(p[artDisabledKey], CoverSources.disabledOf(p[disabledKey], withKey(keys)))
        )
    }.distinctUntilChanged()

    /** The software name as the user typed it ("" = the default is sent), for the settings field. */
    val softNameTyped: Flow<String> = context.dataStore.data.map { it[softNameKey].orEmpty() }.distinctUntilChanged()

    private fun withKey(keys: CoverApis.Keys): Set<CoverSources.Source> =
        CoverApis.OWN.filter { s -> keys.ownConfigured(s) }.toSet()

    suspend fun move(source: CoverSources.Source, delta: Int) = context.dataStore.edit {
        it[orderKey] = CoverSources.encodeOrder(CoverSources.move(CoverSources.orderOf(it[orderKey]), source, delta))
    }

    suspend fun setEnabled(source: CoverSources.Source, on: Boolean) = editMutex.withLock {
        val keys = apiKeys.first()
        context.dataStore.edit {
            val now = CoverSources.disabledOf(it[disabledKey], withKey(keys))
            it[disabledKey] = (if (on) now - source else now + source).map { s -> s.key }.toSet()
        }
    }

    suspend fun moveArtwork(source: CoverSources.Source, delta: Int) = context.dataStore.edit {
        it[artOrderKey] = CoverArtwork.encodeOrder(CoverArtwork.move(CoverArtwork.orderOf(it[artOrderKey]), source, delta))
    }

    suspend fun setArtworkEnabled(source: CoverSources.Source, on: Boolean) = editMutex.withLock {
        val keys = apiKeys.first()
        context.dataStore.edit {
            val now = CoverArtwork.disabledOf(it[artDisabledKey], CoverSources.disabledOf(it[disabledKey], withKey(keys)))
            it[artDisabledKey] = (if (on) now - source else now + source).map { s -> s.key }.toSet()
        }
    }

    suspend fun setNonBoxArt(on: Boolean) = context.dataStore.edit { it[nonBoxKey] = on }

    enum class Field { DEV_ID, DEV_PASSWORD, SOFT_NAME, USER, PASSWORD, TGDB_KEY, SGDB_KEY, IGDB_CLIENT_ID, IGDB_CLIENT_SECRET }

    suspend fun set(field: Field, value: String) {
        editMutex.withLock {
            val keysBefore = apiKeys.first()
            // Passwords are taken as typed (a space may belong to one); names, ids and API keys lose stray spaces.
            val cleaned = if (field == Field.DEV_PASSWORD || field == Field.PASSWORD) value else value.trim()
            when (field) {
                Field.DEV_PASSWORD -> secretStore.put(devPasswordKey, cleaned)
                Field.PASSWORD -> secretStore.put(passwordKey, cleaned)
                Field.TGDB_KEY -> secretStore.put(tgdbKey, cleaned)
                Field.SGDB_KEY -> secretStore.put(sgdbKey, cleaned)
                Field.IGDB_CLIENT_SECRET -> secretStore.put(igdbSecretKey, cleaned)
                Field.DEV_ID -> context.dataStore.edit { it[devIdKey] = cleaned }
                Field.SOFT_NAME -> context.dataStore.edit { it[softNameKey] = cleaned }
                Field.USER -> context.dataStore.edit { it[userKey] = cleaned }
                Field.IGDB_CLIENT_ID -> context.dataStore.edit { it[igdbIdKey] = cleaned }
            }
            // The first key of a 4.4.0 source switches that source on (they start off).
            val keysAfter = apiKeys.first()
            val setUp = keysAfter.newlyConfigured(keysBefore)
            if (setUp.isNotEmpty()) {
                context.dataStore.edit {
                    it[disabledKey] = (CoverSources.disabledOf(it[disabledKey], withKey(keysAfter)) - setUp).map { s -> s.key }.toSet()
                }
            }
        }
        // A new key starts clean: the rest and the problem of the old one are forgotten.
        when (field) {
            Field.TGDB_KEY -> CoverSources.Source.THEGAMESDB
            Field.SGDB_KEY -> CoverSources.Source.STEAMGRIDDB
            Field.IGDB_CLIENT_ID, Field.IGDB_CLIENT_SECRET -> CoverSources.Source.IGDB
            else -> null
        }?.let { s -> stats.pauseSource(s, 0); stats.sourceProblem(s, null) }
    }
}
