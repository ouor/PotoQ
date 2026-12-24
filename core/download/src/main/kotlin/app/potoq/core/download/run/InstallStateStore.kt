package app.potoq.core.download.run

import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.download.InstallState
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** 프로세스 하나에 하나인 설치 상태. 실행기(작업)가 쓰고, 설치기·ModelFiles 가 읽는다. */
@Singleton
internal class InstallStateStore @Inject constructor() {
    val state = MutableStateFlow<InstallState>(InstallState.NotInstalled())
    val installed = MutableStateFlow<InstalledModelBundle?>(null)
}
