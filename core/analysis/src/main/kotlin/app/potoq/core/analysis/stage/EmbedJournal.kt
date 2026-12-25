package app.potoq.core.analysis.stage

import javax.inject.Inject
import javax.inject.Singleton

/**
 * 지난 후처리 뒤 새로 벡터가 생긴 사진(리뷰 M8). 중복 묶음 씨앗을 "바뀐 날짜의 모든 사진"이 아니라 이것으로 줄인다.
 * 메모리에만 둔다: 앱이 죽어 잃은 사진은 뒤에 들어온 비슷한 사진의 이웃으로 다시 잡힌다.
 */
@Singleton
class EmbedJournal @Inject constructor() {
    private val ids = LinkedHashSet<Long>()

    @Synchronized fun add(id: Long) { ids += id }

    @Synchronized fun remove(removed: Collection<Long>) { ids -= removed.toSet() }

    @Synchronized fun drain(): Set<Long> = LinkedHashSet(ids).also { ids.clear() }
}
