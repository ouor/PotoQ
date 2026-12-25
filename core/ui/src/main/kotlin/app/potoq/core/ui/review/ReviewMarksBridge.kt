package app.potoq.core.ui.review

import app.potoq.core.model.MediaRef
import kotlinx.coroutines.flow.Flow

/**
 * 정리 검토(SC-12R) 표지를 뷰어에서 바꾸는 통로. feature 끼리는 서로 모르므로 여기 인터페이스만 두고,
 * 구현(`ReviewMarks`)은 `:feature:cleanup` 이 Hilt 로 묶는다. [token] = [ReviewToken.of] (`ViewerKey.review`).
 * 메모리에만 있다(검토 화면 규칙과 같다): 저장하지 않는다.
 */
interface ReviewMarksBridge {
    /** 그 묶음에서 남길 사진. 모르는 묶음이면 null. */
    fun keep(token: String): Flow<Set<MediaRef>?>

    fun setKeep(token: String, ref: MediaRef, keep: Boolean)
}

/** `"<CleanupKind.name>:<groupId>"`. */
object ReviewToken {
    fun of(kind: String, groupId: Long): String = "$kind:$groupId"

    fun parse(token: String): Pair<String, Long>? {
        val kind = token.substringBefore(':', "")
        val id = token.substringAfter(':', "").toLongOrNull() ?: return null
        return if (kind.isEmpty()) null else kind to id
    }
}
