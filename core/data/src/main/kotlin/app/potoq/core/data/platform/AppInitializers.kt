package app.potoq.core.data.platform

import android.app.Application
import android.content.Context
import app.potoq.core.analysis.run.AnalysisController
import app.potoq.core.common.init.AppInitializer
import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.media.share.PreparedCache
import app.potoq.core.media.sync.MediaSyncController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** 앱 시작 초기화(ARCHITECTURE 12): 미러 동기화 연결, 분석 실행기 시작, 공유 사본·PDF 정리(S2-28). */
@Module
@InstallIn(SingletonComponent::class)
internal object AppInitializers {
    @Provides
    @IntoSet
    fun mediaSync(@ApplicationContext context: Context, sync: MediaSyncController): AppInitializer =
        AppInitializer { sync.attach(context as Application) }

    @Provides
    @IntoSet
    fun analysis(controller: AnalysisController): AppInitializer = AppInitializer { controller.start() }

    @Provides
    @IntoSet
    fun preparedCache(cache: PreparedCache, @ApplicationScope scope: CoroutineScope): AppInitializer =
        AppInitializer { scope.launch(Dispatchers.IO) { runCatching { cache.prune() } } }
}
