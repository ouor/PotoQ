package app.potoq.core.domain

import androidx.paging.PagingData
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumOverview
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AppChip
import app.potoq.core.model.Category
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PlaceSuggestion
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import kotlinx.coroutines.flow.Flow

/**
 * 앨범 탭(SC-07)과 앨범 상세(SC-08). 앨범은 앱 안에만 저장하고 사진 파일을 옮기거나 복사하지 않는다(A-02).
 * 자동 분류는 사용자 수정이 우선이며 다시 덮어쓰지 않는다(A-03).
 */
interface AlbumRepository {
    /** 앨범 탭 전체. 앨범·분석 결과가 바뀌면 다시 방출. 첫 방출 200 ms 이내. */
    fun albums(): Flow<AlbumOverview>

    /** 앨범 하나(상단 이름·종류·보호 표시). 지워지면 null. */
    fun album(id: AlbumId): Flow<AlbumSummary?>

    /** 앨범 안 그리드 위치 표. [filter] 의 `album` 은 무시하고 [id] 로 바꿔 쓴다. */
    fun layout(id: AlbumId, filter: MediaFilter): Flow<TimelineLayout>

    /** 앨범 안 그리드(머리글 포함, 위치 기반). `LibraryRepository.timeline` 과 같은 계약. */
    fun items(id: AlbumId, filter: MediaFilter): Flow<PagingData<TimelineRow>>

    /** 앨범 안 조건에 맞는 사진 전부("전체 담기"). 순서 = 그리드 순서. */
    suspend fun refs(id: AlbumId, filter: MediaFilter): List<MediaRef>

    /** 스크린샷 앱별 칩(A-04). 스크린샷 폴더·캡처 분류 앨범에서만 비어 있지 않다. */
    fun appChips(id: AlbumId): Flow<List<AppChip>>

    /** 내 앨범 만들기. 새 id. 빈 이름이면 IllegalArgumentException. */
    suspend fun create(name: String, initial: List<MediaRef> = emptyList()): Long

    suspend fun rename(albumId: Long, name: String)

    /** 앨범만 지운다(사진은 그대로). */
    suspend fun delete(albumId: Long)

    /** 이미 들어 있는 사진은 무시. 자동 앨범에서 뺐던 사진을 다시 넣으면 제외 목록에서도 뺀다. */
    suspend fun add(albumId: Long, refs: Collection<MediaRef>)

    /** 자동 앨범(SMART·PLACE·CATEGORY)에서 빼면 제외 목록에 남아 다시 들어오지 않는다(S-09). */
    suspend fun remove(albumId: Long, refs: Collection<MediaRef>)

    /** 보호(A-09). 폴더도 된다. 보호 사진은 정리 제안에서 빠지고 지울 때 경고. */
    suspend fun setProtected(id: AlbumId, on: Boolean)

    /** 보관(A-10): 앨범 사진 전체를 사진 탭에서 숨김. */
    suspend fun setArchived(id: AlbumId, on: Boolean)

    /** "이 분류 아님"(A-03). */
    suspend fun excludeFromCategory(category: Category, refs: Collection<MediaRef>)

    /** 다른 사진을 분류에 넣기(A-03). */
    suspend fun includeInCategory(category: Category, refs: Collection<MediaRef>)

    /** "더 넣기" 후보(A-08): 앨범 사진과 비슷한, 아직 안 든 사진. 분석 전이면 빈 목록. */
    fun fillSuggestions(albumId: Long): Flow<List<MediaItem>>

    /** 자동 앨범(S-09)의 질의. 자동 앨범이 아니면 null. */
    suspend fun smartQuery(albumId: Long): SearchQuery?

    suspend fun updateSmartQuery(albumId: Long, query: SearchQuery)
}

/** 장소 앨범 제안(A-06, SC-09). */
interface PlaceRepository {
    /** 50장 이상 쌓인 장소 묶음 제안. 거절한 것은 빠진다. */
    fun suggestions(): Flow<List<PlaceSuggestion>>

    /** 이름을 붙여 장소 앨범으로. [extraRefs] = 사용자가 체크한 시간 근접 후보. 새 앨범 id. */
    suspend fun accept(id: Long, name: String, extraRefs: Collection<MediaRef>): Long

    /** [forever] = "다시 보지 않기". 아니면 "나중에"(다음 분석 갱신 때 다시 나올 수 있다). */
    suspend fun dismiss(id: Long, forever: Boolean)
}
