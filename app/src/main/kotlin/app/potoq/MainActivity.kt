package app.potoq

import android.os.Bundle
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.ui.AppViewModel
import app.potoq.ui.PotoqApp
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    /** 모든 feature 가 등록한 화면(ADR-0011). */
    @Inject
    lateinit var entryInstallers: Set<@JvmSuppressWildcards EntryProviderInstaller>

    private val appViewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val settings by appViewModel.settings.collectAsStateWithLifecycle()
            PotoqTheme(dynamicColor = settings.dynamicColor, largeScreen = settings.largeScreen) {
                // 바탕색·글자색을 테마에서(다크 모드에서 흰 바탕에 검은 글자가 되지 않게).
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    PotoqApp(entryInstallers, appViewModel)
                }
            }
        }
    }
}
