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
 * - "준비 중"(컨텍스트 컴파일, 2.8 4단계)은 코어 A 의 ModelRuntime 몫이라 아직 반영하지 않는다:
 *   설치되면 바로 [ModelState.Ready]. [ModelState.Ready.backends] 는 코어 A 가 NPU 판정을 내놓으면 채운다.
 * - 취소해서 멈춘 상태(받은 부분 있음)는 도메인에 따로 없어 [ModelState.NotInstalled] 로 보인다.
 *   "받기"를 다시 누르면 이어받는다.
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
    is InstallState.NotInstalled -> ModelState.NotInstalled
    is InstallState.Queued ->
        if (waitingForUnmetered) ModelState.WaitingForWifi(bytesDone, totalBytes) else ModelState.Downloading(bytesDone, totalBytes, null, onMetered = true)
    is InstallState.Downloading -> ModelState.Downloading(bytesDone, totalBytes, etaMs, onMetered)
    is InstallState.Verifying -> ModelState.Verifying(filesDone, filesTotal)
    is InstallState.Installed -> ModelState.Ready(installedAt, bundleId, emptyMap())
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
