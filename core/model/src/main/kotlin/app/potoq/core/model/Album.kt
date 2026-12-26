package app.potoq.core.model

/** 앨범 종류(SC-08 상단 종류 표시). */
enum class AlbumType { BASIC, CATEGORY, PLACE, USER, SMART, FOLDER }

/**
 * 앨범 한 개 요약(앨범 탭 칸, 앨범 상세 상단).
 *
 * @property name 사용자가 붙인 이름(내 앨범·자동·장소) 또는 폴더 이름. 기본 앨범·분류는 null —
 *   UI 가 [basic]/[category] 로 문구를 만든다(도메인은 화면 문자열을 돌려주지 않는다).
 * @property cover 대표 사진. 비어 있는 앨범이면 null.
 */
data class AlbumSummary(
    val id: AlbumId,
    val type: AlbumType,
    val name: String?,
    val count: Int,
    val cover: MediaRef?,
    val isProtected: Boolean = false,
    val isArchived: Boolean = false,
    val basic: BasicAlbum? = null,
    val category: Category? = null,
)

/**
 * 앨범 탭 전체(SC-07) — 위에서부터 섹션 순서 그대로.
 * @property placeSuggestionCount 장소 섹션 제목 옆 [제안 N] (A-06). 0 이면 버튼 숨김.
 */
data class AlbumOverview(
    val basics: List<AlbumSummary>,
    val categories: List<AlbumSummary>,
    val places: List<AlbumSummary>,
    val placeSuggestionCount: Int,
    val userAlbums: List<AlbumSummary>,
    val smartAlbums: List<AlbumSummary>,
    val folders: List<AlbumSummary>,
    val archive: AlbumSummary,
    val trash: TrashSummary,
)

/** 폴더 앨범(A-01). [LibraryRepository.folders] 용. */
data class FolderAlbum(
    val bucketId: Long,
    val name: String,
    val relativePath: String,
    val count: Int,
    val cover: MediaRef?,
    val latestTakenAt: Long,
    val isProtected: Boolean = false,
    val isArchived: Boolean = false,
    /** 설정 › 분석할 폴더에서 뺀 폴더(분석·찾기 대상 아님, 사진은 그대로 보인다). */
    val isAnalysisExcluded: Boolean = false,
)

/** 스크린샷 앱별 칩(A-04). [app] = 파일명에서 얻은 앱 이름(예: "KakaoTalk"). */
data class AppChip(val app: String, val count: Int)

/**
 * 장소 앨범 제안(A-06, SC-09). 지명은 표시하지 않는다.
 * @property previews 대표 사진 6장.
 * @property nearbyCandidates 위치가 없지만 같은 날 30분 이내인 후보(자동으로 넣지 않음, 기본 체크 끔 — 팀장 판정 A6).
 */
data class PlaceSuggestion(
    val id: Long,
    val count: Int,
    val startMs: Long,
    val endMs: Long,
    val previews: List<MediaRef>,
    val nearbyCandidates: List<MediaItem>,
)
