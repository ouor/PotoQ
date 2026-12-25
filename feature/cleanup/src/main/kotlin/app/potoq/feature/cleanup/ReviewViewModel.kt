package app.potoq.feature.cleanup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.common.diag.UsageLog
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.usecase.TrashChoice
import app.potoq.core.domain.usecase.TrashPlan
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupReview
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.selection.SelectionActions
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.lifecycle.SavedStateHandle

/** 검토 화면 한 묶음: 남길 사진과 이 묶음에서 지울 장수·용량(머리글 숫자). */
data class ReviewBundle(val group: CleanupGroup, val keep: Set<MediaRef>) {
    val discard: List<MediaRef> = group.members.filter { it.item.ref !in keep }.map { it.item.ref }
    val discardBytes: Long = group.members.filter { it.item.ref !in keep }.sumOf { it.item.sizeBytes }
}

/** 화면 전체: 부제목("93묶음 · 1,284장")과 하단 버튼("1,191장 휴지통으로 · 4.2GB") 숫자. */
data class ReviewState(val kind: CleanupKind, val bundles: List<ReviewBundle>) {
    val discard: List<MediaRef> = bundles.flatMap { it.discard }
    val discardBytes: Long = bundles.sumOf { it.discardBytes }

    companion object {
        fun of(review: CleanupReview, overrides: Map<MediaRef, Boolean>) =
            ReviewState(review.kind, review.bundles.map { g -> ReviewBundle(g, g.keepWith(overrides)) })
    }
}

/**
 * SC-12R 정리 검토(S2-10, S2-11). 무엇을 미리 남길지는 Core B([CleanupGroup.reviewKeep]),
 * 사용자가 바꾼 표지는 [ReviewMarks]. 실행은 [CleanupRepository.trashReview] 한 번(시스템 확인도 한 번).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReviewViewModel @Inject constructor(
    private val cleanup: CleanupRepository,
    private val marks: ReviewMarks,
    private val trashWithWarnings: TrashWithWarningsUseCase,
    val selectionActions: SelectionActions,
    private val usage: UsageLog,
    private val saved: SavedStateHandle,
) : ViewModel() {

    init {
        selectionActions.attach(viewModelScope)
        usage.screen("CleanupReview")
    }

    private val kind = MutableStateFlow<CleanupKind?>(null)

    val state: StateFlow<ReviewState?> = kind.filterNotNull().flatMapLatest { k ->
        // 첫 화면 1초 목표(5천 장): 첫 방출까지 걸린 시간을 남긴다.
        val started = System.currentTimeMillis()
        var timed = false
        combine(
            cleanup.review(k).onEach {
                if (!timed) {
                    timed = true
                    usage.timing("cleanup_review_first", System.currentTimeMillis() - started)
                }
            },
            marks.of(k),
        ) { r, overrides -> ReviewState.of(r, overrides) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun start(k: CleanupKind) {
        if (kind.value != null) return
        // 프로세스가 죽었다 살아났으면 싱글턴은 비어 있다: 이 화면이 적어 둔 표지로 되살린다.
        marks.restore(k, decodeMarks(saved[SAVED_KEEP], saved[SAVED_DISCARD]))
        kind.value = k
        viewModelScope.launch {
            marks.of(k).collect { m ->
                val (keep, discard) = m.encodeMarks()
                saved[SAVED_KEEP] = keep
                saved[SAVED_DISCARD] = discard
            }
        }
    }

    // 2B-04: 화면에 절반 이상 보인 묶음. 버튼 위 "93묶음 중 12묶음 봄" 숫자. 프로세스가 죽어도 남는다.
    private val seenIds = MutableStateFlow(saved.get<LongArray>(SAVED_SEEN)?.toSet().orEmpty())

    /** 본 묶음 수(지금 있는 묶음 중). 다 봤으면 화면은 줄을 숨긴다. */
    val seenCount: StateFlow<Int> = combine(state, seenIds) { s, seen -> s?.bundles?.count { it.group.id in seen } ?: 0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun markSeen(ids: Collection<Long>) {
        val now = seenIds.value
        if (now.containsAll(ids)) return
        val next = now + ids
        seenIds.value = next
        saved[SAVED_SEEN] = next.toLongArray()
    }

    /** 사진 탭: 남김 ↔ 지울 사진. 지금 표지(싱글턴)를 원자적으로 뒤집으므로 빠른 연속 탭도 잃지 않는다. */
    fun toggle(bundle: ReviewBundle, ref: MediaRef) {
        val k = kind.value ?: return
        val keep = marks.flip(k, ref, defaultKeep = ref in bundle.group.reviewKeep)
        usage.action(if (keep) "review_keep" else "review_discard")
    }

    /** 뷰어로 가기 전: 그 묶음을 고정한다(뷰어는 표지를 사진 단위로 [ReviewMarks] 에 쓴다). */
    fun pin(bundle: ReviewBundle) {
        val k = kind.value ?: return
        marks.pinGroup(k, bundle.group)
    }

    /** 더보기 › 모두 남기기. */
    fun keepAll() {
        val s = state.value ?: return
        marks.setMany(s.kind, s.bundles.flatMap { b -> b.group.members.map { it.item.ref to true } }.toMap())
        usage.action("review_keep_all")
    }

    /** 더보기 › 추천대로 되돌리기. */
    fun resetToRecommended() {
        val k = kind.value ?: return
        marks.clear(k)
        usage.action("review_reset")
    }

    /**
     * 하단 버튼. 지울 사진이 없으면 [onNothing](닫기). 있으면 한 번에 휴지통으로 보내고,
     * 끝나면(시스템 확인을 거쳤으면 승인 뒤) 표지를 비운다. 화면은 SelectionEffects 의 onTrashed 로 닫힌다.
     */
    private val _warning = MutableStateFlow<TrashPlan.NeedsChoice?>(null)

    /** 지울 사진에 내 앨범 사진이 섞였을 때만 뜨는 경고 시트(S2-12). 즐겨찾기·삭제 방지는 처음부터 검토에 없다. */
    val warning: StateFlow<TrashPlan.NeedsChoice?> = _warning

    fun apply(onNothing: () -> Unit) {
        val s = state.value ?: return
        val discard = s.discard
        if (discard.isEmpty()) {
            onNothing()
            return
        }
        viewModelScope.launch {
            val albumPhotos = s.bundles.any { b -> b.group.members.any { it.inUserAlbum && it.item.ref !in b.keep } }
            val plan = if (albumPhotos) trashWithWarnings.check(discard) else null
            // RAW 짝만 걸린 경우는 묻지 않는다: 검토 실행(trashReview)은 묶음 사진만 보낸다(짝 함께 지우기는 선택 막대에서, 2B-18).
            if (plan is TrashPlan.NeedsChoice && plan.warnings.hasWarnings) _warning.value = plan else run(s.kind, discard)
        }
    }

    fun resolveWarning(choice: TrashChoice?) {
        val plan = _warning.value ?: return
        _warning.value = null
        val k = kind.value ?: return
        when (choice) {
            null -> Unit
            TrashChoice.ALL -> run(k, plan.refs)
            TrashChoice.SKIP_FLAGGED -> {
                val flagged = plan.warnings.flagged
                val rest = plan.refs.filterNot { it in flagged }
                // 뺀 앨범 사진은 남길 사진 표지로 돌린다(다시 열면 그대로).
                marks.setMany(k, flagged.associateWith { true })
                if (rest.isNotEmpty()) run(k, rest)
            }
        }
    }

    private fun run(k: CleanupKind, discard: List<MediaRef>) {
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            // 스낵바 수와 되돌리기는 실제로 휴지통에 간 사진 기준(표지 수가 아니다).
            val applied = cleanup.trashReview(k, discard)
            selectionActions.handleResult(applied.result, applied.trashed) {
                marks.clear(k)
                usage.action("review_apply", applied.trashed.size, System.currentTimeMillis() - started)
            }
        }
    }
}

private const val SAVED_KEEP = "review.marks.keep"
private const val SAVED_DISCARD = "review.marks.discard"
private const val SAVED_SEEN = "review.seen"
