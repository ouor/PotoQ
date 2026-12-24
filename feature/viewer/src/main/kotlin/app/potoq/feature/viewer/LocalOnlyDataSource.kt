package app.potoq.feature.viewer

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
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
        val source: DataSource = when (dataSpec.uri.scheme) {
            "content" -> ContentDataSource(context)
            "file" -> FileDataSource()
            else -> throw IOException("not a local uri")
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

/** 로컬 전용 플레이어. 미디어 소스도 직접 만든다(기본 팩토리 없이). */
@OptIn(UnstableApi::class)
fun localPlayer(context: Context, uri: Uri): ExoPlayer {
    val sourceFactory = ProgressiveMediaSource.Factory(LocalOnlyDataSource.Factory(context))
    return ExoPlayer.Builder(context, sourceFactory).build().apply {
        setMediaSource(sourceFactory.createMediaSource(MediaItem.fromUri(uri)))
    }
}
