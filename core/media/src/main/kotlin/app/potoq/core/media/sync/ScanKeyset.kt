package app.potoq.core.media.sync

/**
 * 동기화 스캔의 키셋 페이지(순수 함수). OFFSET 페이지는 스캔 도중 앞쪽 행이 지워지거나 순서가 바뀌면 한 행을 건너뛴다.
 * 키셋은 "마지막으로 읽은 행보다 뒤"를 조건으로 다음 페이지를 읽으므로 앞쪽 변화와 상관없이 이어진다.
 *
 * 순서는 최신순 `date_taken DESC, _id DESC` 이고, `date_taken` 이 NULL 인 행은 SQLite 처럼 맨 뒤에 둔다.
 * NULL 은 비교가 안 되므로 두 구간으로 나눠 읽는다: ① `date_taken IS NOT NULL` ② `date_taken IS NULL`(`_id DESC`).
 * 함수·식 없이 열 이름과 비교만 쓴다(MediaStore 의 엄격한 쿼리 검사).
 */
object ScanKeyset {
    /** 다음 페이지 시작점. [dateTaken] 이 null 이면 ② 구간. [id] 가 null 이면 그 구간의 처음. */
    data class Key(val nullPhase: Boolean, val dateTaken: Long?, val id: Long?) {
        companion object {
            val NULL_PHASE_START = Key(nullPhase = true, dateTaken = null, id = null)
        }
    }

    class Query(val selection: String, val args: List<String>, val sortOrder: String)

    /** [after] 다음부터 읽는 조건. null 이면 ① 구간의 처음. */
    fun query(after: Key?, dateTakenCol: String, idCol: String): Query {
        val nullPhase = after?.nullPhase == true
        return if (!nullPhase) {
            val sort = "$dateTakenCol DESC, $idCol DESC"
            if (after?.dateTaken == null || after.id == null) {
                Query("$dateTakenCol IS NOT NULL", emptyList(), sort)
            } else {
                val t = after.dateTaken.toString()
                Query(
                    "$dateTakenCol IS NOT NULL AND ($dateTakenCol < ? OR ($dateTakenCol = ? AND $idCol < ?))",
                    listOf(t, t, after.id.toString()),
                    sort,
                )
            }
        } else {
            val sort = "$idCol DESC"
            if (after.id == null) Query("$dateTakenCol IS NULL", emptyList(), sort)
            else Query("$dateTakenCol IS NULL AND $idCol < ?", listOf(after.id.toString()), sort)
        }
    }

    /**
     * 페이지를 읽은 뒤 다음 시작점. [rawCount] 는 거른 행까지 포함한 커서 행 수, [lastDateTaken]·[lastId] 는 커서의
     * 마지막 행(거른 행이어도). 끝이면 null.
     */
    fun next(after: Key?, rawCount: Int, limit: Int, lastDateTaken: Long?, lastId: Long?): Key? {
        val nullPhase = after?.nullPhase == true
        val full = rawCount >= limit && lastId != null
        return when {
            full && !nullPhase -> Key(nullPhase = false, dateTaken = lastDateTaken, id = lastId)
            full -> Key(nullPhase = true, dateTaken = null, id = lastId)
            !nullPhase -> Key.NULL_PHASE_START
            else -> null
        }
    }
}
