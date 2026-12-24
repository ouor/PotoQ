package app.potoq.core.download

import android.net.TrafficStats
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 다운로드 전용 HTTP 클라이언트(ARCHITECTURE 2.8). 쿠키·캐시 없음, 리다이렉트는 수동(홉마다 호스트 검사),
 * User-Agent 는 기기 정보 없는 고정값. 실제 받기 로직(이어받기·해시·기록)은 M4.
 */
internal object DownloadHttp {
    /** 디버그 StrictMode(detectUntaggedSockets) 를 통과하는 유일한 태그. */
    const val SOCKET_TAG = 0x5070_0001

    fun userAgent(versionName: String) = "Potoq/$versionName"

    fun client(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cache(null)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** 이 스레드에서 여는 소켓에 태그를 붙인다(런타임 검사, ARCHITECTURE 6장). */
    inline fun <T> tagged(block: () -> T): T {
        TrafficStats.setThreadStatsTag(SOCKET_TAG)
        try {
            return block()
        } finally {
            TrafficStats.clearThreadStatsTag()
        }
    }
}
