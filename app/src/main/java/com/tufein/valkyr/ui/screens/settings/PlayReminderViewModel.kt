package com.tufein.valkyr.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tufein.valkyr.data.local.PlayReminderSettings
import com.tufein.valkyr.util.PlayReminder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The play-time reminder setting (10.1): minutes of play per day, 0 = off. */
@HiltViewModel
class PlayReminderViewModel @Inject constructor(private val settings: PlayReminderSettings) : ViewModel() {
    val minutes: StateFlow<Int> = settings.minutes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun step(delta: Int) { viewModelScope.launch { settings.setMinutes(PlayReminder.step(minutes.value, delta)) } }
}
