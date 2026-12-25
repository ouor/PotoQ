package app.potoq.core.ui.selection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.SheetPrimaryButton
import app.potoq.core.designsystem.component.SheetSecondaryButton
import app.potoq.core.designsystem.component.SheetTextButton
import app.potoq.core.designsystem.component.showUndo
import app.potoq.core.common.diag.UsageLog
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.usecase.ShareUseCase
import app.potoq.core.domain.usecase.TrashChoice
import app.potoq.core.domain.usecase.TrashPlan
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PlatformRequest
import app.potoq.core.ui.R
import app.potoq.core.ui.album.AlbumPickerSheet
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.common.PlatformConfirmationEffect
import app.potoq.core.ui.common.message
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.rememberPlatformRequestLauncher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 선택 동작 결과로 화면이 한 번 보여줄 것. */
sealed interface SelectionEvent {
    /** 휴지통으로 옮김 → 되돌리기 스낵바. */
    data class Trashed(val refs: List<MediaRef>) : SelectionEvent
    data class Failed(val reason: FailReason) : SelectionEvent
    data class Launch(val request: PlatformRequest) : SelectionEvent
    data class Message(val text: String) : SelectionEvent
    /** 동작이 끝나 선택을 풀어도 된다. */
    data object Done : SelectionEvent
}

/**
 * 선택 막대 공통 동작(바구니·공유·삭제(지우기 전 경고)·즐겨찾기·앨범에·되돌리기·시스템 확인).
 * ViewModel 은 이것을 주입받아 [attach] 하고(ViewModel 마다 새 인스턴스), 화면은 [SelectionEffects] 한 줄로 처리한다.
 * 성공 판정은 [ActionResult.Done] 하나뿐이다: 시스템 확인을 기다리는 동안([ActionResult.NeedsUserConfirmation])은 아직 아무것도 끝나지 않았다.
 */
class SelectionActions @Inject constructor(
    private val basket: BasketRepository,
    private val actions: MediaActions,
    private val albums: AlbumRepository,
    private val trashWithWarnings: TrashWithWarningsUseCase,
    private val shareUseCase: ShareUseCase,
    /** 사용 기록(ADR-0012, 디버그만 저장). 동작 이름과 장수만, 경로·이름 없음. */
    private val usage: UsageLog,
) {
    private lateinit var scope: CoroutineScope

    fun attach(scope: CoroutineScope) {
        this.scope = scope
    }

    private val _warning = MutableStateFlow<TrashPlan.NeedsChoice?>(null)
    val warning: StateFlow<TrashPlan.NeedsChoice?> = _warning

    private val _pending = MutableStateFlow<ActionResult.NeedsUserConfirmation?>(null)
    val pending: StateFlow<ActionResult.NeedsUserConfirmation?> = _pending

    /** "앨범에" 시트를 띄울 대상. */
    private val _albumTarget = MutableStateFlow<List<MediaRef>?>(null)
    val albumTarget: StateFlow<List<MediaRef>?> = _albumTarget

    val userAlbums: Flow<List<AlbumSummary>> = albums.albums().map { it.userAlbums }

    private val events = Channel<SelectionEvent>(Channel.BUFFERED)
    val eventFlow: Flow<SelectionEvent> = events.receiveAsFlow()

    private var pendingTrash: List<MediaRef>? = null

    /** 지금 진행 중인 동작이 정말 끝났을 때(Done) 한 번 부를 것. 거절·실패면 버린다. */
    private var pendingSuccess: (suspend () -> Unit)? = null

    fun addToBasket(refs: Collection<MediaRef>) = scope.launch {
        basket.add(refs)
        usage.action("basket_add", refs.size)
        events.send(SelectionEvent.Done)
    }

    fun share(refs: List<MediaRef>, stripLocation: Boolean? = null) = scope.launch {
        if (refs.isEmpty()) return@launch
        usage.action(if (stripLocation == true) "share_strip_location" else "share", refs.size)
        events.send(SelectionEvent.Launch(shareUseCase(refs, stripLocation).request))
    }

    /** [onSuccess] 는 정말 휴지통으로 옮겨졌을 때(Done)만 불린다. */
    fun delete(refs: List<MediaRef>, onSuccess: (suspend () -> Unit)? = null) = scope.launch {
        pendingSuccess = onSuccess
        when (val plan = trashWithWarnings.check(refs)) {
            is TrashPlan.Ready -> trash(plan.refs, TrashChoice.ALL, null)
            is TrashPlan.NeedsChoice -> _warning.value = plan
        }
    }

    /** [withPairs]: 시트의 [짝도 같이 휴지통으로](2B-18) — 선택 밖 RAW+JPEG 짝을 더해 지운다. */
    fun resolveWarning(choice: TrashChoice?, withPairs: Boolean = false) = scope.launch {
        val plan = _warning.value ?: return@launch
        _warning.value = null
        if (choice != null) trash(plan.refs, choice, plan, withPairs) else pendingSuccess = null
    }

    private suspend fun trash(refs: List<MediaRef>, choice: TrashChoice, plan: TrashPlan.NeedsChoice?, withPairs: Boolean = false) {
        val base = if (choice == TrashChoice.SKIP_FLAGGED && plan != null) refs.filterNot { it in plan.warnings.flagged } else refs
        val pairs = if (withPairs && plan != null) plan.warnings.rawPairs.map { it.pair } else emptyList()
        // 되돌리기 대상 = 실제로 보내는 사진(짝 포함). execute 와 같은 규칙(중복 없이).
        pendingTrash = (base + pairs).distinct()
        if (withPairs) usage.action("trash_with_raw_pairs", pairs.size)
        handle(trashWithWarnings.execute(refs, choice, plan?.warnings, withPairs))
    }

    fun favorite(refs: List<MediaRef>, on: Boolean = true) = scope.launch {
        pendingTrash = null
        pendingSuccess = null
        usage.action(if (on) "favorite" else "unfavorite", refs.size)
        handle(actions.setFavorite(refs, on))
    }

    fun pickAlbum(refs: List<MediaRef>) {
        _albumTarget.value = refs
    }

    fun dismissAlbum() {
        _albumTarget.value = null
    }

    fun addToAlbum(album: AlbumSummary) = scope.launch {
        val refs = _albumTarget.value ?: return@launch
        _albumTarget.value = null
        val id = (album.id as? AlbumId.Stored)?.id ?: return@launch
        albums.add(id, refs)
        usage.action("album_add", refs.size)
        events.send(SelectionEvent.Done)
    }

    fun createAlbum(name: String) = scope.launch {
        val refs = _albumTarget.value ?: return@launch
        _albumTarget.value = null
        albums.create(name, refs)
        usage.action("album_create", refs.size)
        events.send(SelectionEvent.Done)
    }

    fun undoTrash(refs: List<MediaRef>) = scope.launch {
        pendingTrash = null
        pendingSuccess = null
        usage.action("trash_undo", refs.size)
        handle(actions.restore(refs))
    }

    fun onConfirmed(granted: Boolean) = scope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        handle(actions.complete(p.token, granted))
    }

    /**
     * 다른 동작(정리 apply 등)의 결과도 같은 처리로. [trashed] 는 성공 시 되돌리기 대상.
     * [onSuccess] 는 Done 일 때만(시스템 확인이 필요하면 승인된 뒤에) 한 번 불린다.
     */
    fun handleResult(result: ActionResult, trashed: List<MediaRef>?, onSuccess: (suspend () -> Unit)? = null) = scope.launch {
        pendingTrash = trashed
        pendingSuccess = onSuccess
        handle(result)
    }

    private suspend fun handle(result: ActionResult) {
        when (result) {
            ActionResult.Done -> {
                val success = pendingSuccess
                pendingSuccess = null
                success?.invoke()
                pendingTrash?.let {
                    usage.action("trash", it.size)
                    events.send(SelectionEvent.Trashed(it))
                }
                pendingTrash = null
                events.send(SelectionEvent.Done)
            }
            is ActionResult.NeedsUserConfirmation -> _pending.value = result
            is ActionResult.Failed -> {
                pendingTrash = null
                pendingSuccess = null
                if (result.reason == FailReason.USER_CANCELLED) {
                    usage.action("confirm_cancelled")
                } else {
                    usage.error("selection", result.reason.name)
                    events.send(SelectionEvent.Failed(result.reason))
                }
            }
        }
    }
}

/**
 * [SelectionActions] 의 화면 쪽: 시스템 확인, 공유 선택기, 되돌리기 스낵바, 지우기 전 경고 시트, 앨범 고르기 시트.
 * [onDone] 은 동작이 끝나 선택을 풀 때.
 */
@Composable
fun SelectionEffects(
    controller: SelectionActions,
    onDone: () -> Unit,
    onTrashed: (List<MediaRef>) -> Unit = {},
    /** false 면 되돌리기 스낵바를 이 화면에서 띄우지 않는다(지운 뒤 바로 닫히는 화면: 받는 화면이 띄운다). */
    undoSnackbar: Boolean = true,
) {
    val chrome = LocalAppChrome.current
    val warning by controller.warning.collectAsState()
    val pending by controller.pending.collectAsState()
    val albumTarget by controller.albumTarget.collectAsState()
    val done by rememberUpdatedState(onDone)
    val trashedCb by rememberUpdatedState(onTrashed)
    val launcher = rememberPlatformRequestLauncher { }
    PlatformConfirmationEffect(pending) { controller.onConfirmed(it) }

    val trashedFmt = stringResource(R.string.sel_trashed, "%s")
    val undoLabel = stringResource(R.string.sel_undo)
    LaunchedEffect(controller) {
        controller.eventFlow.collect { event ->
            when (event) {
                is SelectionEvent.Trashed -> {
                    trashedCb(event.refs)
                    if (undoSnackbar) launch {
                        if (chrome.snackbar.showUndo(trashedFmt.format(PotoqFormat.photos(event.refs.size)), undoLabel)) {
                            controller.undoTrash(event.refs)
                        }
                    }
                }
                is SelectionEvent.Failed -> launch { chrome.snackbar.showSnackbar(event.reason.message()) }
                is SelectionEvent.Message -> launch { chrome.snackbar.showSnackbar(event.text) }
                is SelectionEvent.Launch -> launcher.launch(event.request)
                SelectionEvent.Done -> done()
            }
        }
    }

    warning?.let { plan -> TrashWarningSheet(plan, allowPairs = true) { choice, withPairs -> controller.resolveWarning(choice, withPairs) } }

    albumTarget?.let { refs ->
        val albums by controller.userAlbums.collectAsState(emptyList())
        AlbumPickerSheet(
            title = stringResource(R.string.sel_albums_to, PotoqFormat.photos(refs.size)),
            albums = albums,
            onPick = controller::addToAlbum,
            onCreate = controller::createAlbum,
            onDismiss = controller::dismissAlbum,
        )
    }
}

/**
 * 지우기 전 경고 시트(SC-12 `sc12-warning`): "챙긴 사진 3장 포함" + 내역 + [3장 빼고 12장 휴지통으로](Filled) / [15장 모두 휴지통으로].
 * 정리 고르기도 같은 시트를 쓴다.
 */
@Composable
fun TrashWarningSheet(plan: TrashPlan.NeedsChoice, onChoice: (TrashChoice?) -> Unit) =
    TrashWarningSheet(plan, allowPairs = false) { choice, _ -> onChoice(choice) }

/**
 * [allowPairs] 면 RAW+JPEG 짝(2B-18)을 보여 준다: "RAW 짝 1장 포함" + [짝도 같이 휴지통으로].
 * 걸린 사진이 없고 짝만 있으면 짝이 제목이 되고, 고르는 버튼이 두 개([N장 휴지통으로] / [짝도 같이 휴지통으로]).
 */
@Composable
fun TrashWarningSheet(plan: TrashPlan.NeedsChoice, allowPairs: Boolean, onChoice: (TrashChoice?, withPairs: Boolean) -> Unit) {
    val w = plan.warnings
    val flagged = w.flagged.size
    val rest = plan.refs.size - flagged
    val pairs = if (allowPairs) w.rawPairs.map { it.pair }.distinct().size else 0
    var withPairs by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (flagged == 0 && pairs > 0) {
        ConfirmSheet(
            title = stringResource(R.string.sel_raw_pairs, PotoqFormat.photos(pairs)),
            onDismissRequest = { onChoice(null, false) },
        ) {
            SheetPrimaryButton(stringResource(R.string.sel_trash_n, PotoqFormat.photos(plan.refs.size)), { onChoice(TrashChoice.ALL, false) })
            SheetSecondaryButton(stringResource(R.string.sel_raw_with_pairs), { onChoice(TrashChoice.ALL, true) })
            SheetTextButton(stringResource(R.string.sel_cancel), { onChoice(null, false) })
        }
        return
    }
    ConfirmSheet(
        title = stringResource(R.string.sel_warn_title, PotoqFormat.photos(flagged)),
        onDismissRequest = { onChoice(null, false) },
        body = {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (w.photos.isNotEmpty()) {
                    // S2-12: 걸린 사진 썸네일 + 이유별 줄(앨범은 이름으로). 이름은 가운데 말줄임, 장수는 따로(3.5).
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        items(w.photos.size, key = { "${w.photos[it].ref.kind}:${w.photos[it].ref.id}" }) { i ->
                            app.potoq.core.ui.image.MediaThumbnail(
                                w.photos[i].ref,
                                Modifier.size(56.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)),
                            )
                        }
                    }
                    warnLines(w.photos).forEach { (label, count) -> WarnLine(label, count) }
                } else {
                    val lines = buildList {
                        if (w.favoriteCount > 0) add(stringResource(R.string.sel_warn_favorite, PotoqFormat.photos(w.favoriteCount)))
                        if (w.inUserAlbumCount > 0) add(stringResource(R.string.sel_warn_album, PotoqFormat.photos(w.inUserAlbumCount)))
                        if (w.protectedCount > 0) add(stringResource(R.string.sel_warn_protected, PotoqFormat.photos(w.protectedCount)))
                    }
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                }
                if (pairs > 0) {
                    // 2B-18: 짝 줄 + 선택(체크하면 아래 어느 버튼이든 짝도 함께).
                    Text(stringResource(R.string.sel_raw_pairs, PotoqFormat.photos(pairs)), style = MaterialTheme.typography.bodyLarge)
                    androidx.compose.foundation.layout.Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = withPairs, role = androidx.compose.ui.semantics.Role.Checkbox) { withPairs = it }
                            .heightIn(min = 48.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Checkbox(checked = withPairs, onCheckedChange = null)
                        Text(stringResource(R.string.sel_raw_with_pairs), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
    ) {
        if (rest > 0) {
            SheetPrimaryButton(
                stringResource(R.string.sel_warn_skip, PotoqFormat.photos(flagged), PotoqFormat.photos(rest)),
                { onChoice(TrashChoice.SKIP_FLAGGED, withPairs) },
            )
        }
        SheetSecondaryButton(stringResource(R.string.sel_warn_all, PotoqFormat.photos(plan.refs.size)), { onChoice(TrashChoice.ALL, withPairs) })
        SheetTextButton(stringResource(R.string.sel_cancel), { onChoice(null, false) })
    }
}

/** 경고 줄: 즐겨찾기 N장, 그다음 앨범마다(내 앨범 이름순 → 보호 앨범·폴더, Core B 순서) 이름 + 장수. 앨범은 3곳까지. */
@Composable
private fun warnLines(photos: List<app.potoq.core.model.FlaggedPhoto>): List<Pair<String, Int>> {
    val favorite = photos.count { it.isFavorite }
    val albums = LinkedHashMap<app.potoq.core.model.WarnedAlbum, Int>()
    photos.forEach { p -> p.albums.forEach { a -> albums[a] = (albums[a] ?: 0) + 1 } }
    val shown = albums.entries.take(MAX_ALBUM_LINES)
    val rest = albums.size - shown.size
    return buildList {
        if (favorite > 0) add(stringResource(R.string.sel_warn_favorite_label) to favorite)
        shown.forEach { (a, n) ->
            add(stringResource(if (a.isProtected) R.string.sel_warn_protected_named else R.string.sel_warn_album_named, a.name) to n)
        }
        if (rest > 0) add(stringResource(R.string.sel_warn_more_albums, rest) to -1)
    }
}

@Composable
private fun WarnLine(label: String, count: Int) {
    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (count >= 0) {
            Text(" " + PotoqFormat.photos(count), style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false)
        }
    }
}

private const val MAX_ALBUM_LINES = 3
