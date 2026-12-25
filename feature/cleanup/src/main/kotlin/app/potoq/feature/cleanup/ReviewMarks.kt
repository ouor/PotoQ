package app.potoq.feature.cleanup

import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.review.ReviewMarksBridge
import app.potoq.core.ui.review.ReviewToken
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * 검토 화면(SC-12R)에서 사용자가 바꾼 표지. 묶음 id → 남길 사진.
 * 닫았다 다시 열면 그대로, 앱을 다시 시작하면 추천대로(메모리에만 둔다).
 * 바꾸지 않은 묶음은 Core B 의 [CleanupGroup.reviewKeep] 을 쓴다.
 */
@Singleton
class ReviewMarks @Inject constructor() : ReviewMarksBridge {
    private val state = MutableStateFlow<Map<CleanupKind, Map<Long, Set<MediaRef>>>>(emptyMap())

    fun of(kind: CleanupKind): Flow<Map<Long, Set<MediaRef>>> = state.map { it[kind].orEmpty() }.distinctUntilChanged()

    fun current(kind: CleanupKind): Map<Long, Set<MediaRef>> = state.value[kind].orEmpty()

    fun set(kind: CleanupKind, groupId: Long, keep: Set<MediaRef>) =
        state.update { m -> m + (kind to (m[kind].orEmpty() + (groupId to keep))) }

    fun setAll(kind: CleanupKind, keep: Map<Long, Set<MediaRef>>) = state.update { m -> m + (kind to keep) }

    fun clear(kind: CleanupKind) = state.update { it - kind }

    // 뷰어(검토에서 길게 눌러 연 것)가 표지를 바꾸는 통로. 검토 화면이 열기 전에 그 묶음 표지를 [set] 으로 고정해 둔다.
    override fun keep(token: String): Flow<Set<MediaRef>?> {
        val (k, id) = parse(token) ?: return flowOf(null)
        return of(k).map { it[id] }.distinctUntilChanged()
    }

    override fun setKeep(token: String, ref: MediaRef, keep: Boolean) {
        val (k, id) = parse(token) ?: return
        val now = current(k)[id] ?: return
        set(k, id, if (keep) now + ref else now - ref)
    }

    private fun parse(token: String): Pair<CleanupKind, Long>? {
        val (name, id) = ReviewToken.parse(token) ?: return null
        val kind = CleanupKind.entries.firstOrNull { it.name == name } ?: return null
        return kind to id
    }
}

/** 뷰어가 [ReviewMarksBridge] 로 검토 표지를 쓴다(구현 = 같은 싱글턴 [ReviewMarks]). */
@dagger.Module
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
abstract class ReviewMarksBridgeModule {
    @dagger.Binds
    abstract fun bridge(marks: ReviewMarks): ReviewMarksBridge
}

/** 검토 화면이 지운 사진을 정리 탭으로 넘기는 결과 키(MediaRefs.encode). */
const val REVIEW_TRASHED_RESULT = "cleanup.review.trashed"

/** 이 묶음에서 지금 남길 사진: 사용자가 바꾼 표지, 없으면 추천. */
internal fun CleanupGroup.keepWith(overrides: Map<Long, Set<MediaRef>>): Set<MediaRef> = overrides[id] ?: reviewKeep
