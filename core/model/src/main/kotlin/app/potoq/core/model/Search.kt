package app.potoq.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** 결과 정렬(S-04). */
@Serializable
enum class SearchSort {
    /** 관련도로 고른 사진을 같은 날 묶음으로, 묶음 순서 = 묶음 최고 점수. */
    RELEVANCE,

    /** 날짜 내림차순(같은 날 묶음). */
    DATE,
}

/**
 * 검색 질의 = 검색어 + 조건(S-05). 검색어 없이 조건만으로도 검색한다("지난달 + 영수증·서류").
 * 화면 키·자동 앨범(S-09) 저장에 [encode] 를 쓴다.
 */
@Serializable
data class SearchQuery(
    val text: String = "",
    /** 조건. 검색은 언제나 [MediaSurface.SEARCH] 규칙으로 본다(보관 보임, 분석 제외 폴더 숨김). */
    val filter: MediaFilter = DEFAULT_FILTER,
    val sort: SearchSort = SearchSort.RELEVANCE,
    /** 상대 기간("지난달"이 매달 바뀜). null 이 아니면 filter.period 는 null 이어야 한다. 검색·자동 앨범 갱신 때마다 지금 시각으로 푼다. */
    val relativePeriod: PeriodPreset? = null,
) {
    init {
        require(relativePeriod == null || filter.period == null) { "relativePeriod and filter.period are exclusive" }
        require(relativePeriod == null || relativePeriod in RELATIVE) { "not a relative preset: $relativePeriod" }
        require(filter.surface == MediaSurface.SEARCH) { "search filter must use MediaSurface.SEARCH: ${filter.surface}" }
    }

    val isEmpty: Boolean get() = text.isBlank() && filter == DEFAULT_FILTER && relativePeriod == null

    fun encode(): String = ModelJson.encodeToString(serializer(), this)

    companion object {
        /** [relativePeriod] 허용 값(MONTH·YEAR·SEASON 은 고정 범위로만, filter.period). */
        val RELATIVE = setOf(
            PeriodPreset.TODAY, PeriodPreset.YESTERDAY, PeriodPreset.THIS_WEEK, PeriodPreset.LAST_WEEK, PeriodPreset.THIS_MONTH,
            PeriodPreset.LAST_MONTH, PeriodPreset.THIS_YEAR, PeriodPreset.LAST_YEAR, PeriodPreset.YEAR_BEFORE_LAST,
        )

        /** 조건 없는 검색 조건. */
        val DEFAULT_FILTER = MediaFilter(MediaSurface.SEARCH)

        /**
         * 0.9.3 전에 저장한 질의(검색 저장 앨범 `query_json`, 최근 검색)는 filter 에 surface 가 없다(그때는 `includeArchived = true`).
         * 검색 조건은 언제나 [MediaSurface.SEARCH] 이므로 그 값을 채워 읽는다.
         */
        fun decode(text: String): SearchQuery {
            val root = ModelJson.parseToJsonElement(text).jsonObject
            val filter = root["filter"]?.jsonObject
            val fixed = if (filter == null || "surface" in filter) root
            else JsonObject(root + ("filter" to JsonObject(filter - "includeArchived" + ("surface" to JsonPrimitive(MediaSurface.SEARCH.name)))))
            return ModelJson.decodeFromJsonElement(serializer(), fixed)
        }
    }
}

/** 기간 표현 종류(S-06). 칩 문구는 UI 가 [PeriodPreset]·[RecognizedPeriod.range] 로 만든다. */
@Serializable
enum class PeriodPreset {
    TODAY, YESTERDAY, THIS_WEEK, LAST_WEEK, THIS_MONTH, LAST_MONTH, THIS_YEAR, LAST_YEAR, YEAR_BEFORE_LAST,
    /** "3월" — 가장 최근의 그 달. */
    MONTH,
    /** "2023년". */
    YEAR,
    /** "작년 겨울" 등 계절. */
    SEASON,
}

/**
 * 검색어에서 인식한 기간. [sourceStart]..[sourceEndExclusive] 는 사용자가 친 원문 안 위치(강조 표시용).
 */
data class RecognizedPeriod(
    val preset: PeriodPreset,
    val range: DateRange,
    val sourceStart: Int,
    val sourceEndExclusive: Int,
)

/**
 * `SearchRepository.parse` 결과: 기간 칩으로 바꾼 부분과 남은 검색어.
 * 예: "지난달 영수증" → period = LAST_MONTH, remainingText = "영수증".
 */
data class ParsedQuery(val rawText: String, val remainingText: String, val period: RecognizedPeriod?)

/** 일치 근거. 썸네일 아래 글자 미리보기(S-02) 표시 여부 등에 쓴다. */
enum class MatchKind { SEMANTIC, OCR_TEXT, MEMO, FILENAME }

/** 글자 일치 미리보기 한 줄: "서울우유 ... 합계 48,000". [highlights] 는 [text] 안 일치 범위. */
data class TextSnippet(val text: String, val highlights: List<IntRange>)

/** @property score 0..1. 의미 점수(sigmoid)와 글자 가산 중 큰 값(2.5 결합 규칙). */
data class SearchHit(
    val item: MediaItem,
    val score: Float,
    val matched: Set<MatchKind>,
    val snippet: TextSnippet? = null,
)

/** 같은 날 묶음. [bestScore] 는 묶음 순서 기준(관련도 정렬일 때). */
data class SearchGroup(val dayKey: Int, val hits: List<SearchHit>, val bestScore: Float)

/** 분석 범위(S-11): 분석이 끝난 사진 수 / 전체. 진행 칩 "◔ 30%" 용. */
data class AnalysisCoverage(val analyzed: Int, val total: Int) {
    val fraction: Float get() = if (total == 0) 1f else analyzed.toFloat() / total
    val isComplete: Boolean get() = analyzed >= total

    companion object {
        val COMPLETE_EMPTY = AnalysisCoverage(0, 0)
    }
}

/** 점진 방출 단계(2.5): 글자·파일명·조건 결과가 먼저, 의미 결과가 오면 합쳐 다시 방출. */
enum class SearchPhase {
    /** 글자·파일명·조건만 반영됨. 의미 결과를 기다리는 중이거나 의미 검색을 쓸 수 없다. */
    PARTIAL,

    /** 마지막 방출. */
    COMPLETE,
}

/**
 * 검색 결과(SC-04).
 *
 * **장수 규칙(CYCLE2 S2-01)**: 결과 장수 = [count] = 접히지 않고 보이는 사진 수. "그 밖의 결과"는 [otherCount] 로 따로 센다.
 * 결과 헤더·저장 시트·저장한 검색 앨범(타일·안)은 모두 [count] 를 쓴다(앨범 구성원 = [groups] 의 사진, 같은 순위 계산).
 * 두 수를 더해 보이지 않는다. 한 사진은 한 번만 나온다.
 *
 * @property groups 첫 화면 결과(날짜 묶음).
 * @property others "그 밖의 결과"(관련도 낮음, 접힘). 날짜순 정렬이면 비어 있다. 목록이 잘려 있을 수 있다 — 장수는 [otherCount].
 * @property semanticAvailable false 면 말로 찾기를 못 쓰는 상태(모델 없음·준비 중). 조건·글자·파일명 결과만 있다.
 * @property otherCount 접힌 결과 전체 장수.
 */
data class SearchResult(
    val query: SearchQuery,
    val phase: SearchPhase,
    val groups: List<SearchGroup>,
    val others: List<SearchHit>,
    val coverage: AnalysisCoverage,
    val semanticAvailable: Boolean,
    val otherCount: Int = others.size,
) {
    /** 결과 장수(첫 화면). */
    val count: Int get() = groups.sumOf { it.hits.size }
    val isEmpty: Boolean get() = groups.isEmpty() && others.isEmpty()
}

/** 최근 검색어(S-08), 최대 10개, 최근순. */
data class SearchHistoryEntry(val id: Long, val query: SearchQuery, val usedAt: Long)
