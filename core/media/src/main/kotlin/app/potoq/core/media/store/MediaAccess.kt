package app.potoq.core.media.store

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.MediaStore
import app.potoq.core.model.AccessLevel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 사진 접근 수준(ARCHITECTURE 2.6 권한). 권한 요청은 UI 가 하고, 결과 뒤·앱이 다시 보일 때 [refresh].
 * - 이미지 또는 동영상 전체 권한 → FULL
 * - `READ_MEDIA_VISUAL_USER_SELECTED` 만 → PARTIAL
 */
@Singleton
class MediaAccess @Inject constructor(@ApplicationContext private val context: Context) {
    private val _level = MutableStateFlow(compute())
    val levelFlow: StateFlow<AccessLevel> = _level.asStateFlow()

    private val _manageMedia = MutableStateFlow(computeManageMedia())
    val manageMediaFlow: StateFlow<Boolean> = _manageMedia.asStateFlow()

    private val _notifications = MutableStateFlow(granted(Manifest.permission.POST_NOTIFICATIONS))
    /** 알림(분석·모델 받기 진행). 같은 [refresh] 로 갱신. */
    val notificationsFlow: StateFlow<Boolean> = _notifications.asStateFlow()

    private val _location = MutableStateFlow(granted(Manifest.permission.ACCESS_MEDIA_LOCATION))
    /** 사진 위치 읽기(`ACCESS_MEDIA_LOCATION`). 없으면 장소 앨범·위치 정보가 비어 있다. 같은 [refresh] 로 갱신. */
    val locationFlow: StateFlow<Boolean> = _location.asStateFlow()

    fun level(): AccessLevel = compute().also { _level.value = it }

    fun refresh() {
        _level.value = compute()
        _manageMedia.value = computeManageMedia()
        _notifications.value = granted(Manifest.permission.POST_NOTIFICATIONS)
        _location.value = granted(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }

    /** "미디어 관리" 특별 권한: 있으면 휴지통·즐겨찾기 요청이 대화상자 없이 끝난다. */
    fun canManageMedia(): Boolean = computeManageMedia().also { _manageMedia.value = it }

    fun hasLocationAccess(): Boolean = granted(Manifest.permission.ACCESS_MEDIA_LOCATION).also { _location.value = it }

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun compute(): AccessLevel = when {
        granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO) -> AccessLevel.FULL
        granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> AccessLevel.PARTIAL
        else -> AccessLevel.NONE
    }

    private fun computeManageMedia(): Boolean = MediaStore.canManageMedia(context)
}
