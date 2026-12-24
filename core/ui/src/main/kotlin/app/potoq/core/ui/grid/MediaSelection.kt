package app.potoq.core.ui.grid

import androidx.compose.runtime.Immutable
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef

/**
 * 선택 상태(L-04, L-05). 화면 ViewModel 이 가지고 그리드에 내려준다.
 * 날짜별 선택 수(머리글 원 상태)와 용량 합(선택 막대 부제목)을 함께 기억한다.
 * 그날 전체 선택처럼 [MediaItem] 없이 들어온 사진은 용량을 모른다([Entry.bytes] = 0).
 */
@Immutable
class MediaSelection private constructor(private val map: Map<MediaRef, Entry>) {
    data class Entry(val dayKey: Int, val bytes: Long)

    val count: Int get() = map.size
    val isEmpty: Boolean get() = map.isEmpty()
    val refs: Set<MediaRef> get() = map.keys
    val totalBytes: Long by lazy { map.values.sumOf { it.bytes } }
    private val perDay: Map<Int, Int> by lazy { map.values.groupingBy { it.dayKey }.eachCount() }

    operator fun contains(ref: MediaRef): Boolean = ref in map

    fun countInDay(dayKey: Int): Int = perDay[dayKey] ?: 0

    fun refsInDay(dayKey: Int): List<MediaRef> = map.filterValues { it.dayKey == dayKey }.keys.toList()

    fun toggle(item: MediaItem): MediaSelection =
        if (item.ref in map) MediaSelection(map - item.ref) else plus(listOf(item))

    fun plus(items: Collection<MediaItem>): MediaSelection =
        MediaSelection(map + items.associate { it.ref to Entry(it.dayKey, it.sizeBytes) })

    fun minus(refs: Collection<MediaRef>): MediaSelection = MediaSelection(map - refs.toSet())

    /** 날짜 단위로 들어온 refs(용량 모름). 이미 있는 항목은 그대로 둔다. */
    fun plusRefs(dayKey: Int, refs: Collection<MediaRef>): MediaSelection =
        MediaSelection(map + refs.filterNot { it in map }.associateWith { Entry(dayKey, 0) })

    /** [refs] 만 남긴다(전체 선택 결과 등). */
    fun retain(refs: Set<MediaRef>): MediaSelection = MediaSelection(map.filterKeys { it in refs })

    override fun equals(other: Any?) = other is MediaSelection && other.map == map
    override fun hashCode() = map.hashCode()

    companion object {
        val EMPTY = MediaSelection(emptyMap())
    }
}
