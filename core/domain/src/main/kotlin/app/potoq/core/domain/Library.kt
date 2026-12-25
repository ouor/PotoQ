package app.potoq.core.domain

import androidx.paging.PagingData
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.ActionResult
import app.potoq.core.model.DeletionWarnings
import app.potoq.core.model.FolderAlbum
import app.potoq.core.model.MediaDetails
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.model.TrashSummary
import app.potoq.core.model.TrashedItem
import kotlinx.coroutines.flow.Flow

/**
 * 사진 라이브러리(MediaStore 미러) 조회. 사진 탭(SC-01), 앨범 상세(SC-08), 뷰어(SC-02).
 *
 * 그리드 위치는 [layout] 이 정하고 [timeline] 은 그 위치대로 칸을 채운다(ARCHITECTURE 2.9 r2).
 * 같은 [MediaFilter] 로 받은 두 값은 항상 서로 맞는다: `timeline` 의 전체 칸 수 = `layout.totalItems`,
 * `layout.firstIndex[d]` 칸 = `TimelineRow.DayHeader(days[d], counts[d])`.
 *
 * 권한이 없으면([AccessLevel.NONE]) 빈 레이아웃·빈 목록을 방출한다(오류 아님).
 */
interface LibraryRepository {
    /**
     * 날짜별 개수 표. 동기화로 데이터가 바뀌면 다시 방출한다.
     * 성능: 첫 방출 300 ms 이내(4만 장, 날짜 약 1,500개), 새 사진 반영 2 s 이내(L-14).
     */
    fun layout(filter: MediaFilter): Flow<TimelineLayout>

    /**
     * 위치 기반 타임라인(머리글 칸 포함, 자리 표시자 있음). 키 = 절대 인덱스.
     * 데이터가 바뀌면 새 PagingData 를 방출한다 — 그때 [layout] 도 새 값을 방출한다.
     * 성능: 첫 페이지 300 ms 이내, `PagingConfig(pageSize = 300, enablePlaceholders = true)`.
     */
    fun timeline(filter: MediaFilter): Flow<PagingData<TimelineRow>>

    /**
     * [ref] 의 절대 그리드 인덱스(핀치 열 변경·무효화 후 스크롤 보존, L-02). 필터에 없으면 null.
     * 성능: 10 ms 이내.
     */
    suspend fun indexOf(filter: MediaFilter, ref: MediaRef): Int?

    /** 한 장. 지워지면 null 을 방출한다. 즐겨찾기 토글 등 변경 시 다시 방출. */
    fun item(ref: MediaRef): Flow<MediaItem?>

    /** 정보 패널(L-17). 없는 사진이면 null. 성능: 50 ms 이내. */
    suspend fun details(ref: MediaRef): MediaDetails?

    /** 기기 폴더(A-01), 최근 사진이 있는 폴더 순. */
    fun folders(): Flow<List<FolderAlbum>>

    /** 그 날의 사진 전부(날짜 머리글 원 → 그날 전체 선택, L-04). 표시 순서 그대로. */
    suspend fun refsInDay(filter: MediaFilter, dayKey: Int): List<MediaRef>

    /** refs 의 파일 크기 합(바이트). 크기를 모르는 항목은 0, 없는 ref 는 건너뜀. 1만 개 100 ms 이내. */
    suspend fun totalBytes(refs: Collection<MediaRef>): Long

    /** 현재 접근 수준. 앱이 다시 보일 때 바뀔 수 있다(부분 접근 선택 변경). */
    fun accessLevel(): Flow<AccessLevel>

    /**
     * 즉시 동기화(당겨서 새로고침이 없으므로 보통 앱이 다시 보일 때·권한 변경 직후 부른다).
     * 끝날 때까지 기다린다. 증분 동기화 수백 ms, 첫 동기화는 첫 페이지 반영 후 바로 돌아오고 나머지는 이어서.
     */
    suspend fun refresh()
}

/**
 * 사진을 바꾸는 동작(시스템 확인이 필요할 수 있음). 선택 막대(L-05), 뷰어, 정리, 휴지통.
 *
 * 흐름: 동작 → [ActionResult.NeedsUserConfirmation] 이면 UI 가 `request` 를 띄우고
 * 결과를 [complete] 로 넘긴다 → [ActionResult.Done] / [ActionResult.Failed].
 * `MANAGE_MEDIA` 권한이 있으면 확인 없이 바로 Done 이 올 수 있다.
 * 원본 파일 내용은 절대 바꾸지 않는다(휴지통 표시·즐겨찾기 표시만).
 */
interface MediaActions {
    /** 휴지통으로(L-10). 30일 뒤 시스템이 영구 삭제. 지우기 전 경고는 [deletionWarnings] 로 먼저 확인한다. */
    suspend fun trash(refs: Collection<MediaRef>): ActionResult

    /** 휴지통에서 되살리기. */
    suspend fun restore(refs: Collection<MediaRef>): ActionResult

    /** 영구 삭제. UI 는 Potoq 자체 확인("되돌릴 수 없어요")을 먼저 받는다. */
    suspend fun deleteForever(refs: Collection<MediaRef>): ActionResult

    /** 시스템 즐겨찾기(L-11, 팀장 판정 Q-A3). */
    suspend fun setFavorite(refs: Collection<MediaRef>, favorite: Boolean): ActionResult

    /** 보관(L-16): 사진 탭에서만 숨김. 앱 안 표시라 확인이 필요 없다. */
    suspend fun setArchived(refs: Collection<MediaRef>, archived: Boolean): ActionResult

    /**
     * [ActionResult.NeedsUserConfirmation] 의 끝맺음. [granted] = 시스템 대화상자 결과(RESULT_OK).
     * 같은 [token] 은 한 번만 쓸 수 있다(두 번째는 Failed(INVALID_INPUT)).
     */
    suspend fun complete(token: Long, granted: Boolean): ActionResult

    /** 지우기 전 경고 계산(O-09, A-09): 즐겨찾기·내 앨범·보호 앨범에 든 사진 수. 성능: 1천 장 50 ms 이내. */
    suspend fun deletionWarnings(refs: Collection<MediaRef>): DeletionWarnings
}

/** 휴지통(SC-13). Potoq 휴지통은 시스템(MediaStore) 휴지통이며 삼성 갤러리 휴지통과 따로다(Q-A4). */
interface TrashRepository {
    /** 남은 일수가 적은 순(곧 영구 삭제될 것 먼저, SC-13·L-trash-order). 같으면 id 오름차순. 남은 일수는 수집 시점 기준(하루가 지나면 다시 방출하지 않으므로 화면에 들어올 때 다시 수집). */
    fun trash(): Flow<PagingData<TrashedItem>>

    fun summary(): Flow<TrashSummary>
}
