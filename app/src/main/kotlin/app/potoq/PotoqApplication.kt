package app.potoq

import android.app.Application
import app.potoq.core.common.init.AppInitializer
import app.potoq.image.PotoqImageLoader
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class PotoqApplication : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var initializers: Set<@JvmSuppressWildcards AppInitializer>

    override fun onCreate() {
        super.onCreate()
        initializers.forEach { it.init() }
        VariantInit.onCreate(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = PotoqImageLoader.build(this)
}
