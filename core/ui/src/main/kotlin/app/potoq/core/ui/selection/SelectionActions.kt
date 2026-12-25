package app.potoq.core.ui.selection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

    fun resolveWarning(choice: TrashChoice?) = scope.launch {
        val plan = _warning.value ?: return@launch
        _warning.value = null
        if (choice != null) trash(plan.refs, choice, plan) else pendingSuccess = null
    }

    private suspend fun trash(refs: List<MediaRef>, choice: TrashChoice, plan: TrashPlan.NeedsChoice?) {
        pendingTrash = if (choice == TrashChoice.SKIP_FLAGGED && plan != null) refs.filterNot { it in plan.warnings.flagged } else refs
        handle(trashWithWarnings.execute(refs, choice, plan?.warnings))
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

    warning?.let { plan -> TrashWarningSheet(plan, controller::resolveWarning) }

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
fun TrashWarningSheet(plan: TrashPlan.NeedsChoice, onChoice: (TrashChoice?) -> Unit) {
    val w = plan.warnings
    val flagged = w.flagged.size
    val rest = plan.refs.size - flagged
    ConfirmSheet(
        title = stringResource(R.string.sel_warn_title, PotoqFormat.photos(flagged)),
        onDismissRequest = { onChoice(null) },
        body = {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val lines = buildList {
                    if (w.favoriteCount > 0) add(stringResource(R.string.sel_warn_favorite, PotoqFormat.photos(w.favoriteCount)))
                    if (w.inUserAlbumCount > 0) add(stringResource(R.string.sel_warn_album, PotoqFormat.photos(w.inUserAlbumCount)))
                    if (w.protectedCount > 0) add(stringResource(R.string.sel_warn_protected, PotoqFormat.photos(w.protectedCount)))
                }
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
        },
    ) {
        if (rest > 0) {
            SheetPrimaryButton(
                stringResource(R.string.sel_warn_skip, PotoqFormat.photos(flagged), PotoqFormat.photos(rest)),
                { onChoice(TrashChoice.SKIP_FLAGGED) },
            )
        }
        SheetSecondaryButton(stringResource(R.string.sel_warn_all, PotoqFormat.photos(plan.refs.size)), { onChoice(TrashChoice.ALL) })
        SheetTextButton(stringResource(R.string.sel_cancel), { onChoice(null) })
    }
}
