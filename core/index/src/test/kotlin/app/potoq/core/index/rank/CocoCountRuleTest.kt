package app.potoq.core.index.rank

import app.potoq.core.model.MatchKind
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.float
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * CYCLE2 S2-01 장수 규칙, COCO 5천 장 PC 경로: 실제 기기 이미지 벡터 + PC 텍스트 벡터로 만든 질의 20개(한국어 10, 영어 10)의
 * 의미 후보를 실제 [SearchRanker] 에 넣는다.
 * - 첫 화면 장수·접힌 장수가 PC 재현(tools/qa/coco_count_rule.py)과 같다(HIT10.md 의 오프라인 수치가 실제 순위 코드의 수치다).
 * - 한 사진은 한 번만, 첫 화면 + 접힘 ≤ 라이브러리.
 * - 저장한 검색 앨범 구성원(= 첫 화면 id, SearchCore.Complete.shownIds 와 같은 식)의 수 = 결과 장수.
 * 입력 `models/qa/offline/count-rule-5000.json` 은 git 밖이라, 없으면 건너뛴다.
 */
class CocoCountRuleTest {
    private val input = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "models/qa/offline/count-rule-5000.json") }
        .firstOrNull { it.isFile }

    @Test fun twentyQueriesFollowOneCountRule() {
        assumeTrue("count-rule-5000.json 없음(tools/qa/coco_count_rule.py)", input != null)
        val root = Json.parseToJsonElement(input!!.readText()).jsonObject
        val library = root.getValue("library").jsonPrimitive.int
        val queries = root.getValue("queries").jsonArray
        assertThat(queries).hasSize(20)
        val ranker = SearchRanker()
        for (qe in queries) {
            val q = qe.jsonObject
            val key = q.getValue("key").jsonPrimitive.content
            val ids = q.getValue("ids").jsonArray.map { it.jsonPrimitive.long }
            val cos = q.getValue("cos").jsonArray.map { it.jsonPrimitive.float }
            val day = q.getValue("day").jsonArray.map { it.jsonPrimitive.int }
            val sortKey = q.getValue("sortKey").jsonArray.map { it.jsonPrimitive.long }
            val cands = ids.indices.map { i -> Candidate(ids[i], day[i], sortKey[i], cosine = cos[i], matched = setOf(MatchKind.SEMANTIC)) }

            val r = ranker.rank(cands, byDate = false)
            val shown = r.groups.flatMap { g -> g.hits.map { it.c.mediaId } }
            val folded = r.others.map { it.c.mediaId }
            val m = assertWithMessage(key)
            m.that(shown.size).isEqualTo(q.getValue("shown").jsonPrimitive.int)
            m.that(folded.size).isEqualTo(q.getValue("folded").jsonPrimitive.int)
            m.that((shown + folded).toSet()).hasSize(shown.size + folded.size)
            m.that(shown.size + folded.size).isAtMost(library)
            // 첫 화면은 점수가 높은 쪽부터 잘린다: 접힌 어떤 사진도 첫 화면 최저 점수보다 높지 않다.
            val minShown = r.groups.flatMap { it.hits }.minOfOrNull { it.score }
            if (minShown != null) m.that(r.others.maxOfOrNull { it.score } ?: 0f).isAtMost(minShown)
            // 날짜순으로 바꿔도 같은 사진·같은 장수(접지 않는 대신 첫 화면 사진만).
            m.that(ranker.rank(cands, byDate = true).groups.flatMap { g -> g.hits.map { it.c.mediaId } }.toSet()).isEqualTo(shown.toSet())
        }
    }
}
