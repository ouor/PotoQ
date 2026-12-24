package app.potoq

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.ui.PotoqApp
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    /** 모든 feature 가 등록한 화면(ADR-0011). */
    @Inject
    lateinit var entryInstallers: Set<@JvmSuppressWildcards EntryProviderInstaller>

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            PotoqTheme {
                PotoqApp(entryInstallers)
            }
        }
    }
}
