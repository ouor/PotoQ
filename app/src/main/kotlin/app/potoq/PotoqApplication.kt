package app.potoq

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class PotoqApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        VariantInit.onCreate(this)
    }
}
