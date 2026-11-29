package com.tufein.valkyr.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.tufein.valkyr.util.PlayReminder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** 10.1: how many minutes of play per day trigger the reminder; 0 (default) = off. In the shared preferences file, so backups carry it. */
@Singleton
class PlayReminderSettings @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val key = intPreferencesKey(PlayReminder.KEY_MINUTES)

    val minutes: Flow<Int> = context.dataStore.data.map { PlayReminder.clamp(it[key]) }

    suspend fun setMinutes(value: Int) {
        context.dataStore.edit { it[key] = PlayReminder.clamp(value) }
    }
}
