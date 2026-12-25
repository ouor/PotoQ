package app.potoq.core.model

/** 네트워크 사용 목적. 1차는 모델 다운로드 하나뿐이다(이 외 항목이 보이면 결함, X-09). */
enum class NetworkPurpose { MODEL_DOWNLOAD }

enum class NetworkResult { COMPLETED, FAILED, CANCELLED, RESUMED }

/**
 * 네트워크 사용 기록 한 줄(X-09): "12월 25일 21:04 · github.com · 받음 370MB · 보냄 0바이트 · 완료".
 * [bytesSent] 는 실제로 보낸 요청 줄 + 헤더를 HTTP/1.1 글자로 센 크기(본문 업로드는 없다). 보내기 전에 끊기면 0.
 * [requestHeaders] 는 보낸 순서 그대로의 헤더. 자격 증명 헤더가 생기면 값은 [SentHeader.HIDDEN]. 기록이 없던 예전 줄은 빈 목록.
 * [bytesSent] 는 **HTTP 수준**이다: 받기는 HTTP/1.1 만 쓰므로 TLS 안으로 실제로 쓴 글자 수와 같고, TLS·TCP 바이트는 들어가지 않는다(2B-20).
 * [url] 은 `https://호스트/경로`, [requestLine] 은 `GET /경로 HTTP/1.1`. 쿼리(서명된 임시 주소의 토큰)는 둘 다
 * `?(hidden)` 으로 가리지만 [bytesSent] 에는 실제 길이로 들어 있다. [requestLine] 이 null 이면 보내기 전에 끊겼거나 예전 줄.
 */
data class NetworkLogEntry(
    val id: Long,
    val timestamp: Long,
    val purpose: NetworkPurpose,
    val host: String,
    val path: String,
    val bytesReceived: Long,
    val bytesSent: Long,
    val httpStatus: Int?,
    val result: NetworkResult,
    val durationMs: Long,
    val requestHeaders: List<SentHeader> = emptyList(),
    val url: String = "https://$host$path",
    val requestLine: String? = null,
)

/** 보낸 요청 헤더 한 줄("User-Agent: Potoq/1.0"). */
data class SentHeader(val name: String, val value: String) {
    companion object {
        /** 자격 증명 헤더의 값 자리. 이름만 남긴다. */
        const val HIDDEN = "(hidden)"
    }
}

/**
 * 앱 설정(SC-14). 분석 조건은 [AnalysisStatus.policy] 로 보고 `AnalysisRepository.setPolicy` 로 바꾼다.
 *
 * @property largeScreen X-05 "큰 화면": 기본 3열, 버튼 56dp, 동작 막대 글자.
 * @property photosOnly 사진 탭 "전체 / 사진만" 마지막 선택(L-15, 유지됨).
 * @property stripLocationByDefault 바구니·공유 "위치 정보 빼기" 기본값(B-04). 새로 설치하면 켜짐(S2-40), 기존 설치는 그 전 값(꺼짐) 유지.
 * @property gridColumns 사진 탭 마지막 핀치 단계(3/4/6, 월별은 [monthlyGrid]).
 */
data class Settings(
    val largeScreen: Boolean = false,
    val photosOnly: Boolean = false,
    val stripLocationByDefault: Boolean = true,
    val gridColumns: Int = 4,
    val monthlyGrid: Boolean = false,
    val defaultGalleryPromptShown: Boolean = false,
    val manageMediaPromptShown: Boolean = false,
    /** 정리 "오래된 캡처" 기준일: 30 / 90 / 180. UI 는 CandidateParams(oldCaptureDays) 를 summary·candidates 둘 다에 넘긴다. */
    val oldCaptureDays: Int = 90,
    /** 기본은 Potoq 색. 켜면 Material You. */
    val dynamicColor: Boolean = false,
    /** 첫 실행 마지막 단계를 지나면(받기를 미뤄도) true. 권한 상태로 첫 실행을 판단하지 않는다. */
    val onboardingDone: Boolean = false,
    /** 최근 검색 저장(S2-41). 끄면 새로 저장하지 않고, 끄는 순간 저장된 기록을 지운다. */
    val saveSearchHistory: Boolean = true,
)

/** 저장 공간(X-07). */
data class StorageUsage(
    val analysisDataBytes: Long,
    val thumbnailCacheBytes: Long,
    val modelBytes: Long,
    val preparedCacheBytes: Long,
    val deviceFreeBytes: Long,
    val deviceTotalBytes: Long,
)
