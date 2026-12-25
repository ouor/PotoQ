package app.potoq.core.data.platform

import app.potoq.core.domain.ModelRepository
import app.potoq.core.download.InstallFailure
import app.potoq.core.download.InstallState
import app.potoq.core.download.ModelInstaller
import app.potoq.core.download.StartResult
import app.potoq.core.model.ActionResult
import app.potoq.core.model.FailReason
import app.potoq.core.model.ModelFailReason
import app.potoq.core.model.ModelRequirements
import app.potoq.core.model.ModelSource
import app.potoq.core.model.ModelState
import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.model.ComputeBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 도메인 [ModelRepository] ← `:core:download` [ModelInstaller].
 *
 * - 설치가 끝나도 [ModelState.Ready] 는 실행 경로(`ModelRuntime.backends`: image·text·ocr)가 모두 채워진 뒤에만 낸다
 *   (r4 11.3). 그 전에는 [ModelState.Preparing](열린 수 / 3). 설치를 처음 보면 세 모델을 한 번씩 열어(컨텍스트 컴파일,
 *   약 15초) 준비를 끝낸다 — 묶음마다 한 번.
 * - 받은 부분이 남은 채 멈춤(사용자 취소, 앱 재시작 후 이어받기 전) = [ModelState.Paused](r4). 재시도 소진은 Failed.
 */
@Singleton
internal class RealModelRepository @Inject constructor(
    private val installer: ModelInstaller,
    private val runtime: ModelStatus,
    @ApplicationScope private val scope: CoroutineScope,
) : ModelRepository {
    private val preparedFor = AtomicReference<String?>(null)

    override fun state(): Flow<ModelState> = combine(installer.state, runtime.backends) { install, backends ->
        install.toDomain(backends)
    }.onEach { s ->
        if (s is ModelState.Preparing) prepareOnce()
    }.distinctUntilChanged()

    private fun prepareOnce() {
        val id = (installer.state.value as? InstallState.Installed)?.bundleId ?: return
        if (preparedFor.getAndSet(id) == id) return
        scope.launch {
            runCatching {
                runtime.warmUp()
            }.onFailure { e -> PotoqLog.w("Model", e) { "prepare failed" } }
        }
    }

    override suspend fun requirements(): ModelRequirements =
        installer.requirements().let {
            val s = it.source
            ModelRequirements(it.downloadBytes, it.installedBytes, it.freeBytes, ModelSource(s.host, s.redirectHosts, s.version, s.sha256, s.sha256sums))
        }

    override suspend fun start(allowMetered: Boolean): ActionResult = installer.start(allowMetered).toAction()

    override suspend fun cancel() = installer.cancel()

    override suspend fun redownload(allowMetered: Boolean): ActionResult = installer.redownload(allowMetered).toAction()
}

internal fun InstallState.toDomain(backends: Map<String, ComputeBackend> = emptyMap()): ModelState = when (this) {
    is InstallState.NotInstalled -> if (bytesDone > 0) ModelState.Paused(bytesDone, totalBytes) else ModelState.NotInstalled
    is InstallState.Queued ->
        if (waitingForUnmetered) ModelState.WaitingForWifi(bytesDone, totalBytes) else ModelState.Downloading(bytesDone, totalBytes, null, onMetered = true)
    is InstallState.Downloading -> ModelState.Downloading(bytesDone, totalBytes, etaMs, onMetered)
    is InstallState.Verifying -> ModelState.Verifying(filesDone, filesTotal)
    is InstallState.Installed ->
        if (backends.keys.containsAll(FAMILIES)) {
            ModelState.Ready(installedAt, bundleId, backends, manifestSha256)
        } else {
            ModelState.Preparing(stepsDone = backends.keys.count { it in FAMILIES }, stepsTotal = FAMILIES.size)
        }
    is InstallState.Failed -> ModelState.Failed(reason.toDomain(), bytesDone, totalBytes)
}

private fun InstallFailure.toDomain(): ModelFailReason = when (this) {
    InstallFailure.NETWORK -> ModelFailReason.NETWORK
    InstallFailure.STORAGE_FULL -> ModelFailReason.STORAGE_FULL
    InstallFailure.CORRUPTED -> ModelFailReason.CORRUPTED
    InstallFailure.HOST_NOT_ALLOWED -> ModelFailReason.HOST_NOT_ALLOWED
    InstallFailure.SYSTEM_REJECTED -> ModelFailReason.SYSTEM_REJECTED
    // 서버 4xx·HTML 응답: 도메인 사유에 따로 없어 연결 문제로 보인다("다시 시도").
    InstallFailure.SERVER -> ModelFailReason.NETWORK
    InstallFailure.UNKNOWN -> ModelFailReason.UNKNOWN
}

private fun StartResult.toAction(): ActionResult = when (this) {
    StartResult.STARTED -> ActionResult.Done
    StartResult.STORAGE_FULL -> ActionResult.Failed(FailReason.STORAGE_FULL)
    StartResult.NO_BUNDLE -> ActionResult.Failed(FailReason.UNSUPPORTED)
    StartResult.SYSTEM_REJECTED -> ActionResult.Failed(FailReason.UNKNOWN)
}

/** ModelStatus.backends 키. */
private val FAMILIES = setOf("image", "text", "ocr")
