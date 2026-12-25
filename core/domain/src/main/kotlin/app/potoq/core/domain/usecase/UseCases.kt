package app.potoq.core.domain.usecase

import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.DeletionWarnings
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaRef
import app.potoq.core.model.ShareSession
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * 지우기 전 경고 → 사용자 선택 → 휴지통(O-09, A-09).
 *
 * ```
 * when (val step = trashWithWarnings.check(refs)) {
 *     is TrashPlan.Ready -> handle(trashWithWarnings.execute(step.refs, TrashChoice.ALL))
 *     is TrashPlan.NeedsChoice -> showWarning(step.warnings) // 사용자가 고르면 execute(step.refs, choice)
 * }
 * ```
 */
class TrashWithWarningsUseCase @Inject constructor(private val actions: MediaActions) {

    suspend fun check(refs: Collection<MediaRef>): TrashPlan {
        val list = refs.distinct()
        val warnings = actions.deletionWarnings(list)
        // RAW+JPEG 짝이 남으면(2B-18) 경고가 없어도 시트에서 [짝도 같이 휴지통으로] 를 고를 수 있게 한다.
        return if (warnings.hasWarnings || warnings.hasRawPairs) TrashPlan.NeedsChoice(list, warnings) else TrashPlan.Ready(list)
    }

    /**
     * [TrashChoice.SKIP_FLAGGED] 로 다 빠지면 아무것도 하지 않고 Done.
     * [withPairs] 면 [DeletionWarnings.rawPairs] 의 짝을 더한다(중복 없이, 2B-18). 짝은 경고 대상인지와 상관없이 더한다.
     */
    suspend fun execute(
        refs: List<MediaRef>,
        choice: TrashChoice,
        warnings: DeletionWarnings? = null,
        withPairs: Boolean = false,
    ): ActionResult {
        val w = if (choice == TrashChoice.SKIP_FLAGGED || withPairs) warnings ?: actions.deletionWarnings(refs) else warnings
        val base = when (choice) {
            TrashChoice.ALL -> refs
            TrashChoice.SKIP_FLAGGED -> refs.filterNot { it in w!!.flagged }
        }
        val target = if (withPairs) (base + w!!.rawPairs.map { it.pair }).distinct() else base
        return if (target.isEmpty()) ActionResult.Done else actions.trash(target)
    }
}

sealed interface TrashPlan {
    val refs: List<MediaRef>

    data class Ready(override val refs: List<MediaRef>) : TrashPlan
    data class NeedsChoice(override val refs: List<MediaRef>, val warnings: DeletionWarnings) : TrashPlan
}

/** "그래도 휴지통으로" / "빼고 진행". */
enum class TrashChoice { ALL, SKIP_FLAGGED }

/** 바구니·선택 막대 공유 공통(B-03, B-04). [stripLocation] 이 null 이면 설정 기본값. */
class ShareUseCase @Inject constructor(
    private val basket: BasketRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(refs: List<MediaRef>, stripLocation: Boolean? = null): ShareSession {
        require(refs.isNotEmpty()) { "nothing to share" }
        val strip = stripLocation ?: settings.settings().first().stripLocationByDefault
        return basket.prepareShare(refs, strip)
    }
}

/** 날짜 머리글 원 → 그날 전체 선택(L-04). 이미 다 선택돼 있으면 그날 선택을 푼다. */
class SelectAllInDayUseCase @Inject constructor(private val library: LibraryRepository) {
    suspend operator fun invoke(filter: MediaFilter, dayKey: Int, current: Set<MediaRef>): Set<MediaRef> {
        val day = library.refsInDay(filter, dayKey)
        return if (current.containsAll(day)) current - day.toSet() else current + day
    }
}

/** 앨범 현재 조건(기간 칩 포함) 전체를 바구니에(SC-08 "전체 담기"). 담은 수. */
class AddAllToBasketUseCase @Inject constructor(
    private val albums: AlbumRepository,
    private val basket: BasketRepository,
) {
    suspend operator fun invoke(album: AlbumId, filter: MediaFilter): Int {
        val refs = albums.refs(album, filter)
        basket.add(refs)
        return refs.size
    }
}
