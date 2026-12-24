package app.potoq.core.testing.fake

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 가짜 데이터 상황 선택. 디버그 메뉴에서 바꾸면 모든 Fake 가 곧바로 새 상황을 방출한다(재시작 불필요).
 * UI 개발자가 화면의 모든 상태(빈 상태, 권한 없음, 받는 중, 분석 중, 실패 등)를 그려볼 수 있게 한다.
 */
data class FakeScenario(
    val library: LibrarySize = LibrarySize.MEDIUM,
    val access: AccessScenario = AccessScenario.FULL,
    val model: ModelScenario = ModelScenario.READY,
    val analysis: AnalysisScenario = AnalysisScenario.RUNNING,
    /** suspend 동작·첫 검색 방출에 넣는 인공 지연(로딩 표시 확인용). */
    val latencyMs: Long = 0,
    /** true 면 휴지통·즐겨찾기 등이 NeedsUserConfirmation 을 돌려준다(시스템 대화상자 경로 시험). */
    val requireSystemConfirmation: Boolean = false,
    /** true 면 쓰기 동작이 Failed(IO_ERROR)를 돌려준다(오류 표시 시험). */
    val failWrites: Boolean = false,
)

enum class LibrarySize(val count: Int) {
    EMPTY(0),
    SMALL(120),
    MEDIUM(2_000),
    /** 성능 목표 규모(PRD 7장). 그리드 스크럽·빠른 스크롤 시험용. */
    LARGE(40_000),
}

enum class AccessScenario { NONE, PARTIAL, FULL }

enum class ModelScenario { NOT_INSTALLED, WAITING_FOR_WIFI, DOWNLOADING, VERIFYING, PREPARING, READY, READY_SLOW_CPU, FAILED_NETWORK, FAILED_CORRUPTED, PAUSED }

enum class AnalysisScenario {
    /** 모델은 있으나 아직 시작 전(0%). */
    NOT_STARTED,
    /** 62% 진행 중, 충전 중. */
    RUNNING,
    /** 62%에서 발열로 쉼. */
    PAUSED_THERMAL,
    /** 30%, 충전기 기다림. */
    WAITING_FOR_CHARGER,
    /** 사용자가 일시정지. */
    PAUSED_USER,
    /** 방금 끝남("분석 준비 완료" 한 번). */
    JUST_COMPLETED,
    /** 전부 끝남. */
    DONE,
}

@Singleton
class FakeScenarioStore @Inject constructor() {
    private val _scenario = MutableStateFlow(FakeScenario())
    val scenario: StateFlow<FakeScenario> = _scenario

    val current: FakeScenario get() = _scenario.value

    fun set(scenario: FakeScenario) {
        _scenario.value = scenario
    }

    fun update(transform: (FakeScenario) -> FakeScenario) = _scenario.update(transform)
}
