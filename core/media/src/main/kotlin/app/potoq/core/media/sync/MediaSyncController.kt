package app.potoq.core.media.sync

import android.app.Activity
import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.media.log.MediaLog
import app.potoq.core.media.store.MediaAccess
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 앱이 보이는 동안만 MediaStore 를 관찰한다(L-14, 2초 반영). 주기 폴링 없음.
 * - 앱이 보이기 시작할 때(첫 Activity onStart): 권한 다시 확인 + 증분 동기화(부분 접근 선택 변경 반영).
 * - 보이는 동안: `ContentObserver(Files, notifyForDescendants)` → 300 ms 디바운스 → 증분 동기화.
 * - 안 보이면 관찰을 끊는다(백그라운드 변화는 다음에 보일 때 generation 으로 따라잡는다).
 *
 * `Application.onCreate` 에서 [attach] 를 한 번 부른다.
 */
@Singleton
class MediaSyncController @Inject constructor(
    private val syncer: MediaSyncer,
    private val access: MediaAccess,
    private val motion: app.potoq.core.media.motion.MotionPhotos,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val attached = AtomicBoolean(false)
    private var started = 0
    private var pending: Job? = null
    private var application: Application? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uris: Collection<Uri>, flags: Int) = schedule()
        override fun onChange(selfChange: Boolean) = schedule()
    }

    fun attach(app: Application) {
        if (!attached.compareAndSet(false, true)) return
        application = app
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) onForeground(app)
            }

            override fun onActivityStopped(activity: Activity) {
                if (--started == 0) onBackground(app)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    val isVisible: Boolean get() = started > 0

    private fun onForeground(app: Application) {
        access.refresh()
        PotoqLog.d(MediaLog.SYNC) { "foreground: access=${access.levelFlow.value} manageMedia=${access.manageMediaFlow.value} location=${access.locationFlow.value}" }
        app.contentResolver.registerContentObserver(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), true, observer)
        scope.launch {
            syncer.sync(whileVisible = true)
            scanMotion()
        }
    }

    private fun onBackground(app: Application) {
        PotoqLog.d(MediaLog.SYNC) { "background: observer off" }
        app.contentResolver.unregisterContentObserver(observer)
        pending?.cancel()
    }

    private fun schedule() {
        PotoqLog.d(MediaLog.SYNC) { "MediaStore changed: sync in ${DEBOUNCE_MS}ms" }
        pending?.cancel()
        pending = scope.launch {
            delay(DEBOUNCE_MS)
            syncer.sync(whileVisible = isVisible)
            scanMotion()
        }
    }

    /** 동기화 뒤 움직이는 사진 판별을 조금씩(파일 앞·끝 몇 KB 만 읽는다). 파일 하나가 실패해도 그 사진만 NONE. */
    private suspend fun scanMotion() {
        while (motion.scanPending(MOTION_BATCH) == MOTION_BATCH) delay(MOTION_PAUSE_MS)
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
        const val MOTION_BATCH = 300
        const val MOTION_PAUSE_MS = 200L
    }
}
