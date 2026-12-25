package app.potoq.core.designsystem.component

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.R
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.designsystem.preview.PotoqPreviews
import app.potoq.core.designsystem.preview.PreviewSurface

/** "41묶음 · 612장 · 1.2GB" 처럼 숫자만 굵게. */
fun boldNumbers(text: String): AnnotatedString = buildAnnotatedString {
    val regex = Regex("[0-9][0-9,.]*")
    var last = 0
    regex.findAll(text).forEach { m ->
        append(text.substring(last, m.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.value) }
        last = m.range.last + 1
    }
    append(text.substring(last))
}

/**
 * 정리 카드(10.5): 제목 + "41묶음 · 612장 · 1.2GB"(숫자 굵게) + 미리보기 4장 + ›.
 */
@Composable
fun CleanupCard(
    title: String,
    meta: String,
    previewCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    preview: @Composable BoxScope.(Int) -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    Text(boldNumbers(meta), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(PotoqIcons.Chevron, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (previewCount > 0) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(4) { i ->
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).clip(MaterialTheme.shapes.small)
                                .background(PotoqTheme.colors.photoPlaceholder),
                        ) { if (i < previewCount) preview(i) }
                    }
                }
            }
        }
    }
}

/**
 * 저장 공간 요약(10.5): "확보 가능" / 2.1GB / 막대(사용 중 · 확보 가능 · 남은 공간) / 범례.
 * 분수는 기기 전체 대비.
 */
@Composable
fun StorageSummaryCard(
    label: String,
    amount: String,
    usedFraction: Float,
    freeUpFraction: Float,
    legend: List<Pair<String, Color>>,
    modifier: Modifier = Modifier,
    breakdown: @Composable ColumnScope.() -> Unit = {},
) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(amount, style = MaterialTheme.typography.displaySmall)
            // 합계 바로 아래 항목별 숫자(2B-02, 정리 카드별 용량). 기본은 없음.
            breakdown()
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                val used = (usedFraction - freeUpFraction).coerceIn(0f, 1f)
                if (used > 0f) Box(Modifier.weight(used).fillMaxHeight().background(PotoqTheme.colors.storageUsed))
                if (freeUpFraction > 0f) Box(Modifier.weight(freeUpFraction.coerceIn(0.001f, 1f)).fillMaxHeight().background(PotoqTheme.colors.storageFreeUp))
                val rest = (1f - used - freeUpFraction).coerceAtLeast(0f)
                if (rest > 0f) Spacer(Modifier.weight(rest))
            }
            Spacer(Modifier.height(8.dp))
            // 숫자 범례는 자르지 않는다(3.5 예외 4): 안 들어가는 항목은 통째로 다음 줄로(200% 글자, B-m6).
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                legend.forEach { (text, color) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(10.dp).background(color, CircleShape))
                        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
                    }
                }
            }
        }
    }
}

/** 고르는 카드(10.6): RadioButton + Card(outlined, 선택 시 primary 2dp). */
@Composable
fun OptionCard(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing?.invoke()
        }
    }
}

/** 원본 후보 카드(10.5): tertiaryContainer, 96dp 썸네일 + "원본 · 6배 큼" + 해상도·용량 / 폴더·날짜 + [열기] [바구니에 담기]. */
@Composable
fun OriginalCandidateCard(
    title: String,
    line1: String,
    line2: String,
    onOpen: () -> Unit,
    onAddToBasket: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnail: @Composable BoxScope.() -> Unit,
) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(96.dp).clip(MaterialTheme.shapes.medium).background(PotoqTheme.colors.photoPlaceholder), content = thumbnail)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(line1, style = MaterialTheme.typography.bodySmall)
                Text(line2, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Button(
                        onClick = onOpen,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary),
                    ) { Text(stringResource(R.string.ds_open)) }
                    TextButton(onClick = onAddToBasket) { Text(stringResource(R.string.ds_add_to_basket)) }
                }
            }
        }
    }
}

/** 바구니 항목(10.5): 정사각, 왼쪽 위 순서 번호, 오른쪽 위 빼기 x. [dragging] 이면 들어 올린 모양. */
@Composable
fun BasketItem(
    order: Int,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    dragging: Boolean = false,
    image: @Composable BoxScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Box(
        modifier
            .aspectRatio(1f)
            .then(if (dragging) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clip(shape)
            .background(PotoqTheme.colors.photoPlaceholder),
    ) {
        image()
        Box(
            Modifier.align(Alignment.TopStart).padding(6.dp).size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("$order", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
        }
        IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd)) {
            Box(Modifier.size(32.dp).background(PotoqTheme.colors.photoBadge, CircleShape), contentAlignment = Alignment.Center) {
                Icon(PotoqIcons.Close, stringResource(R.string.ds_remove), tint = PotoqTheme.colors.onPhoto, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** 최근 보낸 앱 바로가기(10.5): 앱 아이콘 44dp + 이름, 줄 제목 없음. */
@Composable
fun ShareShortcutRow(labels: List<String>, onClick: (Int) -> Unit, modifier: Modifier = Modifier, icon: @Composable BoxScope.(Int) -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        labels.forEachIndexed { i, label ->
            // 아이콘 + 이름 칸 전체가 누르는 자리.
            Column(
                Modifier
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button, onClickLabel = label) { onClick(i) }
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(44.dp)) { icon(i) }
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/**
 * 하단 고정 영역(10.5 PickFooter/StickyFooter): surfaceContainerLow + 위 구분선.
 * [topStart] 표지("남김 2장"), [topEnd] 보조 버튼, 아래 Filled 56dp 주 버튼.
 */
@Composable
fun StickyFooter(
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    primaryEnabled: Boolean = true,
    topStart: (@Composable () -> Unit)? = null,
    topEnd: (@Composable () -> Unit)? = null,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (topStart != null || topEnd != null) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { topStart?.invoke() }
                        topEnd?.invoke()
                    }
                }
                PotoqBigButton(primaryLabel, onPrimary, enabled = primaryEnabled)
            }
        }
    }
}

/** 큰 주 버튼 56dp, 글자가 길면 2줄로 늘어난다. */
@Composable
fun PotoqBigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** "그 밖의 결과 21장" 접힌 줄(10.3). */
@Composable
fun MoreResultsRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, subtitle: String? = null) {
    OutlinedCard(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(PotoqIcons.Expand, null)
        }
    }
}

/** 결과 개수 줄(10.3): "13장" + 오른쪽 Text 버튼들. */
@Composable
fun ResultMetaRow(count: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp).then(modifier), verticalAlignment = Alignment.CenterVertically) {
        Text(count, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        actions()
    }
}

/**
 * 글자 미리보기 한 줄(10.3): 일치 구간만 matchHighlight + 굵게. 일치가 없으면 빈 줄(칸 높이 맞춤).
 * 줄임(DESIGN_SYSTEM 3.5 예외 2): 폭을 재서 **첫 일치를 가운데** 두고 양쪽을 줄인다 → `…서울우유 거래명세서…`.
 * 일치 앞은 남는 폭의 절반까지만 남기고, 뒤는 끝 줄임. 일치 글자는 줄지 않는다(가운데 줄임을 쓰면 일치가 사라진다).
 * 호출 쪽에서 글자를 미리 잘라 둘 필요가 없다(전체 글자 + 일치 범위를 그대로 넘긴다).
 */
@Composable
fun TextSnippet(text: String?, highlights: List<IntRange>, modifier: Modifier = Modifier) {
    val colors = PotoqTheme.colors
    val style = MaterialTheme.typography.bodySmall
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
        val maxPx = constraints.maxWidth
        val annotated = remember(text, highlights, maxPx, style, colors) {
            val full = text.orEmpty()
            val sorted = highlights.sortedBy { it.first }
            val first = sorted.firstOrNull()
            val cut = if (first == null || maxPx == Constraints.Infinity) {
                0
            } else {
                val s = first.first.coerceIn(0, full.length)
                val e = (first.last + 1).coerceIn(s, full.length)
                val width = { str: String, bold: Boolean ->
                    measurer.measure(str, if (bold) style.copy(fontWeight = FontWeight.SemiBold) else style, maxLines = 1, softWrap = false).size.width
                }
                if (width(full.substring(0, e), false) <= maxPx) {
                    0 // 처음부터 일치 끝까지 들어가면 앞을 줄이지 않는다
                } else {
                    val side = ((maxPx - width(full.substring(s, e), true)) / 2).coerceAtLeast(0)
                    snippetCut(full, s) { lead -> width("…$lead", false) <= side }
                }
            }
            snippetAnnotated(full, sorted, cut, SpanStyle(background = colors.matchHighlight, color = colors.onMatchHighlight, fontWeight = FontWeight.SemiBold))
        }
        Text(annotated, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 순수 함수: 일치 시작 [matchStart] 앞에서 [fits] 를 만족하는 가장 긴 꼬리를 남길 때 잘라 낼 위치(0 = 자르지 않음). */
internal fun snippetCut(full: String, matchStart: Int, fits: (String) -> Boolean): Int {
    var lo = 0
    var hi = matchStart // lo..hi: 앞에서 버릴 글자 수. 많이 버릴수록 들어간다.
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (fits(full.substring(mid, matchStart))) hi = mid else lo = mid + 1
    }
    var cut = lo
    if (cut in 1 until full.length && full[cut - 1].isHighSurrogate()) cut-- // 이모지를 반으로 자르지 않는다
    return cut
}

private fun snippetAnnotated(full: String, sorted: List<IntRange>, cut: Int, match: SpanStyle) = buildAnnotatedString {
    if (cut > 0) append("…")
    val t = full.substring(cut)
    var last = 0
    sorted.forEach { r ->
        val s = (r.first - cut).coerceIn(0, t.length)
        val e = (r.last + 1 - cut).coerceIn(s, t.length)
        append(t.substring(last.coerceAtMost(s), s))
        withStyle(match) { append(t.substring(s, e)) }
        last = e
    }
    if (last < t.length) append(t.substring(last))
}

@PotoqPreviews
@Composable
private fun CardsPreview() = PreviewSurface {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StorageSummaryCard(
            "확보 가능", "2.1GB", 0.7f, 0.1f,
            listOf("사용 중" to PotoqTheme.colors.storageUsed, "확보 가능" to PotoqTheme.colors.storageFreeUp),
        )
        CleanupCard("연속 촬영", "41묶음 · 612장 · 1.2GB", 4, {}) { SyntheticPhoto(it.toLong()) }
        OptionCard("충전할 때", selected = true, onClick = {}, trailing = { PotoqTag("권장", tone = TagTone.PRIMARY) })
        OriginalCandidateCard("원본 · 6배 큼", "4032×3024 · 3.1MB", "Camera · 12월 24일", {}, {}) { SyntheticPhoto(3) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasketItem(1, {}, Modifier.weight(1f)) { SyntheticPhoto(1) }
            BasketItem(2, {}, Modifier.weight(1f), dragging = true) { SyntheticPhoto(2) }
        }
        TextSnippet("우유 2,500원 영수증", listOf(0..1))
        MoreResultsRow("그 밖의 결과 21장", {})
        StickyFooter("15장 휴지통으로 · 62MB", {}, topStart = { PotoqTag("남김 2장", tone = TagTone.KEEP) }, topEnd = { TextButton({}) { Text("건너뛰기") } })
    }
}

