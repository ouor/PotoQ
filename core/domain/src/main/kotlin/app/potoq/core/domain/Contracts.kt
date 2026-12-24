package app.potoq.core.domain

/**
 * # 도메인 API 공통 계약 (ARCHITECTURE 5장)
 *
 * 이 패키지의 모든 인터페이스가 따르는 규칙. 각 인터페이스 KDoc 은 여기서 벗어나는 점만 적는다.
 * 화면별 사용 예와 상태 표: `docs/dev/architecture/DOMAIN_API.md`.
 *
 * **스레드**
 * - 모든 `suspend` 함수는 main-safe 다. 호출하는 쪽(ViewModel)은 디스패처를 바꾸지 않는다.
 *   구현이 내부에서 IO/Default/NPU 로 옮긴다.
 * - 모든 `Flow` 는 어느 디스패처에서 수집해도 된다(구현이 `flowOn` 한다). 방출은 메인 스레드를 막지 않는다.
 *
 * **방출**
 * - 상태 `Flow` 는 수집하자마자 현재 값을 한 번 방출하고(차가운 Flow 라도 첫 값을 지연 없이),
 *   바뀔 때만 다시 방출한다(같은 값 연속 방출 없음 = `distinctUntilChanged`).
 * - 목록 `Flow<PagingData<…>>` 는 데이터가 바뀌면 새 PagingData 를 방출한다(무효화).
 * - 일회성 동작이 [app.potoq.core.model.ActionResult.Done] 을 돌려주면, 관련 Flow 는 늦어도 그 직후 새 값을 방출한다.
 *
 * **오류**
 * - 예상 가능한 실패(권한, 없는 사진, 사용자 거절, 공간 부족)는 예외 대신 값으로 돌려준다
 *   ([app.potoq.core.model.ActionResult.Failed], nullable 반환, 상태 값).
 * - 예외는 프로그래밍 오류(잘못된 인자 → `IllegalArgumentException`)와 취소(`CancellationException`)뿐.
 *   Flow 는 오류로 끝나지 않는다: 원천이 실패하면 마지막 정상 값을 유지하고 상태 값으로 알린다.
 *
 * **취소**
 * - 모든 `suspend` 함수와 Flow 는 협조적으로 취소된다. 취소된 쓰기 동작은 원자적이다(반쯤 적용 없음).
 *
 * **문자열**
 * - 도메인은 화면 문구를 돌려주지 않는다(X-06). 사용자가 입력한 이름·메모·폴더 이름 같은 데이터만 문자열이다.
 *
 * **성능 목표**는 인터페이스마다 적는다(PRD 7.1). 4만 장 라이브러리, S23 Ultra 기준.
 */
internal object Contracts
