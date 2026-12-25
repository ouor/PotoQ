package app.potoq.core.designsystem.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

/**
 * 첫 실행 페이지(10.6): 위 32 / 좌우 24, 명사형 제목, 할 일을 보여주는 시각 요소, 아래 56dp Filled (+ Text 보조).
 * 설명 문단·페이지 점 없음.
 */
@Composable
fun OnboardingPage(
    title: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    primaryEnabled: Boolean = true,
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {},
    header: (@Composable ColumnScope.() -> Unit)? = null,
    /** 주 버튼 바로 아래 한 줄 정보(예: 받는 곳 "github.com", 2B-17). 안내 문장은 넣지 않는다. */
    primaryCaption: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.padding(top = 8.dp)) { Icon(PotoqIcons.Back, stringResource(R.string.ds_back)) }
            } else {
                Spacer(Modifier.height(32.dp))
            }
            header?.invoke(this)
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(16.dp))
            content()
            Spacer(Modifier.height(24.dp))
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            PotoqBigButton(primaryLabel, onPrimary, enabled = primaryEnabled)
            if (primaryCaption != null) {
                Text(
                    primaryCaption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
            if (secondaryLabel != null) {
                TextButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp)) {
                    Text(secondaryLabel, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@PotoqPreviews
@Composable
private fun OnboardingPreview() = PreviewSurface {
    OnboardingPage("찾기 기능 받기", "찾기 기능 받기 · 370MB", {}, onBack = {}, secondaryLabel = "나중에") {
        Text("370MB", style = MaterialTheme.typography.displaySmall)
    }
}
