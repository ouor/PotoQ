package app.potoq.core.model

/** 정리 카드 종류(O-01). 앞 둘은 묶음(고르기), 뒤 셋은 후보 목록. */
enum class CleanupKind {
    /** 비슷한 컷 묶음(O-02): 3분 이내 비슷한 사진. */
    SIMILAR_BURST,

    /** 중복(O-06): 거의 같은 사진, 해상도 큰 것을 남긴다. */
    DUPLICATE,

    /** 흐린·실수 사진(O-05). */
    BLURRY,

    /** 오래된 캡처(O-07): 쇼핑·주문, 그 밖의 스크린샷 중 기준일 지난 것. */
    OLD_CAPTURE,

    /** 큰 동영상(O-08). 합계에서 제외(팀장 판정 A5). */
    LARGE_VIDEO,

    /**
     * "그 날 사진 고르기" 묶음(`CleanupRepository.dayPickGroup`, PickKey.DAY). 정리 카드가 아니다:
     * `summary().cards` 에 나오지 않고 `groupIds(DAY_PICK)` 는 빈 목록. `group(id).kind` 로만 보인다.
     */
    DAY_PICK,
    ;

    val isGrouped: Boolean get() = this == SIMILAR_BURST || this == DUPLICATE

    /** 정리 화면 카드로 나오는 종류. */
    val isCard: Boolean get() = this != DAY_PICK
}

/**
 * @property ready false 면 분석이 덜 끝나 이 카드를 아직 계산할 수 없다(진행 칩 표시).
 * @property previews 미리보기 4장.
 */
data class CleanupCard(
    val kind: CleanupKind,
    val count: Int,
    val bytes: Long,
    val previews: List<MediaRef>,
    val ready: Boolean,
)

/**
 * 정리 홈(SC-11). [reclaimableBytes] = "정리하면 최대 2.1GB"(큰 동영상 제외).
 * 즐겨찾기·보호 앨범 사진은 처음부터 빠져 있다(O-01).
 */
data class CleanupSummary(
    val reclaimableBytes: Long,
    val cards: List<CleanupCard>,
    val coverage: AnalysisCoverage,
    val deviceFreeBytes: Long,
    val deviceTotalBytes: Long,
)

/**
 * @property sharpness 선명도(라플라시안 분산, 클수록 선명). 추천 근거.
 * @property inUserAlbum 내 앨범에 들어 있음(O-06 경고).
 */
data class CleanupMember(
    val item: MediaItem,
    val sharpness: Float?,
    val isRecommended: Boolean,
    val inUserAlbum: Boolean,
)

/** 고르기 대상 묶음(SC-12). 한 묶음 세부 화면에서는 추천 사진은 표지만. 검토 화면(SC-12R)은 [reviewKeep] 을 미리 남긴다. */
data class CleanupGroup(
    val id: Long,
    val kind: CleanupKind,
    val startMs: Long,
    val endMs: Long,
    val members: List<CleanupMember>,
    val totalBytes: Long,
) {
    val recommended: MediaRef? get() = members.firstOrNull { it.isRecommended }?.item?.ref

    /** 검토 화면에서 미리 남김으로 체크할 사진: 추천(가장 선명한) 1장 + 내 앨범에 든 사진(O-03 변경, S2-10). */
    val reviewKeep: Set<MediaRef> get() = members.filter { it.isRecommended || it.inUserAlbum }.mapTo(LinkedHashSet()) { it.item.ref }
}

/**
 * 한 번에 검토(SC-12R, S2-10): 한 종류의 모든 묶음을 세로로. 즐겨찾기·삭제 방지 사진은 이미 빠져 있다.
 * [bundles] 는 [CleanupRepository.groups] 와 같은 순서(최근 묶음 먼저). 미리 남길 사진은 각 묶음의 [CleanupGroup.reviewKeep].
 */
/** [CleanupRepository.trashReview] 결과: 시스템 결과와 실제로 휴지통에 보낸(보내려는) 사진. 스낵바 숫자·되돌리기는 [trashed] 로. */
data class ReviewApplied(val result: ActionResult, val trashed: List<MediaRef>)

data class CleanupReview(val kind: CleanupKind, val bundles: List<CleanupGroup>) {
    /** 미리 체크된 상태 그대로 실행하면 휴지통으로 갈 사진. */
    val defaultDiscard: List<CleanupMember> get() = bundles.flatMap { g -> g.reviewKeep.let { keep -> g.members.filter { it.item.ref !in keep } } }
    val defaultDiscardBytes: Long get() = defaultDiscard.sumOf { it.item.sizeBytes }
}

/** 후보 목록 조건. [olderThanDays] 는 오래된 캡처(30/90/180). */
data class CandidateParams(val olderThanDays: Int = 90)

/** 고르기 진행(O-04 한 장씩 모드, 중간에 나가도 기억). */
data class PickProgress(val cursor: Int, val keep: Set<MediaRef>, val discard: Set<MediaRef>)
