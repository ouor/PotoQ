package app.potoq.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** M0 임시 화면(코어 C 뼈대). 각 feature 담당이 실제 화면으로 바꾸면 이 함수를 지운다. */
@Composable
fun M0Placeholder(screen: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(screen, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)
    }
}
