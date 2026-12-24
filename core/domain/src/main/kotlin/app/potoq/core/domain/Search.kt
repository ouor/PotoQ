package app.potoq.core.domain

import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.ParsedQuery
import app.potoq.core.model.SearchHistoryEntry
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchResult
import app.potoq.core.model.SimilarResult
import kotlinx.coroutines.flow.Flow

/** 찾기 탭(SC-03)과 검색 결과(SC-04). */
interface SearchRepository {
    /**
     * 검색어 속 기간 표현을 칩으로 바꾼다(S-06, 규칙 기반 한국어 파서). 순수 계산, 1 ms 이내.
     * 기간이 없으면 `period = null`, `remainingText = rawText.trim()`.
     */
    fun parse(text: String): ParsedQuery

    /**
     * 검색. 점진 방출(2.5): 글자·파일명·조건 결과를 [app.potoq.core.model.SearchPhase.PARTIAL] 로 먼저,
     * 의미 결과가 합쳐지면 [app.potoq.core.model.SearchPhase.COMPLETE] 로 한 번 더 방출하고 끝나지 않고 기다린다
     * (분석이 진행되어 범위가 늘면 다시 방출할 수 있다).
     * - 모델이 없으면 `semanticAvailable = false` 로 조건·글자·파일명 결과만(S-11). 검색어도 조건도 비어 있으면 빈 결과.
     * - 성능: COMPLETE 첫 방출 500 ms 이내(N-06), 예상 50 ms.
     * - 질의를 최근 검색어에 남기는 것은 [recordHistory] 로 따로(입력 중 자동 검색은 남기지 않는다).
     */
    fun search(query: SearchQuery): Flow<SearchResult>

    /** 최근 검색어(S-08) 최대 10개, 최근순. */
    fun history(): Flow<List<SearchHistoryEntry>>

    /** 사용자가 검색을 확정했을 때(키보드 검색·칩 탭) 기록. 같은 질의는 맨 위로 올린다. */
    suspend fun recordHistory(query: SearchQuery)

    /** [id] 하나 또는 null 이면 전부 삭제. */
    suspend fun deleteHistory(id: Long?)

    /** 검색 저장 → 자동 앨범(S-09). 만든 앨범의 `AlbumId.Stored` id. 빈 이름이면 IllegalArgumentException. */
    suspend fun saveAsAlbum(query: SearchQuery, name: String): Long
}

/** 비슷한 사진(SC-05, R-01~R-04). */
interface SimilarRepository {
    /**
     * [refs](최대 10장, 평균 벡터) 와 비슷한 사진. 자기 자신 제외 최대 300장.
     * 기준이 아직 분석 전이거나 모델이 없으면 `available = false` 인 빈 결과. 성능: 300 ms 이내(N-07), 예상 10 ms.
     */
    suspend fun similarTo(refs: List<MediaRef>): SimilarResult

    /** 밖에서 받은 사진(R-04, `ACTION_SEND`). 메모리에서만 처리하고 저장하지 않는다. 성능: 디코딩 포함 1 s 이내. */
    suspend fun similarToExternal(uri: String): SimilarResult

    /** 정보 패널 "비슷한 사진" 한 줄(R-01). 분석 전이면 빈 목록. 성능: 100 ms 이내. */
    suspend fun previewRow(ref: MediaRef, limit: Int = 10): List<MediaItem>
}
