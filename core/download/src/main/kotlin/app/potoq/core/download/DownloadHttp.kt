package app.potoq.core.download

import android.net.TrafficStats
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * 다운로드 전용 HTTP 클라이언트(ARCHITECTURE 2.8). 쿠키·캐시 없음, 리다이렉트는 수동(홉마다 호스트 검사),
 * User-Agent 는 기기 정보 없는 고정값. HTTP/1.1 만 쓴다: 기록의 요청 줄·헤더·보낸 바이트가 실제로 쓴 글자와 같다
 * (HTTP/2 는 HPACK 으로 바꿔 쓴다). 큰 파일 몇 개라 다중화가 필요 없다.
 */
internal object DownloadHttp {
    /** 디버그 StrictMode(detectUntaggedSockets) 를 통과하는 유일한 태그. */
    const val SOCKET_TAG = 0x5070_0001

    fun userAgent(versionName: String) = "Potoq/$versionName"

    fun client(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cache(null)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .socketFactory(TaggedSocketFactory)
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

    /**
     * okhttp 5 는 연결을 자기 작업 스레드에서 연다(fast fallback). 스레드 태그만으로는 그 소켓에 닿지 않으므로
     * 소켓 fd 를 여기서 [tagged] 안에 미리 만든다(java.net.Socket 은 첫 옵션 설정 때 fd 를 만든다).
     */
    private object TaggedSocketFactory : SocketFactory() {
        private val base = SocketFactory.getDefault()

        private fun prepared(s: Socket): Socket = tagged { s.apply { soTimeout = 0 } }

        override fun createSocket(): Socket = prepared(base.createSocket())

        override fun createSocket(host: String, port: Int): Socket = tagged { base.createSocket(host, port) }

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            tagged { base.createSocket(host, port, localHost, localPort) }

        override fun createSocket(host: InetAddress, port: Int): Socket = tagged { base.createSocket(host, port) }

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            tagged { base.createSocket(address, port, localAddress, localPort) }
    }
}
