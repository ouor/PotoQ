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
 * 검토 화면(SC-12R)에서 사용자가 바꾼 표지. **사진 단위**: 종류 → (사진 → 남김?), 바꾼 사진만 든다.
 * 분석이 묶음을 다시 만들어 묶음 id 가 바뀌거나 사진이 다른 묶음으로 옮겨 가도 사용자가 고른 것이 그대로 남고,
 * 바꾸지 않은 사진은 Core B 의 [CleanupGroup.reviewKeep] 을 따른다([keepWith]).
 * 프로세스 안에서는 이 싱글턴이 들고, 프로세스가 죽었다 살아나면 검토 화면이 SavedStateHandle 로 되살린다([restore]).
 */
@Singleton
class ReviewMarks @Inject constructor() : ReviewMarksBridge {
    private val state = MutableStateFlow<Map<CleanupKind, Map<MediaRef, Boolean>>>(emptyMap())

    fun of(kind: CleanupKind): Flow<Map<MediaRef, Boolean>> = state.map { it[kind].orEmpty() }.distinctUntilChanged()

    fun current(kind: CleanupKind): Map<MediaRef, Boolean> = state.value[kind].orEmpty()

    fun setPhoto(kind: CleanupKind, ref: MediaRef, keep: Boolean) = setMany(kind, mapOf(ref to keep))

    fun setMany(kind: CleanupKind, marks: Map<MediaRef, Boolean>) {
        if (marks.isEmpty()) return
        state.update { m -> m + (kind to (m[kind].orEmpty() + marks)) }
    }

    /** 한 사진을 원자적으로 뒤집는다(빠른 연속 탭에서도 앞의 토글이 사라지지 않게). 새 값을 돌려준다. */
    fun flip(kind: CleanupKind, ref: MediaRef, defaultKeep: Boolean): Boolean {
        var now = defaultKeep
        state.update { m ->
            val cur = m[kind].orEmpty()
            now = !(cur[ref] ?: defaultKeep)
            m + (kind to (cur + (ref to now)))
        }
        return now
    }

    /** 묶음 세부(SC-12)에서 정한 남김을 그 묶음 사진마다 적는다. */
    fun setGroup(kind: CleanupKind, group: CleanupGroup, keep: Set<MediaRef>) =
        setMany(kind, group.members.associate { it.item.ref to (it.item.ref in keep) })

    /** 프로세스가 다시 살아났을 때: 이 종류에 아무 표지도 없을 때만 되살린다. */
    fun restore(kind: CleanupKind, marks: Map<MediaRef, Boolean>) {
        if (marks.isEmpty()) return
        state.update { m -> if (m[kind].isNullOrEmpty()) m + (kind to marks) else m }
    }

    fun clear(kind: CleanupKind) {
        state.update { it - kind }
        single.update { it - kind }
        universe.update { it - kind }
        pinned.update { p -> p.filterKeys { t -> ReviewToken.parse(t)?.first != kind.name } }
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

    // 묶음 검토에서 뷰어로 넘긴 묶음(토큰 → 사진·추천). 표지 자체는 사진 단위라 묶음 id 가 바뀌어도 맞다.
    private val pinned = MutableStateFlow<Map<String, PinnedGroup>>(emptyMap())

    private data class PinnedGroup(val kind: CleanupKind, val members: List<MediaRef>, val recommended: Set<MediaRef>)

    /** 묶음 검토에서 뷰어를 열기 전. 토큰은 [ReviewToken.of](kind, group.id). */
    fun pinGroup(kind: CleanupKind, group: CleanupGroup) {
        val t = ReviewToken.of(kind.name, group.id)
        pinned.update { it + (t to PinnedGroup(kind, group.members.map { m -> m.item.ref }, group.reviewKeep)) }
    }

    // 뷰어(검토에서 길게 눌러 연 것)가 표지를 바꾸는 통로.
    override fun keep(token: String): Flow<Set<MediaRef>?> {
        val (k, _) = parse(token) ?: return flowOf(null)
        if (!k.isGrouped) {
            return combine(single, universe) { p, u ->
                val pick = p[k] ?: return@combine null
                u[k]?.keys?.filterTo(HashSet()) { !pick.isSelected(it) }
            }.distinctUntilChanged()
        }
        return combine(state, pinned) { m, p ->
            val g = p[token] ?: return@combine null
            val ov = m[k].orEmpty()
            g.members.filterTo(LinkedHashSet()) { ov[it] ?: (it in g.recommended) }
        }.distinctUntilChanged()
    }

    override fun setKeep(token: String, ref: MediaRef, keep: Boolean) {
        val (k, _) = parse(token) ?: return
        if (!k.isGrouped) {
            // 선택됨 = 지울 사진. 바라는 상태와 다를 때만 뒤집는다(용량은 고정해 둔 범위에서).
            val pick = single.value[k] ?: return
            if (pick.isSelected(ref) == keep) setPick(k, pick.toggle(ref, universe.value[k]?.get(ref) ?: 0L))
            return
        }
        setPhoto(k, ref, keep)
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

/** 이 묶음에서 지금 남길 사진: 사진마다 사용자가 바꾼 표지, 없으면 추천([CleanupGroup.reviewKeep]). */
internal fun CleanupGroup.keepWith(overrides: Map<MediaRef, Boolean>): Set<MediaRef> {
    val recommended = reviewKeep
    return members.mapNotNullTo(LinkedHashSet()) { m -> m.item.ref.takeIf { overrides[it] ?: (it in recommended) } }
}

/** SavedStateHandle 에 넣는 꼴: 남김 / 지움 두 목록(MediaRefs.encode). */
internal fun Map<MediaRef, Boolean>.encodeMarks(): Pair<String, String> =
    app.potoq.core.model.MediaRefs.encode(filterValues { it }.keys.toList()) to
        app.potoq.core.model.MediaRefs.encode(filterValues { !it }.keys.toList())

internal fun decodeMarks(keep: String?, discard: String?): Map<MediaRef, Boolean> =
    keep?.let { app.potoq.core.model.MediaRefs.decode(it) }.orEmpty().associateWith { true } +
        discard?.let { app.potoq.core.model.MediaRefs.decode(it) }.orEmpty().associateWith { false }

/** 한 묶음짜리 검토의 토큰 묶음 id(묶음이 없으므로 0). */
internal const val SINGLE_REVIEW_ID = 0L
