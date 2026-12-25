package app.potoq.feature.search

/**
 * 글자 미리보기 창(DESIGN_SYSTEM §3.5 예외 2): 첫 일치 앞을 [before]자만 남기고 앞을 "…"로 줄인다.
 * 뒤는 한 줄 끝 말줄임에 맡기므로 결과는 "…앞 일치 뒤…" 모양이 되고 일치 글자는 줄지 않는다.
 * 일치 범위는 잘라 낸 만큼 옮긴다.
 */
internal data class SnippetWindow(val text: String, val highlights: List<IntRange>)

internal fun snippetWindow(text: String, highlights: List<IntRange>, before: Int = 6): SnippetWindow {
    val first = highlights.minOfOrNull { it.first }?.coerceIn(0, text.length) ?: return SnippetWindow(text, highlights)
    var cut = first - before
    if (cut <= 1) return SnippetWindow(text, highlights) // 1자만 줄이는 건 의미 없다
    // 낱말 중간에서 시작하지 않게: 창 안의 가장 가까운 공백 뒤로(없으면 그대로).
    val space = text.lastIndexOf(' ', first - 1)
    if (space >= cut) cut = space + 1
    val shifted = highlights.mapNotNull { r ->
        val e = r.last - cut + 1
        if (e < 1) null else (r.first - cut + 1).coerceAtLeast(1)..e
    }
    return SnippetWindow("…" + text.substring(cut), shifted)
}
