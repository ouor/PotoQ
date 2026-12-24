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
import app.potoq.core.model.ModelState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * 도메인 [ModelRepository] ← `:core:download` [ModelInstaller].
 *
 * - 설치가 끝나도 [ModelState.Ready] 는 실행 경로(`backends`)가 채워진 뒤에만 낸다(r4 11.3). 코어 A 의
 *   ModelRuntime 상태 Flow 가 나오기 전까지는 [ModelState.Preparing] 에 머문다.
 * - 받은 부분이 남은 채 멈춤(사용자 취소, 앱 재시작 후 이어받기 전) = [ModelState.Paused](r4). 재시도 소진은 Failed.
 */
internal class RealModelRepository @Inject constructor(private val installer: ModelInstaller) : ModelRepository {

    override fun state(): Flow<ModelState> = installer.state.map { it.toDomain() }.distinctUntilChanged()

    override suspend fun requirements(): ModelRequirements =
        installer.requirements().let { ModelRequirements(it.downloadBytes, it.installedBytes, it.freeBytes) }

    override suspend fun start(allowMetered: Boolean): ActionResult = installer.start(allowMetered).toAction()

    override suspend fun cancel() = installer.cancel()

    override suspend fun redownload(allowMetered: Boolean): ActionResult = installer.redownload(allowMetered).toAction()
}

internal fun InstallState.toDomain(): ModelState = when (this) {
    is InstallState.NotInstalled -> if (bytesDone > 0) ModelState.Paused(bytesDone, totalBytes) else ModelState.NotInstalled
    is InstallState.Queued ->
        if (waitingForUnmetered) ModelState.WaitingForWifi(bytesDone, totalBytes) else ModelState.Downloading(bytesDone, totalBytes, null, onMetered = true)
    is InstallState.Downloading -> ModelState.Downloading(bytesDone, totalBytes, etaMs, onMetered)
    is InstallState.Verifying -> ModelState.Verifying(filesDone, filesTotal)
    // TODO(코어 C ↔ A): ModelRuntime 상태(모델별 NPU/CPU)와 합쳐 Ready(installedAt, bundleId, backends) 로.
    is InstallState.Installed -> ModelState.Preparing(stepsDone = 0, stepsTotal = PREPARE_STEPS)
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

/** 2.1: 모델 4개 컨텍스트 컴파일. */
private const val PREPARE_STEPS = 4
