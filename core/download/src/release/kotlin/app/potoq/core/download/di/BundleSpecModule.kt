package app.potoq.core.download.di

import app.potoq.core.download.ModelManifest
import app.potoq.core.download.run.BundleSpecSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 릴리스: 항상 앱에 고정된 manifest(원격 변경 없음, 2.8). */
@Module
@InstallIn(SingletonComponent::class)
internal object BundleSpecModule {
    @Provides
    fun source(): BundleSpecSource = BundleSpecSource { ModelManifest.bundle }
}
