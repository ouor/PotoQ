package app.potoq.core.designsystem.component

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints

/**
 * 파일 이름 한 줄(DESIGN_SYSTEM 3.5). 넘치면 가운데를 줄이되 **끝을 고정**한다:
 * 확장자를 포함한 뒤 [keepEnd]자(확장자가 길면 확장자 + 6자)는 항상 보이고, 남는 폭만큼 앞을 채운다.
 * 예: `KakaoTalk_2026…151203.jpg`. 폭을 직접 재므로 글꼴 크기·글꼴이 바뀌어도 맞는다.
 * 장수·용량 같은 꼬리는 이 Text 에 붙이지 말고 따로 둔다.
 */
@Composable
fun PotoqFileNameText(
    name: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    keepEnd: Int = 10,
) {
    val measurer = rememberTextMeasurer()
    val merged = LocalTextStyle.current.merge(style)
    BoxWithConstraints(modifier) {
        val maxPx = constraints.maxWidth
        val shown = remember(name, merged, maxPx) {
            if (maxPx == Constraints.Infinity) name else fitFileName(name, keepEnd) { s ->
                measurer.measure(s, merged, maxLines = 1, softWrap = false).size.width <= maxPx
            }
        }
        // 남은 경우(아주 좁은 폭)에도 끝이 보이도록 가운데 줄임을 안전망으로 둔다.
        Text(shown, style = merged, color = color, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, softWrap = false)
    }
}

/** 순수 함수(시험용): 다 들어가면 그대로, 아니면 앞부분 + "…" + 고정한 끝. [fits] 는 폭 판정. */
fun fitFileName(name: String, keepEnd: Int = 10, fits: (String) -> Boolean): String {
    if (fits(name)) return name
    val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 8) "" else ".$it" }
    val tailLen = maxOf(keepEnd, ext.length + 6).coerceAtMost(name.length)
    val tail = name.takeLast(tailLen)
    val head = name.dropLast(tailLen)
    if (!fits("…$tail")) return "…$tail" // 끝만으로도 넘치면 끝을 우선(나머지는 Text 의 가운데 줄임)
    var lo = 0
    var hi = head.length
    while (lo < hi) { // 들어가는 가장 긴 앞부분
        val mid = (lo + hi + 1) / 2
        if (fits(head.take(mid) + "…" + tail)) lo = mid else hi = mid - 1
    }
    if (lo > 0 && head[lo - 1].isHighSurrogate()) lo-- // 이모지 등을 반으로 자르지 않는다
    return head.take(lo) + "…" + tail
}
