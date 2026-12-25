package app.potoq.core.media.decode

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.media.boundary.DecodeFailure
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.DecodeResult
import app.potoq.core.media.boundary.DecodedImage
import app.potoq.core.media.boundary.GeoPoint
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.media.boundary.VideoFrame
import app.potoq.core.media.log.MediaLog
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.media.sync.MediaSyncController
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 분석 입력 디코더(경계 MediaDecoder, 코어 B → A). ARCHITECTURE 2.6·2.7·spikes 3장.
 *
 * - 이미지: `ImageDecoder`(JPEG·HEIC·AVIF·WebP·PNG·GIF 첫 장·DNG), EXIF 회전은 ImageDecoder 가 적용한다.
 *   2의 거듭제곱 샘플링(짧은 변 ≥ 224, detail 이면 긴 변 ≥ detailMaxSide 유지) → 224×224 bilinear 직접 축소(자르기 없음).
 * - 동영상: `MediaMetadataRetriever.getScaledFrameAtTime(OPTION_CLOSEST_SYNC)` 10%·50%·90%, 전부 실패하면 MediaStore 썸네일.
 * - 스레드: 분석 전용 고정 풀 4개. 앱이 보이는 동안은 동시에 1개만(그리드 썸네일과 경쟁하지 않게).
 */
@Singleton
class AndroidMediaDecoder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val controller: MediaSyncController,
) : MediaDecoder {

    private val resolver: ContentResolver get() = context.contentResolver
    private val visibleGate = Semaphore(1)

    private suspend fun <T> onPool(block: suspend () -> T): T = withContext(POOL) {
        if (controller.isVisible) visibleGate.withPermit { block() } else block()
    }

    override suspend fun decode(ref: MediaRef, request: DecodeRequest): DecodeResult<DecodedImage> {
        if (ref.kind == MediaKind.VIDEO) {
            return when (val frames = decodeVideoFrames(ref, request, listOf(0.5f))) {
                is DecodeResult.Ok -> DecodeResult.Ok(frames.value.first().image)
                is DecodeResult.Failed -> frames
            }
        }
        val t = System.nanoTime()
        return onPool { guarded { decodeImage(ImageDecoder.createSource(resolver, uriOf(ref)), request) } }
            .logged("image", ref.id, t) { "${it.sourceWidth}x${it.sourceHeight} embed=${it.embed != null} detail=${it.detail?.let { d -> "${d.width}x${d.height}" }}" }
    }

    override suspend fun decodeExternal(uri: String, request: DecodeRequest): DecodeResult<DecodedImage> {
        val t = System.nanoTime()
        // 외부 uri 는 경로가 들어 있을 수 있어 로그에 쓰지 않는다.
        // provider 스트림이 끝나지 않으면 디코딩 풀 스레드가 영영 묶이므로, 먼저 풀 밖에서 시간·크기 한도 안에 읽는다.
        val bytes = try {
            BoundedRead.read(EXTERNAL_TIMEOUT_MS, EXTERNAL_MAX_BYTES) { cancel ->
                // 열기도 한도 안: provider 가 열기에서 멈추면 CancellationSignal 로 깨운다.
                val signal = android.os.CancellationSignal()
                cancel.onCancel { signal.cancel() }
                val afd = resolver.openAssetFileDescriptor(Uri.parse(uri), "r", signal) ?: throw FileNotFoundException("no stream")
                afd.createInputStream() to afd.length.takeIf { it >= 0 }
            }
        } catch (e: ReadTimeoutException) {
            return DecodeResult.Failed(DecodeFailure.IO, retryable = false, detail = "Timeout").logged("external", null, t) { "" }
        } catch (e: ReadTooLargeException) {
            return DecodeResult.Failed(DecodeFailure.OUT_OF_MEMORY, retryable = false, detail = "TooLarge").logged("external", null, t) { "" }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            return guarded<DecodedImage> { throw e }.logged("external", null, t) { "" }
        }
        return onPool { guarded { decodeImage(ImageDecoder.createSource(bytes), request) } }
            .logged("external", null, t) { "${it.sourceWidth}x${it.sourceHeight}" }
    }

    override suspend fun decodeVideoFrames(ref: MediaRef, request: DecodeRequest, positions: List<Float>): DecodeResult<List<VideoFrame>> {
        val t = System.nanoTime()
        return decodeVideoFramesInner(ref, request, positions).logged("video", ref.id, t) { "frames=${it.size}/${positions.size}" }
    }

    private suspend fun decodeVideoFramesInner(ref: MediaRef, request: DecodeRequest, positions: List<Float>): DecodeResult<List<VideoFrame>> =
        onPool {
            guarded {
                val uri = uriOf(ref)
                val frames = ArrayList<VideoFrame>(positions.size)
                MediaMetadataRetriever().use { mmr ->
                    mmr.setDataSource(context, uri)
                    val durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val target = request.detailMaxSide ?: EMBED_FRAME_SIDE
                    positions.forEachIndexed { i, p ->
                        coroutineContext.ensureActive()
                        val timeMs = (durationMs * p).toLong()
                        val frame = runCatching {
                            mmr.getScaledFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, target, target)
                        }.getOrNull() ?: return@forEachIndexed
                        frames += VideoFrame(i, timeMs, outputsFrom(frame.toSoftware(), request, frame.width, frame.height))
                    }
                }
                if (frames.isEmpty()) {
                    val thumb = resolver.loadThumbnail(uri, Size(THUMB_FALLBACK, THUMB_FALLBACK), null)
                    frames += VideoFrame(0, 0, outputsFrom(thumb.toSoftware(), request, thumb.width, thumb.height))
                }
                frames
            }
        }

    override suspend fun readLocation(ref: MediaRef): DecodeResult<GeoPoint?> {
        if (ref.kind == MediaKind.VIDEO) return DecodeResult.Ok(null)
        return onPool {
            guarded {
                val original = MediaStore.setRequireOriginal(uriOf(ref))
                resolver.openInputStream(original)?.use { input ->
                    ExifInterface(input).latLong?.let { (lat, lon) ->
                        GeoPoint((lat * 1e7).roundToInt(), (lon * 1e7).roundToInt())
                    }
                }
            }
        }
    }

    private fun decodeImage(source: ImageDecoder.Source, request: DecodeRequest): DecodedImage {
        var srcW = 0
        var srcH = 0
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            srcW = info.size.width
            srcH = info.size.height
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(sampleSize(srcW, srcH, request))
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        return outputsFrom(decoded.toSoftware(), request, srcW, srcH)
    }

    /** 한 디코딩 결과에서 요청된 출력을 만든다. 원본 비트맵은 쓰지 않으면 반납. */
    private fun outputsFrom(decoded: Bitmap, request: DecodeRequest, srcW: Int, srcH: Int): DecodedImage {
        val detail = request.detailMaxSide?.let { max ->
            val long = maxOf(decoded.width, decoded.height)
            if (long <= max) decoded else {
                val scale = max.toFloat() / long
                Bitmap.createScaledBitmap(decoded, (decoded.width * scale).roundToInt().coerceAtLeast(1), (decoded.height * scale).roundToInt().coerceAtLeast(1), true)
            }
        }
        val embed = if (request.embed) embedFrom(decoded) else null
        if (decoded !== detail && decoded !== embed) decoded.recycle()
        return DecodedImage(embed, detail, srcW, srcH)
    }

    /**
     * 임베딩 입력은 디코딩 요청 조합과 상관없이 같은 절차로 만든다(색인 벡터와 질의 벡터가 같은 전처리를 거치게).
     * 짧은 변이 [EMBED_SIDE]×2 미만이 될 때까지 필터를 켜고 1/2씩 줄인 뒤 224×224 로 마지막 축소를 한다.
     * 한 번에 4배 넘게 bilinear 로 줄이면(2×2 탭) 무늬·글자에 계단 현상이 생긴다(ml 리뷰 M5).
     */
    private fun embedFrom(decoded: Bitmap): Bitmap {
        var cur = decoded
        repeat(embedHalvings(decoded.width, decoded.height)) {
            val next = Bitmap.createScaledBitmap(cur, (cur.width / 2).coerceAtLeast(1), (cur.height / 2).coerceAtLeast(1), true)
            if (cur !== decoded) cur.recycle()
            cur = next
        }
        val out = Bitmap.createScaledBitmap(cur, EMBED_SIDE, EMBED_SIDE, true)
        if (cur !== decoded && cur !== out) cur.recycle()
        return out
    }

    /** 성공은 d(항목별 세부), 실패는 원인(예외 종류)과 함께 e — 같은 원인은 1분에 한 번. id 만 쓰고 경로는 쓰지 않는다. */
    private inline fun <T> DecodeResult<T>.logged(kind: String, id: Long?, startNs: Long, crossinline detail: (T) -> String): DecodeResult<T> {
        val ms = (System.nanoTime() - startNs) / 1_000_000
        when (this) {
            is DecodeResult.Ok -> PotoqLog.d(MediaLog.MEDIA) { "decode $kind id=${id ?: "-"} ${ms}ms ${detail(value)}" }
            is DecodeResult.Failed -> MediaLog.eThrottled(MediaLog.MEDIA, "decode:$kind:$reason:${this.detail}") {
                "decode $kind failed id=${id ?: "-"} reason=$reason cause=${this.detail ?: "-"} retryable=$retryable ${ms}ms"
            }
        }
        return this
    }

    private inline fun <T> guarded(block: () -> T): DecodeResult<T> = try {
        DecodeResult.Ok(block())
    } catch (e: FileNotFoundException) {
        DecodeResult.Failed(DecodeFailure.NOT_FOUND, retryable = false, detail = e.javaClass.simpleName)
    } catch (e: SecurityException) {
        DecodeResult.Failed(DecodeFailure.NO_PERMISSION, retryable = false, detail = e.javaClass.simpleName)
    } catch (e: ImageDecoder.DecodeException) {
        DecodeResult.Failed(DecodeFailure.UNSUPPORTED, retryable = false, detail = e.javaClass.simpleName)
    } catch (e: OutOfMemoryError) {
        DecodeResult.Failed(DecodeFailure.OUT_OF_MEMORY, retryable = true, detail = null)
    } catch (e: IOException) {
        DecodeResult.Failed(DecodeFailure.IO, retryable = true, detail = e.javaClass.simpleName)
    } catch (e: IllegalArgumentException) {
        DecodeResult.Failed(DecodeFailure.UNSUPPORTED, retryable = false, detail = e.javaClass.simpleName)
    } catch (e: RuntimeException) {
        // MediaMetadataRetriever 는 손상 파일에 RuntimeException 을 던진다.
        if (e is kotlinx.coroutines.CancellationException) throw e
        DecodeResult.Failed(DecodeFailure.UNSUPPORTED, retryable = false, detail = e.javaClass.simpleName)
    }

    private fun uriOf(ref: MediaRef): Uri =
        MediaStoreScanner.contentUri(ref.id, if (ref.kind == MediaKind.VIDEO) MediaTypes.VIDEO else MediaTypes.IMAGE)

    companion object {
        const val EMBED_SIDE = 224
        private const val EMBED_FRAME_SIDE = 448
        private const val THUMB_FALLBACK = 512

        /** 외부(공유로 받은) 사진: 이 시간 안에 스트림이 끝나지 않으면 실패(B-M6 리뷰). */
        const val EXTERNAL_TIMEOUT_MS = 10_000L

        /** 외부 사진을 메모리로 읽는 한도. */
        const val EXTERNAL_MAX_BYTES = 64L shl 20
        private val threadId = AtomicInteger()
        private val POOL = Executors.newFixedThreadPool(4) { r ->
            Thread(r, "potoq-decode-${threadId.incrementAndGet()}").apply { priority = Thread.NORM_PRIORITY - 1 }
        }.asCoroutineDispatcher()

        /** [embedFrom] 의 1/2 축소 횟수: 짧은 변이 [EMBED_SIDE]×2 미만이 될 때까지. */
        fun embedHalvings(width: Int, height: Int): Int {
            var short = minOf(width, height)
            var n = 0
            while (short / 2 >= EMBED_SIDE) {
                short /= 2
                n++
            }
            return n
        }

        /** 2의 거듭제곱 샘플링: 짧은 변 ≥ 224, detail 이면 긴 변 ≥ detailMaxSide(원본이 더 작으면 1). */
        fun sampleSize(width: Int, height: Int, request: DecodeRequest): Int {
            val short = minOf(width, height)
            val long = maxOf(width, height)
            var s = 1
            while (true) {
                val next = s * 2
                val okEmbed = !request.embed || short / next >= EMBED_SIDE
                val okDetail = request.detailMaxSide == null || long / next >= request.detailMaxSide
                if (!(okEmbed && okDetail) || short / next < 1) return s
                s = next
            }
        }
    }
}

/** 픽셀을 읽을 수 있는 ARGB_8888 로(HARDWARE·F16·1010102 이면 복사). */
private fun Bitmap.toSoftware(): Bitmap =
    if (config != Bitmap.Config.ARGB_8888) copy(Bitmap.Config.ARGB_8888, false).also { recycle() } else this
