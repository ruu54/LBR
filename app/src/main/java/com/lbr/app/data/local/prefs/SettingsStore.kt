package com.lbr.app.data.local.prefs

import com.lbr.app.domain.model.CompanionSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

interface SettingsStore {
    val settings: Flow<CompanionSettings>
    suspend fun update(transform: (CompanionSettings) -> CompanionSettings)
}

class InMemorySettingsStore(
    initial: CompanionSettings = CompanionSettings()
) : SettingsStore {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<CompanionSettings> = state.asStateFlow()

    override suspend fun update(transform: (CompanionSettings) -> CompanionSettings) {
        state.update(transform)
    }
}
