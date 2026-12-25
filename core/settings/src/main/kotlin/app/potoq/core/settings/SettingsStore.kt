package app.potoq.core.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 앱 설정 저장소(DataStore Preferences). 도메인 `SettingsRepository` 는 `:core:data` 가 이것으로 구현한다.
 * 분석 방식([AnalysisPolicy])도 여기 둔다(`:core:analysis` 가 읽고 쓴다).
 *
 * 파일이 손상되면 기본값으로 읽는다(설정은 사용자 데이터지만 잃어도 앱이 동작해야 한다).
 */
@Singleton
class SettingsStore @Inject constructor(private val store: DataStore<Preferences>) {

    val settings: Flow<Settings> = data().map { it.toSettings() }.distinctUntilChanged()

    val analysisPolicy: Flow<AnalysisPolicy> = data().map { p ->
        p[Keys.ANALYSIS_POLICY]?.let { runCatching { AnalysisPolicy.valueOf(it) }.getOrNull() } ?: AnalysisPolicy.WHEN_CHARGING
    }.distinctUntilChanged()

    /** 원자적 갱신. 저장이 끝나면 돌아온다. */
    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { p ->
            val next = transform(p.toSettings())
            p[Keys.LARGE_SCREEN] = next.largeScreen
            p[Keys.PHOTOS_ONLY] = next.photosOnly
            p[Keys.STRIP_LOCATION] = next.stripLocationByDefault
            p[Keys.GRID_COLUMNS] = next.gridColumns
            p[Keys.MONTHLY_GRID] = next.monthlyGrid
            p[Keys.DEFAULT_GALLERY_PROMPT] = next.defaultGalleryPromptShown
            p[Keys.MANAGE_MEDIA_PROMPT] = next.manageMediaPromptShown
            p[Keys.OLD_CAPTURE_DAYS] = next.oldCaptureDays
            p[Keys.DYNAMIC_COLOR] = next.dynamicColor
            p[Keys.ONBOARDING_DONE] = next.onboardingDone
            p[Keys.SAVE_SEARCH_HISTORY] = next.saveSearchHistory
        }
    }

    /** 일시정지로 바꿀 때는 그 전 조건을 기억한다([policyBeforePause], 재개용). */
    suspend fun setAnalysisPolicy(policy: AnalysisPolicy) {
        store.edit { p ->
            val current = p[Keys.ANALYSIS_POLICY]
            if (policy == AnalysisPolicy.PAUSED && current != null && current != AnalysisPolicy.PAUSED.name) {
                p[Keys.POLICY_BEFORE_PAUSE] = current
            }
            p[Keys.ANALYSIS_POLICY] = policy.name
        }
    }

    /** 일시정지 전 조건(없으면 WHEN_CHARGING). */
    suspend fun policyBeforePause(): AnalysisPolicy = data().map { p ->
        p[Keys.POLICY_BEFORE_PAUSE]?.let { runCatching { AnalysisPolicy.valueOf(it) }.getOrNull() }
            ?.takeIf { it != AnalysisPolicy.PAUSED } ?: AnalysisPolicy.WHEN_CHARGING
    }.first()

    private fun data(): Flow<Preferences> = store.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    private fun Preferences.toSettings(): Settings {
        val defaults = Settings()
        return Settings(
            largeScreen = this[Keys.LARGE_SCREEN] ?: defaults.largeScreen,
            photosOnly = this[Keys.PHOTOS_ONLY] ?: defaults.photosOnly,
            // S2-40: 새 설치는 켜짐. 값을 저장한 적 없이 첫 실행을 마친 기존 설치는 예전 기본값(꺼짐)을 유지한다.
            stripLocationByDefault = this[Keys.STRIP_LOCATION] ?: (defaults.stripLocationByDefault && this[Keys.ONBOARDING_DONE] != true),
            gridColumns = this[Keys.GRID_COLUMNS] ?: defaults.gridColumns,
            monthlyGrid = this[Keys.MONTHLY_GRID] ?: defaults.monthlyGrid,
            defaultGalleryPromptShown = this[Keys.DEFAULT_GALLERY_PROMPT] ?: defaults.defaultGalleryPromptShown,
            manageMediaPromptShown = this[Keys.MANAGE_MEDIA_PROMPT] ?: defaults.manageMediaPromptShown,
            oldCaptureDays = this[Keys.OLD_CAPTURE_DAYS]?.takeIf { it in OLD_CAPTURE_CHOICES } ?: defaults.oldCaptureDays,
            dynamicColor = this[Keys.DYNAMIC_COLOR] ?: defaults.dynamicColor,
            onboardingDone = this[Keys.ONBOARDING_DONE] ?: defaults.onboardingDone,
            saveSearchHistory = this[Keys.SAVE_SEARCH_HISTORY] ?: defaults.saveSearchHistory,
        )
    }

    private object Keys {
        val LARGE_SCREEN = booleanPreferencesKey("large_screen")
        val PHOTOS_ONLY = booleanPreferencesKey("photos_only")
        val STRIP_LOCATION = booleanPreferencesKey("strip_location_default")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val MONTHLY_GRID = booleanPreferencesKey("monthly_grid")
        val DEFAULT_GALLERY_PROMPT = booleanPreferencesKey("default_gallery_prompt_shown")
        val MANAGE_MEDIA_PROMPT = booleanPreferencesKey("manage_media_prompt_shown")
        val OLD_CAPTURE_DAYS = intPreferencesKey("old_capture_days")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val SAVE_SEARCH_HISTORY = booleanPreferencesKey("save_search_history")
        val ANALYSIS_POLICY = stringPreferencesKey("analysis_policy")
        val POLICY_BEFORE_PAUSE = stringPreferencesKey("analysis_policy_before_pause")
    }

    private companion object {
        val OLD_CAPTURE_CHOICES = setOf(30, 90, 180)
    }
}
