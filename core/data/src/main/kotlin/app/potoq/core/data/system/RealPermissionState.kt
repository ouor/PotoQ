package app.potoq.core.data.system

import app.potoq.core.domain.PermissionState
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.model.AccessLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 권한 상태. 값은 [MediaAccess] 한 곳에서 계산한다(동기화·삭제 요청이 같은 값을 본다).
 * 앱이 다시 보일 때는 `MediaSyncController` 가 `MediaAccess.refresh()` 를 부른다.
 */
@Singleton
class RealPermissionState @Inject constructor(private val access: MediaAccess) : PermissionState {
    override fun media(): Flow<AccessLevel> = access.levelFlow
    override fun manageMediaGranted(): Flow<Boolean> = access.manageMediaFlow
    override fun notificationsGranted(): Flow<Boolean> = access.notificationsFlow
    override fun mediaLocationGranted(): Flow<Boolean> = access.locationFlow
    override suspend fun refresh() = withContext(Dispatchers.Default) { access.refresh() }
}
