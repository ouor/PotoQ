package app.potoq.feature.cleanup

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.PermissionCard
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.permission.rememberMediaPermissionRequester
import app.potoq.core.ui.R as UiR

/** SCREENS 2.2 거부: 사진 탭과 같은 EmptyState(두 번 거부되면 [설정 열기]). */
@Composable
internal fun NoMediaAccess(onResult: () -> Unit) {
    val permission = rememberMediaPermissionRequester(onResult)
    EmptyState(
        icon = PotoqIcons.NoPermission,
        title = stringResource(UiR.string.ui_no_permission),
        actionLabel = stringResource(if (permission.shouldOpenSettings) UiR.string.ui_open_settings else UiR.string.ui_allow_access),
        onAction = permission::request,
    )
}

/** SCREENS 2.2 선택한 사진만: 사진 탭과 같은 한 줄 카드 "24장만 표시 중 [모든 사진 허용]". */
@Composable
internal fun PartialMediaAccessCard(count: Int, onResult: () -> Unit, modifier: Modifier = Modifier) {
    val permission = rememberMediaPermissionRequester(onResult)
    PermissionCard(
        text = stringResource(UiR.string.ui_partial_count, PotoqFormat.photos(count)),
        actionLabel = stringResource(UiR.string.ui_allow_all),
        onAction = permission::request,
        modifier = modifier,
    )
}
