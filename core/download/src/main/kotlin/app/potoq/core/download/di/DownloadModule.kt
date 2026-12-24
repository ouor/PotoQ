package app.potoq.core.download.di

import android.content.Context
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.download.DownloadHttp
import app.potoq.core.download.ModelInstaller
import app.potoq.core.download.NetworkLog
import app.potoq.core.download.db.DownloadDatabase
import app.potoq.core.download.db.DownloadFileDao
import app.potoq.core.download.db.NetworkLogDao
import app.potoq.core.download.engine.BundleInstaller
import app.potoq.core.download.engine.FileFetcher
import app.potoq.core.download.engine.ModelDirs
import app.potoq.core.download.run.ModelInstallerImpl
import app.potoq.core.download.run.NetworkLogImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DownloadBindings {
    @Binds
    abstract fun installer(impl: ModelInstallerImpl): ModelInstaller

    @Binds
    abstract fun modelFiles(impl: ModelInstallerImpl): ModelFiles

    @Binds
    abstract fun networkLog(impl: NetworkLogImpl): NetworkLog
}

@Module
@InstallIn(SingletonComponent::class)
internal object DownloadModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): DownloadDatabase = DownloadDatabase.build(context)

    @Provides
    fun files(db: DownloadDatabase): DownloadFileDao = db.files()

    @Provides
    fun networkLog(db: DownloadDatabase): NetworkLogDao = db.networkLog()

    @Provides
    @Singleton
    fun dirs(@ApplicationContext context: Context): ModelDirs = ModelDirs(File(context.noBackupFilesDir, "models"))

    @Provides
    @Singleton
    fun fetcher(@ApplicationContext context: Context, log: NetworkLogDao): FileFetcher {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0"
        return FileFetcher(DownloadHttp.client(), DownloadHttp.userAgent(version), { log.insert(it) })
    }

    @Provides
    @Singleton
    fun bundleInstaller(dirs: ModelDirs, files: DownloadFileDao, fetcher: FileFetcher): BundleInstaller =
        BundleInstaller(dirs, files, fetcher, freeBytes = { dirs.root.apply { mkdirs() }.usableSpace })
}
