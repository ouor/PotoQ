package app.potoq.core.data.platform

import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.Settings
import app.potoq.core.settings.SettingsStore
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** 도메인 [SettingsRepository] ← `:core:settings` DataStore. */
internal class RealSettingsRepository @Inject constructor(private val store: SettingsStore) : SettingsRepository {
    override fun settings(): Flow<Settings> = store.settings

    override suspend fun update(transform: (Settings) -> Settings) = store.update(transform)
}
