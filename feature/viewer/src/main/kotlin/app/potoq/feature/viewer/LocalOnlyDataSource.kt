package app.potoq.feature.viewer

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.IOException

/**
 * 이 기기 안의 파일만 여는 DataSource(DECISIONS L-media3). content:// 와 file:// 만 열고,
 * http·rtsp 등 그 밖의 주소는 연결 시도 없이 [IOException].
 * DefaultDataSource·DefaultMediaSourceFactory(context) 를 쓰지 않는다.
 */
@OptIn(UnstableApi::class)
class LocalOnlyDataSource(private val context: Context) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
    }

    override fun open(dataSpec: DataSpec): Long {
        val source: DataSource = when (localSchemeOf(dataSpec.uri.scheme)) {
            LocalScheme.CONTENT -> ContentDataSource(context)
            LocalScheme.FILE -> FileDataSource()
            null -> throw IOException("not a local uri")
        }
        listeners.forEach(source::addTransferListener)
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        current?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = current?.uri

    override fun close() {
        try {
            current?.close()
        } finally {
            current = null
        }
    }

    class Factory(private val context: Context) : DataSource.Factory {
        override fun createDataSource(): DataSource = LocalOnlyDataSource(context.applicationContext)
    }
}

/**
 * 파일 안 한 구간만 스트림으로 읽는다(움직이는 사진의 동영상, V-06). 복사·추출 없이 [offset]부터 [length]바이트.
 */
@OptIn(UnstableApi::class)
class RangeDataSource(private val delegate: DataSource, private val offset: Long, private val length: Long) : DataSource by delegate {
    override fun open(dataSpec: DataSpec): Long {
        val start = dataSpec.position.coerceAtMost(length)
        val remaining = length - start
        val len = if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else minOf(dataSpec.length, remaining)
        return delegate.open(dataSpec.buildUpon().setPosition(offset + start).setLength(len).build())
    }

    class Factory(private val inner: DataSource.Factory, private val offset: Long, private val length: Long) : DataSource.Factory {
        override fun createDataSource(): DataSource = RangeDataSource(inner.createDataSource(), offset, length)
    }
}

internal enum class LocalScheme { CONTENT, FILE }

/** 열어도 되는 주소 종류. content·file 만, 그 밖(http·https·rtsp·rtmp·udp·data·asset 등)은 null → 열지 않는다. */
internal fun localSchemeOf(scheme: String?): LocalScheme? = when (scheme?.lowercase()) {
    "content" -> LocalScheme.CONTENT
    "file" -> LocalScheme.FILE
    else -> null
}

/** 로컬 전용 플레이어. 미디어 소스도 직접 만든다(기본 팩토리 없이). [range] 가 있으면 그 바이트 구간만. */
@OptIn(UnstableApi::class)
fun localPlayer(context: Context, uri: Uri, range: Pair<Long, Long>? = null): ExoPlayer {
    val local: DataSource.Factory = LocalOnlyDataSource.Factory(context)
    val sourceFactory = ProgressiveMediaSource.Factory(range?.let { RangeDataSource.Factory(local, it.first, it.second) } ?: local)
    // 오디오 포커스: 음악 위에 겹쳐 나오지 않고, 전화·다른 재생이 오면 멈춘다. 이어폰을 빼면 멈춘다.
    val audio = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
    return ExoPlayer.Builder(context, sourceFactory)
        .setAudioAttributes(audio, /* handleAudioFocus = */ true)
        .setHandleAudioBecomingNoisy(true)
        .build().apply {
        setMediaSource(sourceFactory.createMediaSource(MediaItem.fromUri(uri)))
    }
}
