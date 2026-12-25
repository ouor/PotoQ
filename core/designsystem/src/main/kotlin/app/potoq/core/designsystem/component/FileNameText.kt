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

/**
 * 순수 함수(시험용): 다 들어가면 그대로. 아니면 앞부분 + "…" + 고정한 끝. [fits] 는 폭 판정.
 * 끝 = 확장자를 포함한 뒤 [keepEnd]자, 단 이름에 숫자 묶음(날짜·시각·번호)이 있으면 **마지막 숫자 묶음의 뒤 6자리부터**
 * (`Screenshot_20261225-151203_Instagram.jpg` → `…151203_Instagram.jpg`).
 * 끝도 다 안 들어가면 숫자 6자리와 확장자를 남기고 그 사이를 줄인다(`…151203…gram.jpg`).
 */
fun fitFileName(name: String, keepEnd: Int = 10, fits: (String) -> Boolean): String {
    if (fits(name)) return name
    val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 8 || it.length + 1 >= name.length) "" else ".$it" }
    // 숫자 묶음이 끝에서 멀면(앞쪽 날짜 + 긴 제목) 쓰지 않는다: 끝말이 더 중요하다.
    val digits = lastDigitRun(name.dropLast(ext.length))?.takeIf { name.length - (it.last + 1 - minOf(6, it.last + 1 - it.first)) <= MAX_DIGIT_TAIL }
    val tailStart = when {
        digits != null -> minOf(digits.last + 1 - minOf(6, digits.last + 1 - digits.first), name.length - maxOf(keepEnd, ext.length + 6).coerceAtMost(name.length))
        else -> name.length - maxOf(keepEnd, ext.length + 6).coerceAtMost(name.length)
    }.coerceIn(0, name.length)
    val tail = name.substring(tailStart)
    val head = name.substring(0, tailStart)
    if (fits("…$tail")) {
        var lo = 0
        var hi = head.length
        while (lo < hi) { // 들어가는 가장 긴 앞부분
            val mid = (lo + hi + 1) / 2
            if (fits(head.take(mid) + "…" + tail)) lo = mid else hi = mid - 1
        }
        if (lo > 0 && head[lo - 1].isHighSurrogate()) lo-- // 이모지 등을 반으로 자르지 않는다
        return if (lo == 0) "…$tail" else head.take(lo) + "…" + tail
    }
    // 아주 좁을 때: 숫자 6자리 + 확장자 쪽 끝을 남기고 사이를 줄인다.
    val keyDigits = digits?.let { r -> name.substring(maxOf(r.first, r.last + 1 - 6), r.last + 1) }
    val afterDigits = digits?.let { name.substring(it.last + 1) } ?: tail
    if (keyDigits != null) {
        for (k in afterDigits.length downTo ext.length.coerceAtLeast(1)) {
            val c = "…$keyDigits…${afterDigits.takeLast(k)}"
            if (fits(c)) return c
        }
        if (fits("…$keyDigits$ext")) return "…$keyDigits$ext"
    }
    return "…$tail" // 나머지는 Text 의 가운데 줄임
}

private const val MAX_DIGIT_TAIL = 24

/** 마지막 숫자 묶음(2자리 이상)의 범위. 없으면 null. */
internal fun lastDigitRun(s: String): IntRange? {
    var end = s.length - 1
    while (end >= 0) {
        if (s[end].isDigit()) {
            var start = end
            while (start > 0 && s[start - 1].isDigit()) start--
            if (end - start + 1 >= 2) return start..end
            end = start - 1
        } else {
            end--
        }
    }
    return null
}
