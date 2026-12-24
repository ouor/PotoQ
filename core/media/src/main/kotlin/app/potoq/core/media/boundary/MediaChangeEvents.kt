package app.potoq.core.media.boundary

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/*
 * 경계 인터페이스 MediaChangeEvents (코어 B → 코어 C). ARCHITECTURE 7장 "경계 인터페이스", 2.6, 2.7.
 *
 * - 구현: 코어 B `:core:media`(MediaStore 동기화가 `media` 테이블을 고친 **뒤에** 방출).
 * - 사용: 코어 C `:core:analysis`(새 사진 30초 안 분석 X-08, 바뀐 사진 분석 초기화).
 * - 분석 큐 자체는 DB 조회로 만든다(2.7). 이 이벤트는 "지금 깨워라"와 "무엇이 바뀌었나"를 알리는 용도다.
 * - 이 파일을 바꾸려면 코어 B·C 합의 + 아키텍트 확인.
 */

/**
 * 동기화 한 번의 결과. id 는 MediaStore `_id`. 목록은 이미 DB 에 반영된 것이다.
 *
 * @property added 새로 들어온 사진(카메라 촬영, 카톡 저장 등).
 * @property modified 내용이 바뀐 사진(`date_modified`·크기 변화) — 분석 결과를 초기화해야 한다.
 * @property removed 사라진 사진(삭제·휴지통·볼륨 제거로 숨김).
 * @property fullResync true 면 볼륨 version 이 바뀌어 전체를 다시 읽었다. 목록이 비어 있을 수 있으며,
 *   분석 엔진은 `analysis.content_sig` 비교로 바뀐 것을 스스로 찾는다.
 * @property whileVisible 앱이 보이는 동안의 변화(앱 안 실행기가 즉시 처리해야 하는 것).
 */
data class MediaChange(
    val added: List<Long>,
    val modified: List<Long>,
    val removed: List<Long>,
    val fullResync: Boolean,
    val whileVisible: Boolean,
) {
    val isEmpty: Boolean get() = added.isEmpty() && modified.isEmpty() && removed.isEmpty() && !fullResync
}

/** 동기화 상태. 첫 동기화가 끝나기 전에는 분석 큐가 불완전하다. */
enum class SyncPhase {
    /** 아직 한 번도 동기화하지 않음(권한 없음 포함). */
    NEVER,

    /** 첫 동기화 중(최신순 페이지로 들어오는 중). */
    INITIAL,

    /** 첫 동기화 끝, 증분 대기. */
    READY,
}

interface MediaChangeEvents {
    /**
     * 동기화마다 한 번 방출(빈 변화는 방출하지 않음). 뜨거운 스트림이며 구독 전 이벤트는 다시 주지 않는다 —
     * 놓친 변화는 DB 조회로 따라잡는 것이 원칙(앱 시작 시 분석 엔진은 큐를 DB 에서 다시 만든다).
     * 앱이 보일 때 ContentObserver(300 ms 디바운스) 기준, 새 사진은 촬영 후 2초 안에 방출돼야 한다(L-14).
     */
    val changes: Flow<MediaChange>

    val phase: StateFlow<SyncPhase>
}
