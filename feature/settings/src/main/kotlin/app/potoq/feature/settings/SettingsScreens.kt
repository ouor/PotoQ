package app.potoq.feature.settings

import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.component.ConfirmDialog
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.SheetSecondaryButton
import app.potoq.core.designsystem.component.DateHeader
import app.potoq.core.designsystem.component.FactChip
import app.potoq.core.designsystem.component.OptionCard
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SettingsGroupTitle
import app.potoq.core.designsystem.component.SettingsItem
import app.potoq.core.designsystem.component.SettingsTrailing
import app.potoq.core.designsystem.component.StorageSummaryCard
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisState
import app.potoq.core.model.ModelState
import app.potoq.core.model.NetworkLogEntry
import app.potoq.core.model.NetworkResult
import app.potoq.core.model.SentHeader
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.permission.appSettingsIntent
import app.potoq.core.ui.status.stepLabel
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

data class SettingsNav(
    val back: () -> Unit,
    val openPrivacy: () -> Unit,
    val openNetworkLog: () -> Unit,
    val openStorage: () -> Unit,
    val openAnalysisFolders: () -> Unit = {},
)

/** SC-14 설정 홈. 부제목은 값만. */
@Composable
fun SettingsScreen(nav: SettingsNav, viewModel: SettingsViewModel = hiltViewModel()) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val model by viewModel.model.collectAsStateWithLifecycle()
    val modelSource by viewModel.modelSource.collectAsStateWithLifecycle()
    val log by viewModel.log.collectAsStateWithLifecycle()
    val sent by viewModel.sentBytes.collectAsStateWithLifecycle()
    val usage by viewModel.usage.collectAsStateWithLifecycle()
    val modelSize by viewModel.modelSize.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val excludedFolders by viewModel.excludedFolders.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val chrome = app.potoq.core.ui.common.LocalAppChrome.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val resources = androidx.compose.ui.platform.LocalResources.current
    var policySheet by rememberSaveable { mutableStateOf(false) }
    var modelSheet by rememberSaveable { mutableStateOf(false) }
    var licenseSheet by rememberSaveable { mutableStateOf(false) }
    var helpSheet by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(title = stringResource(R.string.st_title), onBack = nav.back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SettingsGroupTitle(stringResource(R.string.st_analysis))
            status?.let { a ->
                // 할 일이 없으면(IDLE) 끝. 실패로 빠진 사진은 끝난 것으로 세고 "분석 못 함" 으로 따로 보인다.
                val done = a.state == AnalysisState.IDLE
                val later = !done && a.isLaterStep
                SettingsItem(
                    title = when {
                        done -> stringResource(R.string.st_analysis_done)
                        later -> stepLabel(a.step!!)
                        else -> stringResource(R.string.st_analysis_progress, PotoqFormat.percent(a.fraction))
                    },
                    value = buildString {
                        append(stringResource(R.string.st_analysis_count, PotoqFormat.number(if (later) a.stepDone else a.analyzed), PotoqFormat.number(a.total)))
                        a.etaMs?.takeIf { !done }?.let { append(" · ").append(PotoqFormat.eta(it)) }
                    },
                    icon = if (a.charging) PotoqIcons.Charging else PotoqIcons.Image,
                    below = if (done) null else {
                        { LinearProgressIndicator(progress = { a.stepFraction }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) }
                    },
                )
                if (a.failed > 0) {
                    SettingsItem(title = stringResource(R.string.st_analysis_failed), value = PotoqFormat.photos(a.failed), icon = PotoqIcons.BrokenImage)
                }
                SettingsItem(
                    title = stringResource(R.string.st_analysis_folders),
                    value = if (excludedFolders == 0) stringResource(R.string.st_all) else stringResource(R.string.st_analysis_folders_excluded, excludedFolders),
                    icon = PotoqIcons.Folder,
                    trailing = SettingsTrailing.Chevron,
                    onClick = nav.openAnalysisFolders,
                )
                SettingsItem(
                    title = stringResource(R.string.st_policy),
                    value = stringResource(if (a.policy == AnalysisPolicy.ALL_NOW) R.string.st_policy_now else R.string.st_policy_charging),
                    icon = PotoqIcons.Recent,
                    trailing = SettingsTrailing.Chevron,
                    onClick = { policySheet = true },
                )
                if (!done) SettingsItem(title = stringResource(R.string.st_analyze_now), icon = PotoqIcons.Play, onClick = viewModel::analyzeNow)
                SettingsItem(
                    title = stringResource(R.string.st_pause),
                    icon = PotoqIcons.Paused,
                    trailing = SettingsTrailing.Toggle(a.policy == AnalysisPolicy.PAUSED || a.state == AnalysisState.PAUSED && a.pauseReason?.name == "USER") { viewModel.setPaused(it) },
                )
            }

            SettingsGroupTitle(stringResource(R.string.st_view))
            SettingsItem(
                title = stringResource(R.string.st_large),
                icon = PotoqIcons.LargeScreen,
                trailing = SettingsTrailing.Toggle(s.largeScreen) { on -> viewModel.update { it.copy(largeScreen = on, gridColumns = if (on) 3 else if (it.gridColumns <= 3) 4 else it.gridColumns, monthlyGrid = if (on) false else it.monthlyGrid) } },
            )
            SettingsItem(
                title = stringResource(R.string.st_start_view),
                icon = PotoqIcons.TabPhotos,
                value = stringResource(if (s.photosOnly) R.string.st_photos_only else R.string.st_all),
                onClick = { viewModel.update { it.copy(photosOnly = !it.photosOnly) } },
            )
            SettingsItem(
                title = stringResource(R.string.st_dynamic),
                icon = PotoqIcons.Palette,
                trailing = SettingsTrailing.Toggle(s.dynamicColor) { on -> viewModel.update { it.copy(dynamicColor = on) } },
            )

            SettingsGroupTitle(stringResource(R.string.st_send))
            SettingsItem(
                title = stringResource(R.string.st_strip_location),
                icon = PotoqIcons.LocationOff,
                trailing = SettingsTrailing.Toggle(s.stripLocationByDefault) { on -> viewModel.update { it.copy(stripLocationByDefault = on) } },
            )

            SettingsGroupTitle(stringResource(R.string.st_privacy))
            SettingsItem(
                title = stringResource(R.string.st_privacy),
                value = stringResource(R.string.st_privacy_value, log.size, PotoqFormat.bytesExact(sent)),
                icon = PotoqIcons.Privacy,
                trailing = SettingsTrailing.Chevron,
                onClick = nav.openPrivacy,
            )
            // S2-41: 끄면 지금까지의 최근 검색이 지워지고(Core B update 안에서) 새로 쌓이지 않는다.
            SettingsItem(
                title = stringResource(R.string.st_save_search_history),
                icon = PotoqIcons.History,
                // 2B-14: 끄면 기록을 바로 지우고 "최근 검색 N개 지움"(찾기 홈 메뉴와 같은 스낵바).
                trailing = SettingsTrailing.Toggle(s.saveSearchHistory) { on ->
                    viewModel.setSaveSearchHistory(on) { wiped ->
                        scope.launch { chrome.snackbar.showSnackbar(resources.getString(R.string.st_search_history_wiped, wiped)) }
                    }
                },
            )
            val m = model
            SettingsItem(
                title = stringResource(R.string.st_model),
                value = when (m) {
                    // L-one-count: 설치 뒤에는 디스크 크기(저장 공간 화면과 같은 값), 받기 전에는 받을 양.
                    is ModelState.Ready -> usage?.let { u -> stringResource(R.string.st_model_ready, PotoqFormat.bytes(u.modelBytes), PotoqFormat.date(m.installedAt)) }
                    ModelState.NotInstalled, null -> modelSize?.let { stringResource(R.string.st_model_missing_size, PotoqFormat.bytes(it)) }
                        ?: stringResource(R.string.st_model_missing)
                    else -> null
                },
                icon = PotoqIcons.ModelDownload,
                trailing = if (m is ModelState.Ready) SettingsTrailing.Chevron else SettingsTrailing.None,
                onClick = when (m) {
                    ModelState.NotInstalled, is ModelState.Failed, is ModelState.Paused -> { { viewModel.downloadModel() } }
                    is ModelState.Ready -> { { modelSheet = true } }
                    else -> null
                },
            )
            SettingsItem(
                title = stringResource(R.string.st_storage),
                value = usage?.let { PotoqFormat.bytes(it.analysisDataBytes + it.modelBytes + it.preparedCacheBytes + it.thumbnailCacheBytes) },
                icon = PotoqIcons.Storage,
                trailing = SettingsTrailing.Chevron,
                onClick = nav.openStorage,
            )
            SettingsItem(
                title = stringResource(R.string.st_access),
                value = when (access) {
                    AccessLevel.FULL -> stringResource(R.string.st_access_full)
                    AccessLevel.PARTIAL -> stringResource(R.string.st_access_partial)
                    else -> stringResource(R.string.st_access_none)
                },
                icon = PotoqIcons.Image,
                trailing = SettingsTrailing.Chevron,
                onClick = { context.startActivity(appSettingsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            )

            SettingsGroupTitle(stringResource(R.string.st_about))
            SettingsItem(
                title = stringResource(R.string.st_default_gallery),
                icon = PotoqIcons.TabPhotos,
                trailing = SettingsTrailing.Chevron,
                onClick = { runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
            )
            SettingsItem(title = stringResource(R.string.st_help), icon = PotoqIcons.Info, trailing = SettingsTrailing.Chevron, onClick = { helpSheet = true })
            SettingsItem(title = stringResource(R.string.st_licenses), icon = PotoqIcons.Info, trailing = SettingsTrailing.Chevron, onClick = { licenseSheet = true })
            SettingsItem(title = stringResource(R.string.st_version), value = context.versionName())
        }
    }

    val ready = model as? ModelState.Ready
    if (modelSheet && ready != null) {
        ConfirmSheet(
            title = stringResource(R.string.st_model),
            subtitle = usage?.let { u -> stringResource(R.string.st_model_ready, PotoqFormat.bytes(u.modelBytes), PotoqFormat.date(ready.installedAt)) },
            onDismissRequest = { modelSheet = false },
            body = {
                // 2B-17: 버전 = 릴리스 태그, SHA-256 = 받은 파일들의 sha256sum 결과의 해시(전체, 길게 눌러 복사).
                // manifestSha256 은 내부 무결성 표시라 보이지 않는다(sha256sum 으로 재현할 수 없다).
                val source = modelSource
                ModelFactRow(stringResource(R.string.st_model_version), source?.version?.ifEmpty { null } ?: ready.bundleId)
                source?.sha256?.ifEmpty { null }?.let { HashRow(stringResource(R.string.st_model_sha256), it) }
            },
        ) {
            SheetSecondaryButton(stringResource(R.string.st_model_redownload), { modelSheet = false; viewModel.redownloadModel() })
        }
    }
    if (licenseSheet) {
        AlertDialog(
            onDismissRequest = { licenseSheet = false },
            title = { Text(stringResource(R.string.st_licenses)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // 모델 이름·라이선스는 여기(9.4: 개인정보 화면에는 "찾기 기능 제공 · Google · 검증됨"만).
                    ModelSourceRow(stringResource(R.string.pv_src_siglip), stringResource(R.string.pv_src_siglip_detail))
                    ModelSourceRow(stringResource(R.string.pv_src_ocr), stringResource(R.string.pv_src_ocr_detail))
                    OpenSourceLicenses.forEach { (name, license) -> ModelSourceRow(name, license) }
                }
            },
            confirmButton = { TextButton(onClick = { licenseSheet = false }) { Text(stringResource(R.string.pv_close)) } },
        )
    }
    if (helpSheet) {
        AlertDialog(
            onDismissRequest = { helpSheet = false },
            title = { Text(stringResource(R.string.st_help)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModelSourceRow(stringResource(R.string.st_help_trash), stringResource(R.string.st_help_trash_detail))
                    ModelSourceRow(stringResource(R.string.st_help_device), stringResource(R.string.st_help_device_detail))
                    ModelSourceRow(stringResource(R.string.st_help_model), stringResource(R.string.st_help_model_detail))
                }
            },
            confirmButton = { TextButton(onClick = { helpSheet = false }) { Text(stringResource(R.string.pv_close)) } },
        )
    }

    if (policySheet) {
        val current = status?.policy
        ConfirmSheet(title = stringResource(R.string.st_policy), onDismissRequest = { policySheet = false }) {
            OptionCard(stringResource(R.string.st_policy_charging), current != AnalysisPolicy.ALL_NOW, {
                viewModel.setPolicy(AnalysisPolicy.WHEN_CHARGING); policySheet = false
            })
            Spacer(Modifier.height(8.dp))
            OptionCard(stringResource(R.string.st_policy_now), current == AnalysisPolicy.ALL_NOW, {
                viewModel.setPolicy(AnalysisPolicy.ALL_NOW); policySheet = false
            })
        }
    }
}

/** 앱에 들어간 주요 오픈소스(이름 → 라이선스). 분석 파일 출처는 개인정보 화면. */
private val OpenSourceLicenses = listOf(
    "AndroidX · Jetpack Compose" to "Apache-2.0",
    "Kotlin · kotlinx.coroutines · kotlinx.serialization" to "Apache-2.0",
    "Dagger Hilt" to "Apache-2.0",
    "Media3 ExoPlayer" to "Apache-2.0",
    "Coil" to "Apache-2.0",
    "Telephoto" to "Apache-2.0",
    "ONNX Runtime" to "MIT",
    "Hugging Face tokenizers" to "Apache-2.0",
    "Google SigLIP 2 (Qualcomm AI Hub)" to "Apache-2.0",
    "PaddleOCR PP-OCRv5" to "Apache-2.0",
)

private fun android.content.Context.versionName(): String =
    runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

/** 개인정보: 설명 대신 증거(보낸 데이터 합계 + 첫 실행과 같은 사실 칩). */
@Composable
fun PrivacyScreen(nav: SettingsNav, viewModel: SettingsViewModel = hiltViewModel()) {
    val log by viewModel.log.collectAsStateWithLifecycle()
    val sent by viewModel.sentBytes.collectAsStateWithLifecycle()
    var clearing by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(title = stringResource(R.string.st_privacy), onBack = nav.back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            BigNumberCard(stringResource(R.string.pv_sent_total), PotoqFormat.bytesExact(sent)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FactChip(stringResource(R.string.pv_upload), PotoqIcons.NoUpload)
                    FactChip(stringResource(R.string.pv_login), PotoqIcons.NoLogin)
                    FactChip(stringResource(R.string.pv_ads), PotoqIcons.NoAds)
                }
            }
            SettingsItem(
                title = stringResource(R.string.pv_network_log),
                value = if (log.isEmpty()) stringResource(R.string.pv_network_none) else stringResource(R.string.pv_network_value, log.size),
                icon = PotoqIcons.History,
                trailing = SettingsTrailing.Chevron,
                onClick = nav.openNetworkLog,
            )
            // 마지막 연결(S2-43): 네트워크 기록의 가장 최근 항목과 같다(기록은 최근순).
            log.firstOrNull()?.let { last ->
                SettingsItem(
                    title = stringResource(R.string.pv_last_connection),
                    value = stringResource(R.string.pv_last_connection_value, PotoqFormat.date(last.timestamp), stringResource(R.string.nl_download)),
                    icon = PotoqIcons.Wifi,
                )
            }
            SettingsItem(title = stringResource(R.string.pv_stats), value = stringResource(R.string.pv_not_collected), icon = PotoqIcons.NoUpload)
            SettingsGroupTitle(stringResource(R.string.pv_results))
            SettingsItem(title = stringResource(R.string.pv_location), value = stringResource(R.string.pv_this_phone), icon = PotoqIcons.Storage)
            SettingsItem(title = stringResource(R.string.pv_backup), value = stringResource(R.string.pv_excluded), icon = PotoqIcons.NoUpload)
            SettingsItem(
                title = stringResource(R.string.pv_clear),
                titleColor = MaterialTheme.colorScheme.error,
                icon = PotoqIcons.DeleteForever,
                onClick = { clearing = true },
            )
            SettingsItem(
                title = stringResource(R.string.pv_model_sources),
                value = stringResource(R.string.pv_model_sources_value),
                icon = PotoqIcons.Info,
            )
        }
    }
    if (clearing) {
        ConfirmDialog(
            title = stringResource(R.string.pv_clear_q),
            text = stringResource(R.string.pv_clear_note),
            confirmLabel = stringResource(R.string.pv_clear_confirm),
            destructive = true,
            onConfirm = { clearing = false; viewModel.clearAnalysis() },
            onDismiss = { clearing = false },
        )
    }
}

@Composable
private fun BigNumberCard(label: String, amount: String, extra: @Composable () -> Unit = {}) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(amount, style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            extra()
        }
    }
}

/** 네트워크 사용 기록: 합계 + 날짜 묶음 목록. 안내 문구 없음. */
@Composable
fun NetworkLogScreen(nav: SettingsNav, viewModel: SettingsViewModel = hiltViewModel()) {
    val log by viewModel.log.collectAsStateWithLifecycle()
    // 받은 합계 = 실제 전송만(2B-05). 리디렉션 응답은 다음 주소를 알려 줄 뿐이라 더하지 않는다.
    val received = log.filterNot { it.isRedirect }.sumOf { it.bytesReceived }
    val sent = log.sumOf { it.bytesSent }
    val zone = ZoneId.systemDefault()
    val byDay = log.sortedByDescending { it.timestamp }.groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    log.firstOrNull { it.id == openId }?.let { e -> LogDetailSheet(e) { openId = null } }
    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(title = stringResource(R.string.pv_network_log), onBack = nav.back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "sum") {
                BigNumberCard(
                    stringResource(R.string.nl_label),
                    stringResource(R.string.nl_count, log.size),
                ) {
                    Text(
                        stringResource(R.string.nl_legend, PotoqFormat.bytesExact(received), PotoqFormat.bytesExact(sent)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            byDay.forEach { (day, entries) ->
                item(key = "d_$day") {
                    DateHeader(lead = PotoqFormat.date(entries.first().timestamp))
                }
                items(entries, key = { it.id }) { e -> LogRow(e) { openId = e.id } }
            }
        }
    }
}

@Composable
private fun resultLabel(r: NetworkResult): String = stringResource(
    when (r) {
        NetworkResult.COMPLETED -> R.string.nl_completed
        NetworkResult.RESUMED -> R.string.nl_resumed
        NetworkResult.CANCELLED -> R.string.nl_cancelled
        NetworkResult.FAILED -> R.string.nl_failed
    },
)

/**
 * S2-44 연결 상세: 요청 주소, 보낸 헤더(보낸 순서 그대로: 쿠키·기기 ID 가 없음이 목록으로 보인다), 받은·보낸 바이트.
 * 보낸 바이트는 목록 합계·개인정보 화면 숫자에 그대로 더해지는 값(Core C: SUM(bytes_sent)).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LogDetailSheet(e: NetworkLogEntry, onDismiss: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
    ConfirmSheet(
        title = "${stringResource(R.string.nl_download)} · ${if (e.isRedirect) stringResource(R.string.nl_redirect, e.httpStatus ?: 0) else resultLabel(e.result)}",
        subtitle = "${PotoqFormat.date(e.timestamp)} ${PotoqFormat.time(e.timestamp)}",
        onDismissRequest = onDismiss,
        body = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // 2B-20: 요청 줄(없으면 숨김) + 전체 주소(가운데 줄임, 길게 눌러 전체 복사). 가린 쿼리는 "(숨김)".
                val hidden = stringResource(R.string.nl_hidden)
                e.requestLine?.let { line ->
                    Text(stringResource(R.string.nl_request), style = MaterialTheme.typography.labelLarge, color = muted)
                    Text(line.replace(SentHeader.HIDDEN, hidden), style = mono, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
                    Spacer(Modifier.size(8.dp))
                }
                Text(stringResource(R.string.nl_url), style = MaterialTheme.typography.labelLarge, color = muted)
                val url = e.url.replace(SentHeader.HIDDEN, hidden)
                val context = androidx.compose.ui.platform.LocalContext.current
                val copyLabel = stringResource(R.string.nl_copy)
                Text(
                    url,
                    style = mono,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis,
                    modifier = Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClickLabel = copyLabel, onLongClick = {
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            ?.setPrimaryClip(android.content.ClipData.newPlainText(null, url))
                    }),
                )
                if (e.requestHeaders.isNotEmpty()) {
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.nl_headers, e.requestHeaders.size), style = MaterialTheme.typography.labelLarge, color = muted)
                    e.requestHeaders.forEach { h ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(h.name, style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.width(128.dp))
                            Text(if (h.value == SentHeader.HIDDEN) stringResource(R.string.nl_hidden) else h.value, style = mono, modifier = Modifier.weight(1f))
                        }
                    }
                }
                Spacer(Modifier.size(8.dp))
                if (!e.isRedirect) ModelFactRow(stringResource(R.string.nl_received), PotoqFormat.bytesExact(e.bytesReceived))
                ModelFactRow(stringResource(R.string.nl_sent), PotoqFormat.bytesExact(e.bytesSent))
            }
        },
    ) {}
}

@Composable
private fun LogRow(e: NetworkLogEntry, onClick: () -> Unit) {
    val (icon, tint, label) = when {
        // 2B-05: 리디렉션 행은 "받은 데이터 0바이트" 대신 리디렉션 표지(→ 302)만.
        e.isRedirect -> Triple(PotoqIcons.Chevron, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.nl_redirect, e.httpStatus ?: 0))
        else -> when (e.result) {
            NetworkResult.COMPLETED -> Triple(PotoqIcons.Done, MaterialTheme.colorScheme.tertiary, stringResource(R.string.nl_completed))
            NetworkResult.RESUMED -> Triple(PotoqIcons.Done, MaterialTheme.colorScheme.tertiary, stringResource(R.string.nl_resumed))
            NetworkResult.CANCELLED -> Triple(PotoqIcons.Paused, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.nl_cancelled))
            NetworkResult.FAILED -> Triple(PotoqIcons.Error, MaterialTheme.colorScheme.error, stringResource(R.string.nl_failed))
        }
    }
    LogItem(
        icon = icon,
        tint = tint,
        onClick = onClick,
        title = "${stringResource(R.string.nl_download)} · $label",
        line1 = "${PotoqFormat.time(e.timestamp)} · ${e.host}",
        line2 = if (e.isRedirect) {
            stringResource(R.string.nl_sent_only, PotoqFormat.bytesExact(e.bytesSent))
        } else {
            stringResource(R.string.nl_legend, PotoqFormat.bytesExact(e.bytesReceived), PotoqFormat.bytesExact(e.bytesSent))
        },
    )
}

@Composable
private fun LogItem(icon: ImageVector, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit, title: String, line1: String, line2: String) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.size(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(line1, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(line2, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 저장 공간: Potoq 사용량 카드(합계) + 찾기 기능 · 내 사진 분석 · 미리보기 세 줄(S2-28). */
@Composable
fun StorageScreen(nav: SettingsNav, viewModel: SettingsViewModel = hiltViewModel()) {
    val usage by viewModel.usage.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(title = stringResource(R.string.st_storage), onBack = nav.back)
        val u = usage ?: return@Column
        val mine = u.analysisDataBytes + u.modelBytes + u.preparedCacheBytes + u.thumbnailCacheBytes
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            StorageSummaryCard(
                label = stringResource(R.string.sg_used_by_potoq),
                amount = PotoqFormat.bytes(mine),
                usedFraction = if (u.deviceTotalBytes > 0) mine.toFloat() / u.deviceTotalBytes else 0f,
                freeUpFraction = 0f,
                legend = listOf(stringResource(R.string.sg_free) + " " + PotoqFormat.bytes(u.deviceFreeBytes) to PotoqTheme.colors.storageUsed),
                modifier = Modifier.padding(16.dp),
            )
            // 세 줄은 늘 같은 자리(S2-28): 0 이어도 그린다. 합계는 위 카드.
            listOf(
                R.string.sg_model to u.modelBytes,
                R.string.sg_analysis to u.analysisDataBytes,
                R.string.sg_prepared to u.preparedCacheBytes + u.thumbnailCacheBytes,
            ).forEach { (label, bytes) ->
                SettingsItem(title = stringResource(label), value = PotoqFormat.bytes(bytes))
            }
            if (u.thumbnailCacheBytes > 0) {
                Box(Modifier.padding(16.dp)) { SheetSecondaryButton(stringResource(R.string.sg_clear_previews), viewModel::clearPreviews) }
            }
        }
    }
}

@Composable
private fun ModelSourceRow(name: String, detail: String) {
    Column {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** SHA-256 전체: 이름 아래 64자(고정폭, 줄바꿈). 길게 누르면 복사(시스템이 복사됨을 알린다). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HashRow(label: String, hash: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.foundation.layout.Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = {
                context.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText(label, hash))
            })
            .padding(vertical = 6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(hash, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
    }
}

/** 찾기 기능·네트워크 기록 상세의 한 줄: 이름(왼쪽) / 값(오른쪽, 길면 줄바꿈). */
@Composable
private fun ModelFactRow(label: String, value: String) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        androidx.compose.foundation.layout.Spacer(Modifier.width(16.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            // 바이트·버전·해시 앞자리: 숫자 줄은 줄이지 않고 줄바꿈(DESIGN_SYSTEM 3.5 예외 4).
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 3xx 응답: 내용 없이 다음 주소만 알려 준 요청(GitHub 릴리스 → release-assets). */
internal val NetworkLogEntry.isRedirect: Boolean get() = httpStatus in 300..399
