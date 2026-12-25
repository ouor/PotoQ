package app.potoq.core.media.thumb

import android.content.ContentResolver
import android.net.Uri
import android.os.CancellationSignal
import app.potoq.core.media.decode.AndroidMediaDecoder
import app.potoq.core.media.decode.BoundedRead
import app.potoq.core.media.decode.ReadTimeoutException
import app.potoq.core.media.decode.ReadTooLargeException
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import java.io.FileNotFoundException
import java.io.IOException
import okio.Buffer

/**
 * 다른 앱이 넘긴 사진(VIEW 인텐트의 content uri)을 뷰어에 띄울 때의 Coil 모델(보안 리뷰 c2 #2).
 * 우리 MediaStore 사진은 그대로 Coil 기본 경로를 쓰고, 이 감싼 타입만 [ForeignImageFetcher] 로 간다.
 */
data class ForeignImage(val uri: String)

/**
 * provider 가 끝나지 않거나 아주 큰 스트림을 주어도 뷰어가 묶이지 않게 [BoundedRead] 한도(10 s, 64 MB, 열기 포함) 안에서 읽는다.
 * 한도를 넘거나 못 열면 던져서 요청을 실패시킨다(뷰어는 깨진 사진 표시). 예외 메시지에 uri 를 넣지 않는다.
 */
class ForeignImageFetcher(
    private val data: ForeignImage,
    private val options: Options,
    private val resolver: ContentResolver,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bytes = try {
            BoundedRead.read(AndroidMediaDecoder.EXTERNAL_TIMEOUT_MS, AndroidMediaDecoder.EXTERNAL_MAX_BYTES) { cancel ->
                val signal = CancellationSignal()
                cancel.onCancel { signal.cancel() }
                val afd = resolver.openAssetFileDescriptor(Uri.parse(data.uri), "r", signal) ?: throw FileNotFoundException("no stream")
                afd.createInputStream() to afd.length.takeIf { it >= 0 }
            }
        } catch (e: ReadTimeoutException) {
            throw e
        } catch (e: ReadTooLargeException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // provider 예외 메시지에는 uri·경로가 들어 있을 수 있다: 종류만 남긴다.
            throw IOException("foreign open failed: ${e.javaClass.simpleName}")
        }
        val buffer = Buffer().apply { write(bytes) }
        return SourceFetchResult(
            source = ImageSource(source = buffer, fileSystem = options.fileSystem),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    class Factory(private val resolver: ContentResolver) : Fetcher.Factory<ForeignImage> {
        override fun create(data: ForeignImage, options: Options, imageLoader: ImageLoader): Fetcher = ForeignImageFetcher(data, options, resolver)
    }
}

/** 같은 uri 를 다시 열면 메모리 캐시에서. 키는 캐시 안에만 있고 로그에 쓰지 않는다. */
class ForeignImageKeyer : Keyer<ForeignImage> {
    override fun key(data: ForeignImage, options: Options): String = "f:${data.uri}"
}
