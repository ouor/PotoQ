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
        updateCounting(transform)
    }

    override suspend fun setSaveSearchHistory(on: Boolean): Int = updateCounting { it.copy(saveSearchHistory = on) }

    /** 설정을 먼저 쓰고 지운다: 그 뒤의 recordHistory 는 트랜잭션 안에서 꺼짐을 보고 쓰지 않는다(48490ab). */
    private suspend fun updateCounting(transform: (Settings) -> Settings): Int {
        var turnedOff = false
        store.update { old -> transform(old).also { turnedOff = old.saveSearchHistory && !it.saveSearchHistory } }
        return if (turnedOff) withContext(Dispatchers.IO) { history.deleteAll() } else 0
    }
}
