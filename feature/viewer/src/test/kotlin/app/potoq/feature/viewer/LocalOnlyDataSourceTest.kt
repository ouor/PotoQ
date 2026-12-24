package app.potoq.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** L-media3: 뷰어 플레이어는 이 기기 안 파일만 연다. 네트워크 주소는 열지 않는다. */
class LocalOnlyDataSourceTest {
    @Test
    fun networkSchemesAreRejected() {
        listOf("http", "https", "HTTP", "rtsp", "rtmp", "udp", "ftp", "data", "asset", "rawresource", "", null).forEach {
            assertNull("scheme=$it", localSchemeOf(it))
        }
    }

    @Test
    fun localSchemesAreAllowed() {
        assertEquals(LocalScheme.CONTENT, localSchemeOf("content"))
        assertEquals(LocalScheme.FILE, localSchemeOf("file"))
    }
}
