package app.potoq.core.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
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

    @Test fun stripLocationOnForNewInstallsOnly() = runTest {
        assertThat(SettingsStore(MemoryDataStore()).settings.first().stripLocationByDefault).isTrue()
        // 값을 저장한 적 없이 첫 실행을 마친 기존 설치: 예전 기본값(꺼짐) 유지.
        val old = MemoryDataStore().apply { state.value = preferencesOf(booleanPreferencesKey("onboarding_done") to true) }
        assertThat(SettingsStore(old).settings.first().stripLocationByDefault).isFalse()
        // 사용자가 정한 값은 그대로.
        val set = MemoryDataStore().apply {
            state.value = preferencesOf(booleanPreferencesKey("onboarding_done") to true, booleanPreferencesKey("strip_location_default") to true)
        }
        assertThat(SettingsStore(set).settings.first().stripLocationByDefault).isTrue()
    }

    @Test fun analysisPolicyRoundTrip() = runTest {
        val store = SettingsStore(MemoryDataStore())
        assertThat(store.analysisPolicy.first()).isEqualTo(AnalysisPolicy.WHEN_CHARGING)
        store.setAnalysisPolicy(AnalysisPolicy.ALL_NOW)
        assertThat(store.analysisPolicy.first()).isEqualTo(AnalysisPolicy.ALL_NOW)
    }
}
