package app.potoq.core.media.thumb

import android.content.ContentResolver
import android.content.Context
import android.os.CancellationSignal
import android.util.Size
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.size.pxOrElse
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.job
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/**
 * 그리드·목록 썸네일(ADR-0009 r2). Coil 3 모델 = [MediaRef] — UI 는 `AsyncImage(model = ref)` 만 쓴다.
 *
 * - `ContentResolver.loadThumbnail`(시스템 썸네일 캐시)을 크기 버킷 2개(256/512 px)로.
 * - **뷰어에는 쓰지 않는다**: 뷰어는 원본 content URI 를 Coil 기본 경로/telephoto 서브샘플링으로(#167).
 * - 메모리 캐시 키 = id + 버킷. 내용이 바뀐·지워진 사진은 동기화가 끝날 때([invalidate]) 지운다(뷰어 원본 키도 함께).
 */
object MediaThumbnails {
    const val SMALL = 256
    const val LARGE = 512

    fun bucketFor(options: Options): Int {
        val w = options.size.width.pxOrElse { LARGE }
        val h = options.size.height.pxOrElse { LARGE }
        return if (maxOf(w, h) <= SMALL) SMALL else LARGE
    }

    fun memoryKey(ref: MediaRef, bucket: Int) = "t:${ref.id}:$bucket"

    /**
     * 지워진·바뀐 사진의 메모리 캐시 항목 제거: 썸네일(`t:<id>:*`)과 뷰어 원본(content URI 키). 키에 크기 등 extras 가
     * 붙으므로 키 문자열로 찾아 지운다. 편집기가 같은 `_id` 로 덮어쓴 사진이 옛 모습으로 남지 않게 한다.
     */
    fun invalidate(loader: ImageLoader, ids: Collection<Long>) {
        val cache = loader.memoryCache ?: return
        if (ids.isEmpty()) return
        val wanted = ids.toHashSet()
        cache.keys.filter { idOfKey(it.key) in wanted }.forEach(cache::remove)
    }

    /** 이 객체가 만든 모든 로더에서 [invalidate]. 동기화가 바뀐·지운 id 로 부른다. */
    fun invalidate(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        loaders.removeAll { it.get() == null }
        loaders.forEach { ref -> ref.get()?.let { invalidate(it, ids) } }
    }

    /** 썸네일 키 또는 MediaStore content URI 키의 id. 아니면 null. */
    internal fun idOfKey(key: String): Long? = when {
        key.startsWith("t:") -> key.substring(2).substringBefore(':').toLongOrNull()
        key.startsWith("content://media/") -> key.substringAfterLast('/').substringBefore('?').toLongOrNull()
        else -> null
    }

    /** 그리드 디코딩 전용 스레드 4개(분석 디코딩 풀과 별도, ARCHITECTURE 2.9). */
    val gridDispatcher = Executors.newFixedThreadPool(4) { r ->
        Thread(r, "potoq-thumb-${counter.incrementAndGet()}")
    }.asCoroutineDispatcher()
    private val counter = AtomicInteger()

    /**
     * Potoq 기본 ImageLoader 설정: [MediaRef]·[ForeignImage] Fetcher·Keyer, 메모리 캐시 힙 25%, 그리드 전용 스레드.
     * 디스크 캐시는 끈다(시스템 썸네일 캐시를 쓴다, ARCHITECTURE 2.9 r4). 네트워크 Fetcher 없음(ADR-0007).
     * [configure] 는 `:app` 이 덧붙일 것(디버그 가짜 이미지 등). 디스크 캐시를 다시 켜지 않는다.
     */
    fun newImageLoader(
        context: Context,
        /** `:app` 이 덧붙일 구성요소(디버그 가짜 이미지 인터셉터 등). 우리 Fetcher·Keyer 와 같은 등록부에 들어간다. */
        components: ComponentRegistry.Builder.() -> Unit = {},
        configure: ImageLoader.Builder.() -> Unit = {},
    ): ImageLoader =
        // 로더는 한 번만 만든다. 만든 로더의 components 는 그 로더의 EngineInterceptor 까지 담은 완성본이라,
        // 그것으로 다시 만들면 앞 로더의 엔진이 먼저 요청을 받아 MediaRef Fetcher 를 못 찾는다(0.8.1 썸네일 전부 깨짐).
        ImageLoader.Builder(context)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .apply(configure)
            .components {
                components()
                add(ThumbnailFetcher.Factory(context.contentResolver))
                add(ThumbnailKeyer())
                add(ForeignImageFetcher.Factory(context.contentResolver))
                add(ForeignImageKeyer())
            }
            .diskCache(null)
            .fetcherCoroutineContext(gridDispatcher)
            .build()
            .also { loaders += java.lang.ref.WeakReference(it) }

    private val loaders = java.util.concurrent.CopyOnWriteArrayList<java.lang.ref.WeakReference<ImageLoader>>()

    /** 이 객체가 만든 로더들의 메모리 캐시를 비운다(설정 > 저장 공간 "썸네일 캐시 비우기"). */
    fun clearMemoryCaches() {
        loaders.removeAll { it.get() == null }
        loaders.forEach { it.get()?.memoryCache?.clear() }
    }
}

class ThumbnailKeyer : Keyer<MediaRef> {
    override fun key(data: MediaRef, options: Options): String = MediaThumbnails.memoryKey(data, MediaThumbnails.bucketFor(options))
}

class ThumbnailFetcher(
    private val ref: MediaRef,
    private val options: Options,
    private val resolver: ContentResolver,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val px = MediaThumbnails.bucketFor(options)
        val uri = MediaStoreScanner.contentUri(ref.id, if (ref.kind == MediaKind.VIDEO) MediaTypes.VIDEO else MediaTypes.IMAGE)
        val signal = CancellationSignal()
        val handle = coroutineContext.job.invokeOnCompletion { if (it != null) signal.cancel() }
        val bitmap = try {
            // fetcherCoroutineContext = gridDispatcher 위에서 돈다(막는 호출).
            resolver.loadThumbnail(uri, Size(px, px), signal)
        } finally {
            handle.dispose()
        }
        return ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory(private val resolver: ContentResolver) : Fetcher.Factory<MediaRef> {
        override fun create(data: MediaRef, options: Options, imageLoader: ImageLoader): Fetcher = ThumbnailFetcher(data, options, resolver)
    }
}
