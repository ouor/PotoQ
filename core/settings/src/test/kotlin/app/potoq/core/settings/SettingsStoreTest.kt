package app.potoq.core.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import app.potoq.core.model.AnalysisPolicy
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * 메모리 DataStore 로 키 매핑만 확인한다. 실제 파일 저장은 기기에서 확인(Windows 호스트에서는 DataStore 의
 * 원자적 이름 바꾸기가 두 번째 쓰기부터 실패하는 알려진 차이가 있어 JVM 테스트로 부적합).
 */
class SettingsStoreTest {
    private class MemoryDataStore : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    @Test fun defaultsThenUpdate() = runTest {
        val store = SettingsStore(MemoryDataStore())
        assertThat(store.settings.first().gridColumns).isEqualTo(4)
        store.update { it.copy(gridColumns = 3, stripLocationByDefault = true) }
        val s = store.settings.first()
        assertThat(s.gridColumns).isEqualTo(3)
        assertThat(s.stripLocationByDefault).isTrue()
        assertThat(s.largeScreen).isFalse()
        assertThat(s.saveSearchHistory).isTrue()
        store.update { it.copy(saveSearchHistory = false) }
        assertThat(store.settings.first().saveSearchHistory).isFalse()
    }

    @Test fun analysisPolicyRoundTrip() = runTest {
        val store = SettingsStore(MemoryDataStore())
        assertThat(store.analysisPolicy.first()).isEqualTo(AnalysisPolicy.WHEN_CHARGING)
        store.setAnalysisPolicy(AnalysisPolicy.ALL_NOW)
        assertThat(store.analysisPolicy.first()).isEqualTo(AnalysisPolicy.ALL_NOW)
    }
}
