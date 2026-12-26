package app.potoq.core.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/*
 * 모든 화면 키(ADR-0011). 키에는 원시값만 넣는다 — 도메인 객체는 `:core:model` 의 encode()/decode() 문자열로.
 * 예: ViewerKey(ViewerContext.Timeline(filter, ref).encode()), SearchResultsKey(query.encode()).
 * 키 추가는 해당 feature 담당이 이 파일에 PR (코어 C 리뷰).
 */

// ---- 하단 탭 4개 (SC-01, SC-03, SC-07, SC-11). 탭마다 자기 뒤로 가기 스택을 가진다. ----

@Serializable
data object PhotosKey : NavKey

/** 탭 아이콘 재탭·사진 탭 돋보기로 들어오면 검색창 포커스(포커스 신호는 :app 이 따로 전달). */
@Serializable
data object SearchKey : NavKey

@Serializable
data object AlbumsKey : NavKey

@Serializable
data object CleanupKey : NavKey

/** 하단 탭 순서. */
val TopLevelKeys: List<NavKey> = listOf(PhotosKey, SearchKey, AlbumsKey, CleanupKey)

// ---- 첫 실행 ----

/** SC-00 (사진 접근 → 분석 파일 받기). */
@Serializable
data object OnboardingKey : NavKey

// ---- 탭 위에 덮이는 화면 ----

/**
 * SC-02 뷰어. [context] = `ViewerContext.encode()`.
 * [review] = 정리 검토에서 열었을 때 그 묶음(`ReviewToken`, "KIND:groupId"): 하단에 남기기 | 지우기 표지 버튼.
 */
@Serializable
data class ViewerKey(val context: String, val review: String? = null) : NavKey

/** SC-04 검색 결과. [query] = `SearchQuery.encode()`. */
@Serializable
data class SearchResultsKey(val query: String) : NavKey

/** SC-05 비슷한 사진. [basis] = `MediaRefs.encode(refs)`(최대 10장). */
@Serializable
data class SimilarKey(val basis: String) : NavKey

/** SC-05 밖에서 받은 사진 기준(R-04, ACTION_SEND). 사진은 저장하지 않는다. */
@Serializable
data class SimilarExternalKey(val uri: String) : NavKey

/**
 * SC-06 비교 보기(2~4장). [keep] = 고르기·검토에서 왔을 때 지금 남김 표지(`MediaRefs.encode`): 그 표지로 시작하고
 * [완료]로 남긴 사진만 돌려준다. 비교 보기는 지우지 않는다(지우기는 고르기·검토 하단 버튼 하나).
 * [pickGroupId] 는 예전 호출용으로 남겨 둔다(쓰지 않음).
 */
@Serializable
data class CompareKey(val refs: String, val pickGroupId: Long? = null, val keep: String? = null) : NavKey

/** SC-08 앨범 상세. [album] = `AlbumId.encode()`. */
@Serializable
data class AlbumDetailKey(val album: String) : NavKey

/** SC-09 장소 제안 시트. */
@Serializable
data class PlaceSuggestionKey(val suggestionId: Long) : NavKey

/** SC-10 바구니. */
@Serializable
data object BasketKey : NavKey

/** SC-11 카드 → 목록. [kind] = `CleanupKind.name`. */
@Serializable
data class CleanupListKey(val kind: String) : NavKey

/**
 * SC-12 고르기. [fromReview] = 정리 검토(SC-12R)에서 열었다: 고르기는 표지만 바꾸고 자기 하단 막대(휴지통으로)를 숨긴다
 * (지우기는 검토 화면 하나에서).
 */
@Serializable
data class PickKey(val kind: String, val groupId: Long, val fromReview: Boolean = false) : NavKey {
    companion object {
        /** "그 날 사진 고르기"(DOMAIN_API 7.2): groupId = `CleanupRepository.dayPickGroup(dayKey)` 결과. */
        const val DAY = "DAY"
    }
}

/** SC-13 휴지통. */
@Serializable
data object TrashKey : NavKey

// ---- 설정 (SC-14) ----

@Serializable
data object SettingsKey : NavKey

@Serializable
data object PrivacyKey : NavKey

@Serializable
data object NetworkLogKey : NavKey

@Serializable
data object StorageKey : NavKey

/** 설정 › 사진 분석 › 분석할 폴더(0.9.0). */
@Serializable
data object AnalysisFoldersKey : NavKey
