package app.potoq.core.download.di

import android.content.Context
import app.potoq.core.download.debug.DebugTestBundle
import app.potoq.core.download.run.BundleSpecSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent

/** 디버그: 시험 묶음(`scripts/dev/model-test-server.py` 가 adb 로 놓은 bundle.json)이 있으면 그것, 없으면 manifest. */
@Module
@InstallIn(SingletonComponent::class)
internal object BundleSpecModule {
    @Provides
    fun source(@ApplicationContext context: Context): BundleSpecSource = BundleSpecSource { DebugTestBundle.specOrManifest(context) }
}
