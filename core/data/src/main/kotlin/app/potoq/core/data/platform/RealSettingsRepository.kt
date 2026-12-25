package app.potoq.core.data.platform

import app.potoq.core.database.index.SearchHistoryDao
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.Settings
import app.potoq.core.settings.SettingsStore
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 도메인 [SettingsRepository] ← `:core:settings` DataStore. 최근 검색 저장을 끄면 저장된 기록도 지운다(S2-41). */
internal class RealSettingsRepository @Inject constructor(
    private val store: SettingsStore,
    private val history: SearchHistoryDao,
) : SettingsRepository {
    override fun settings(): Flow<Settings> = store.settings

    override suspend fun update(transform: (Settings) -> Settings) {
        var turnedOff = false
        store.update { old -> transform(old).also { turnedOff = old.saveSearchHistory && !it.saveSearchHistory } }
        if (turnedOff) withContext(Dispatchers.IO) { history.deleteAll() }
    }
}
