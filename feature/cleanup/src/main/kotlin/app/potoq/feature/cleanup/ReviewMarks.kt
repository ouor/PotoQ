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
import kotlinx.coroutines.flow.combine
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

    fun clear(kind: CleanupKind) {
        state.update { it - kind }
        single.update { it - kind }
        universe.update { it - kind }
    }

    // 한 묶음짜리 검토(흐림·오래된 캡처) 표지. 후보가 수만 장이어도 [CandidatePick] 은 바꾼 것만 든다.
    private val single = MutableStateFlow<Map<CleanupKind, CandidatePick>>(emptyMap())

    // 뷰어로 넘긴 사진(ref → 용량). 뷰어가 남길 사진 집합을 묻거나 표지를 바꿀 때 이 범위 안에서만 계산한다.
    private val universe = MutableStateFlow<Map<CleanupKind, Map<MediaRef, Long>>>(emptyMap())

    fun pick(kind: CleanupKind, initial: CandidatePick): Flow<CandidatePick> =
        single.map { it[kind] ?: initial }.distinctUntilChanged()

    fun currentPick(kind: CleanupKind): CandidatePick? = single.value[kind]

    fun setPick(kind: CleanupKind, pick: CandidatePick) = single.update { it + (kind to pick) }

    /** 한 묶음짜리 검토에서 뷰어를 열기 전: 넘기는 사진과 지금 표지를 고정한다. */
    fun pinSingle(kind: CleanupKind, sizes: Map<MediaRef, Long>, now: CandidatePick) {
        universe.update { it + (kind to sizes) }
        if (single.value[kind] == null) setPick(kind, now)
    }

    // 뷰어(검토에서 길게 눌러 연 것)가 표지를 바꾸는 통로. 검토 화면이 열기 전에 그 묶음 표지를 [set] 으로 고정해 둔다.
    override fun keep(token: String): Flow<Set<MediaRef>?> {
        val (k, id) = parse(token) ?: return flowOf(null)
        if (!k.isGrouped) {
            return combine(single, universe) { p, u ->
                val pick = p[k] ?: return@combine null
                u[k]?.keys?.filterTo(HashSet()) { !pick.isSelected(it) }
            }.distinctUntilChanged()
        }
        return of(k).map { it[id] }.distinctUntilChanged()
    }

    override fun setKeep(token: String, ref: MediaRef, keep: Boolean) {
        val (k, id) = parse(token) ?: return
        if (!k.isGrouped) {
            // 선택됨 = 지울 사진. 바라는 상태와 다를 때만 뒤집는다(용량은 고정해 둔 범위에서).
            val pick = single.value[k] ?: return
            if (pick.isSelected(ref) == keep) setPick(k, pick.toggle(ref, universe.value[k]?.get(ref) ?: 0L))
            return
        }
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

/** 한 묶음짜리 검토의 토큰 묶음 id(묶음이 없으므로 0). */
internal const val SINGLE_REVIEW_ID = 0L
