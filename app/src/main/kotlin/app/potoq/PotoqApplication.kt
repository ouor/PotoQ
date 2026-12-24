package app.potoq

import android.app.Application
import app.potoq.core.media.sync.MediaSyncController
import app.potoq.image.PotoqImageLoader
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class PotoqApplication : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var mediaSync: MediaSyncController

    override fun onCreate() {
        super.onCreate()
        mediaSync.attach(this)
        VariantInit.onCreate(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = PotoqImageLoader.build(this)
}
