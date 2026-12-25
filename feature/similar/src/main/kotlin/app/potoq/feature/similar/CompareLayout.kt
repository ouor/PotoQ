package app.potoq.feature.similar

/** 비교 칸 배치(SC-06, 2B-15). 빈 칸 없는 후보 중 가장 작게 보이는 사진이 가장 큰 것. */
internal enum class CompareArrangement { ROWS, COLUMNS, GRID, TOP_ONE }

/**
 * @param slots 칸 순서대로 사진 번호(입력 목록 = 찍은 시각 오름차순의 번호).
 * @param topFraction [CompareArrangement.TOP_ONE] 일 때 위 칸 높이 비율(칸 사이 간격 제외).
 */
internal data class CompareLayout(val arrangement: CompareArrangement, val slots: List<Int>, val topFraction: Float = 0.5f) {
    /** 시각 순서가 깨졌는가(위 1 + 아래 2): 칸 아래 순번을 붙인다. */
    val showsOrder: Boolean get() = slots != slots.sorted()
}

internal object CompareLayouts {
    /**
     * [aspects] = 사진 가로/세로 비(0 이하는 1로 본다), [width]×[height] = 칸을 놓을 영역(px), [gap] = 칸 사이,
     * [captionPx] = 칸 아래 글줄이 차지하는 높이(사진에는 남는 높이만 쓴다).
     */
    fun choose(aspects: List<Float>, width: Float, height: Float, gap: Float, captionPx: Float): CompareLayout {
        val a = aspects.map { if (it > 0f && it.isFinite()) it else 1f }
        val n = a.size
        val inOrder = List(n) { it }
        if (n <= 1) return CompareLayout(CompareArrangement.ROWS, inOrder)
        val candidates = buildList {
            when (n) {
                2 -> { add(CompareLayout(CompareArrangement.ROWS, inOrder)); add(CompareLayout(CompareArrangement.COLUMNS, inOrder)) }
                3 -> {
                    add(CompareLayout(CompareArrangement.ROWS, inOrder))
                    add(CompareLayout(CompareArrangement.COLUMNS, inOrder))
                    // 위 칸에는 가장 가로로 긴 사진(같으면 먼저 찍은 것). 아래 둘은 시각 순서.
                    val top = a.indices.maxWith(compareBy<Int> { a[it] }.thenByDescending { it })
                    val slots = listOf(top) + inOrder.filter { it != top }
                    val best = (10..90 step 2).map { it / 100f }.maxBy { f -> smallest(CompareLayout(CompareArrangement.TOP_ONE, slots, f), a, width, height, gap, captionPx) }
                    add(CompareLayout(CompareArrangement.TOP_ONE, slots, best))
                }
                else -> {
                    add(CompareLayout(CompareArrangement.GRID, inOrder))
                    add(CompareLayout(CompareArrangement.ROWS, inOrder))
                    add(CompareLayout(CompareArrangement.COLUMNS, inOrder))
                }
            }
        }
        // 같으면 앞 후보(목록 순서)가 이긴다.
        var best = candidates.first()
        var bestArea = smallest(best, a, width, height, gap, captionPx)
        for (c in candidates.drop(1)) {
            val s = smallest(c, a, width, height, gap, captionPx)
            if (s > bestArea * 1.0001f) { best = c; bestArea = s }
        }
        return best
    }

    /** 배치에서 가장 작게 보이는 사진의 넓이(px²). */
    fun smallest(layout: CompareLayout, aspects: List<Float>, width: Float, height: Float, gap: Float, captionPx: Float): Float =
        cells(layout, width, height, gap).mapIndexed { slot, (cw, ch) -> fitArea(aspects[layout.slots[slot]], cw, ch - captionPx) }.min()

    /** 칸 순서대로 (폭, 높이). */
    fun cells(layout: CompareLayout, width: Float, height: Float, gap: Float): List<Pair<Float, Float>> {
        val n = layout.slots.size
        return when (layout.arrangement) {
            CompareArrangement.ROWS -> List(n) { width to (height - gap * (n - 1)) / n }
            CompareArrangement.COLUMNS -> List(n) { (width - gap * (n - 1)) / n to height }
            CompareArrangement.GRID -> {
                val rows = (n + 1) / 2
                List(n) { (width - gap) / 2 to (height - gap * (rows - 1)) / rows }
            }
            CompareArrangement.TOP_ONE -> {
                val usable = height - gap
                val top = usable * layout.topFraction
                listOf(width to top) + List(n - 1) { (width - gap * (n - 2)) / (n - 1) to usable - top }
            }
        }
    }

    /** 자르지 않고 맞췄을 때 보이는 넓이. */
    fun fitArea(aspect: Float, cw: Float, ch: Float): Float {
        if (cw <= 0f || ch <= 0f) return 0f
        return if (aspect > cw / ch) cw * (cw / aspect) else ch * (ch * aspect)
    }
}
