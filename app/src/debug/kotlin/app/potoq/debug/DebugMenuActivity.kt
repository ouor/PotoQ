package app.potoq.debug

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.potoq.MainActivity
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.testing.fake.AccessScenario
import app.potoq.core.testing.fake.AnalysisScenario
import app.potoq.core.testing.fake.FakeScenario
import app.potoq.core.testing.fake.FakeScenarioStore
import app.potoq.core.testing.fake.LibrarySize
import app.potoq.core.testing.fake.ModelScenario
import app.potoq.di.BindingSelector
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.system.exitProcess

/**
 * 디버그 메뉴(디버그 빌드 전용, 런처 "Potoq 디버그" 또는
 * `adb -s s23u:42661 shell am start -n com.ouor.potoq.debug/app.potoq.debug.DebugMenuActivity`).
 *
 * - 바인딩: "가짜 데이터 우선" 전환은 앱을 다시 시작해 적용한다.
 * - 상황: 가짜 데이터의 라이브러리 크기·권한·모델·분석 상태를 바꾸면 열려 있는 화면이 바로 바뀐다.
 *   (같은 프로세스라 앱 화면으로 돌아가면 그대로 보인다. 프로세스를 다시 시작하면 기본값.)
 */
@AndroidEntryPoint
class DebugMenuActivity : ComponentActivity() {

    @Inject lateinit var selector: BindingSelector

    @Inject lateinit var scenarios: FakeScenarioStore

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            PotoqTheme {
                DebugMenu(selector, scenarios, onRestart = ::restartApp, onOpenApp = {
                    startActivity(Intent(this, MainActivity::class.java))
                })
            }
        }
    }

    private fun restartApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finishAffinity()
        exitProcess(0)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DebugMenu(
    selector: BindingSelector,
    store: FakeScenarioStore,
    onRestart: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val scenario by store.scenario.collectAsState()
    var preferFakes by remember { mutableStateOf(selector.preferFakes) }
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("바인딩", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("가짜 데이터 우선", Modifier.weight(1f))
            Switch(preferFakes, onCheckedChange = { preferFakes = it; selector.setPreferFakes(it) })
        }
        Button(onClick = onRestart) { Text("앱 다시 시작해 적용") }
        selector.snapshot().ifEmpty { null }?.forEach { c ->
            Text("${c.name}: ${if (c.usingFake) "가짜" else "실제"}${if (!c.realAvailable) " (실제 구현 없음)" else ""}",
                style = MaterialTheme.typography.bodySmall)
        } ?: Text("앱 화면을 한 번 연 뒤 다시 보면 주입된 바인딩이 보입니다.", style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()
        Text("가짜 데이터 상황", style = MaterialTheme.typography.titleMedium)
        Choice("라이브러리", LibrarySize.entries, scenario.library) { v -> store.update { it.copy(library = v) } }
        Choice("사진 권한", AccessScenario.entries, scenario.access) { v -> store.update { it.copy(access = v) } }
        Choice("분석 파일(모델)", ModelScenario.entries, scenario.model) { v -> store.update { it.copy(model = v) } }
        Choice("분석 진행", AnalysisScenario.entries, scenario.analysis) { v -> store.update { it.copy(analysis = v) } }
        Toggle("느린 응답(800ms)", scenario.latencyMs > 0) { on -> store.update { it.copy(latencyMs = if (on) 800 else 0) } }
        Toggle("시스템 확인 대화상자 경로", scenario.requireSystemConfirmation) { on -> store.update { it.copy(requireSystemConfirmation = on) } }
        Toggle("쓰기 실패", scenario.failWrites) { on -> store.update { it.copy(failWrites = on) } }
        Button(onClick = { store.set(FakeScenario()) }) { Text("기본값") }
        Button(onClick = onOpenApp) { Text("앱 열기") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T : Enum<T>> Choice(title: String, values: List<T>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            values.forEach { v -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(v.name) }) }
        }
    }
}

@Composable
private fun Toggle(title: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(value, onCheckedChange = onChange)
    }
}
