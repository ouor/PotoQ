package app.potoq.feature.onboarding

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.FactChip
import app.potoq.core.designsystem.component.OnboardingPage
import app.potoq.core.designsystem.component.SheetPrimaryButton
import app.potoq.core.designsystem.component.SheetSecondaryButton
import app.potoq.core.designsystem.component.SyntheticPhoto
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.ModelRequirements
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.permission.rememberMediaPermissionRequester
import app.potoq.core.ui.permission.rememberNotificationPermissionThen

/**
 * SC-00 첫 실행 2단계: 사진 접근 → 분석 파일 받기. 설명 슬라이드·페이지 점·건너뛰기 없음.
 * 받기를 누르거나 나중에를 누르면 바로 사진 탭(받기는 뒤에서, 사진 탭 배너로 진행).
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit, viewModel: OnboardingViewModel = hiltViewModel()) {
    val access by viewModel.access.collectAsStateWithLifecycle()
    val step by viewModel.step.collectAsStateWithLifecycle()
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val partialCount by viewModel.partialCount.collectAsStateWithLifecycle()
    val permission = rememberMediaPermissionRequester { viewModel.onPermissionResult() }
    var asked by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(access) { access?.let { if (it != AccessLevel.NONE || asked) viewModel.advanceFor(it) } }

    when (step) {
        OnboardingStep.ACCESS -> AccessPage(
            buttonLabel = when {
                permission.shouldOpenSettings -> stringResource(R.string.onb_open_settings)
                asked -> stringResource(R.string.onb_allow_again)
                else -> stringResource(R.string.onb_allow)
            },
            // 받기 화면에서 뒤로 온 경우처럼 이미 권한이 있으면 대화상자 없이 다음 단계로.
            onAllow = {
                asked = true
                val level = access
                if (level != null && level != AccessLevel.NONE) viewModel.advanceFor(level) else permission.request()
            },
        )
        OnboardingStep.PARTIAL -> PartialPage(
            count = partialCount,
            onAllowAll = permission::request,
            onContinue = viewModel::continueFromPartial,
        )
        OnboardingStep.DOWNLOAD -> {
            BackHandler { viewModel.back() }
            val context = LocalContext.current
            val connection = remember { connectionOf(context) }
            var metered by remember { mutableStateOf(false) }
            val startAfterNotify = rememberNotificationPermissionThen {
                viewModel.startDownload(allowMetered = false)
                onDone()
            }
            DownloadPage(
                requirements = requirements,
                connection = connection,
                onBack = viewModel::back,
                onDownload = {
                    when (connection) {
                        Connection.MOBILE -> metered = true
                        else -> startAfterNotify()
                    }
                },
                onLater = onDone,
            )
            if (metered) {
                val size = PotoqFormat.bytes(requirements?.downloadBytes ?: 0)
                ConfirmSheet(title = stringResource(R.string.onb_metered_title, size), onDismissRequest = { metered = false }) {
                    SheetPrimaryButton(stringResource(R.string.onb_wait_wifi), { metered = false; startAfterNotify() })
                    SheetSecondaryButton(stringResource(R.string.onb_now), {
                        metered = false
                        viewModel.startDownload(allowMetered = true)
                        onDone()
                    })
                }
            }
        }
    }
}

@Composable
private fun AccessPage(buttonLabel: String, onAllow: () -> Unit) {
    OnboardingPage(
        title = stringResource(R.string.onb_access_title),
        primaryLabel = buttonLabel,
        onPrimary = onAllow,
        header = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(32.dp).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center,
                ) { Icon(PotoqIcons.TabPhotosSelected, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp)) }
                Text(stringResource(R.string.onb_brand), style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(24.dp))
            PhotoMosaic(9, seed = 5150)
        },
    ) {
        Facts()
    }
}

@Composable
private fun Facts() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FactChip(stringResource(R.string.onb_fact_upload), PotoqIcons.NoUpload)
        FactChip(stringResource(R.string.onb_fact_login), PotoqIcons.NoLogin)
        FactChip(stringResource(R.string.onb_fact_ads), PotoqIcons.NoAds)
    }
}

/** 3열 사진 모자이크(할 일을 보여주는 그림). 실제 사진이 아니라 합성 그림. */
@Composable
private fun PhotoMosaic(count: Int, seed: Long) {
    Column(Modifier.clip(MaterialTheme.shapes.large), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        (0 until count).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { i -> Box(Modifier.weight(1f).aspectRatio(1f)) { SyntheticPhoto(seed + i) } }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PartialPage(count: Int, onAllowAll: () -> Unit, onContinue: () -> Unit) {
    OnboardingPage(
        title = stringResource(R.string.onb_selected, PotoqFormat.photos(count)),
        primaryLabel = stringResource(R.string.onb_allow_all),
        onPrimary = onAllowAll,
        secondaryLabel = stringResource(R.string.onb_continue),
        onSecondary = onContinue,
    ) {
        PhotoMosaic(count.coerceIn(1, 9), seed = 7100)
    }
}

enum class Connection { WIFI, MOBILE, NONE }

// ACCESS_NETWORK_STATE 는 :core:download 매니페스트가 선언하고 앱에 합쳐진다(모듈 단위 lint 의 오탐). 연결 종류만 읽는다.
@SuppressLint("MissingPermission")
private fun connectionOf(context: Context): Connection {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return Connection.NONE
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return Connection.NONE
    return when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Connection.WIFI
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> Connection.WIFI
        else -> Connection.MOBILE
    }
}

@Composable
private fun DownloadPage(
    requirements: ModelRequirements?,
    connection: Connection,
    onBack: () -> Unit,
    onDownload: () -> Unit,
    onLater: () -> Unit,
) {
    OnboardingPage(
        title = stringResource(R.string.onb_download_title),
        primaryLabel = when {
            connection == Connection.NONE -> stringResource(R.string.onb_download_when_connected)
            requirements != null -> stringResource(R.string.onb_download_size, PotoqFormat.bytes(requirements.downloadBytes))
            else -> stringResource(R.string.onb_download_title)
        },
        onPrimary = onDownload,
        // 받는 곳(2B-17): 실제 첫 연결 호스트(core:download 설정 주소에서). 사실 한 줄, 설명 없음.
        primaryCaption = requirements?.source?.host?.ifEmpty { null },
        onBack = onBack,
        secondaryLabel = stringResource(R.string.onb_later),
        onSecondary = onLater,
    ) {
        Text(requirements?.let { PotoqFormat.bytes(it.downloadBytes) } ?: " ", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeatureTile(PotoqIcons.Search, stringResource(R.string.onb_feature_text_search), Modifier.weight(1f))
            FeatureTile(PotoqIcons.Text, stringResource(R.string.onb_feature_ocr), Modifier.weight(1f))
            FeatureTile(PotoqIcons.Similar, stringResource(R.string.onb_feature_similar), Modifier.weight(1f))
            FeatureTile(PotoqIcons.TabCleanupSelected, stringResource(R.string.onb_feature_cleanup), Modifier.weight(1f))
        }
        Spacer(Modifier.height(24.dp))
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                FactRow(stringResource(R.string.onb_connection)) {
                    val (icon, label) = when (connection) {
                        Connection.WIFI -> PotoqIcons.Wifi to stringResource(R.string.onb_wifi)
                        Connection.MOBILE -> PotoqIcons.SlowMode to stringResource(R.string.onb_mobile)
                        Connection.NONE -> PotoqIcons.WifiOff to stringResource(R.string.onb_offline)
                    }
                    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.titleMedium)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                FactRow(stringResource(R.string.onb_free_space)) {
                    val low = requirements?.enoughSpace == false
                    Text(
                        requirements?.let { PotoqFormat.bytes(it.freeBytes) } ?: "",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureTile(icon: ImageVector, label: String, modifier: Modifier = Modifier) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier) {
        Column(
            Modifier.heightIn(min = 88.dp).padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun FactRow(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        value()
    }
}

@PotoqPreviews
@Composable
private fun AccessPreview() = PreviewSurface { AccessPage("허용", {}) }

@PotoqPreviews
@Composable
private fun DownloadPreview() = PreviewSurface {
    DownloadPage(ModelRequirements(370_000_000, 620_000_000, 82_000_000_000), Connection.WIFI, {}, {}, {})
}

