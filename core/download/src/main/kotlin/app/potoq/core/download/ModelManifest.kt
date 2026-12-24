package app.potoq.core.download

/** 압축 방식(파일별 gzip, ADR-0010). */
enum class Compression { NONE, GZIP }

/**
 * 묶음 안 파일 하나. [path] 는 설치 폴더(`noBackupFilesDir/models/<BUNDLE_ID>/`) 기준 상대 경로.
 * [sha256] = 풀린 원본, [compressedSha256] = 받는 파일(gzip). 둘 다 맞아야 설치한다.
 */
data class ModelFile(
    val path: String,
    val size: Long,
    val sha256: String,
    val urls: List<String>,
    val compression: Compression,
    val compressedSize: Long,
    val compressedSha256: String,
)

/** 질의 벡터 재양자화 상수(ARCHITECTURE 2.2). */
data class TokenEmbedParams(val u16Scale: Double, val u16ZeroPoint: Int)

/**
 * 모델 묶음 manifest — **주소 교체 지점은 여기 하나**(ARCHITECTURE 2.8, ADR-0010).
 *
 * 값은 `tools/model-bundle`(코어 A)이 생성한 결과를 그대로 붙여넣는다. M0 에는 파일 목록이 비어 있고,
 * 묶음이 만들어지면(M1) 크기·해시가 채워진다. 저장소 주소는 M4 전에 `<org>/potoq` 만 바꾼다(Q-A5).
 * 디버그 사이드로더도 이 해시로 adb 주입 파일을 검증한다.
 */
object ModelManifest {
    const val BUNDLE_ID = "potoq-models-v1"

    val ALLOWED_HOSTS = setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    /** TODO(코어 A, M1): tools/model-bundle 생성 결과로 채운다. */
    val files: List<ModelFile> = emptyList()

    /** 실제 받기에 쓰는 묶음(HTTPS + 허용 호스트). */
    val bundle: BundleSpec get() = BundleSpec(BUNDLE_ID, files, ALLOWED_HOSTS, requireHttps = true)

    val textEmbed = TokenEmbedParams(u16Scale = 0.00024010967172216624, u16ZeroPoint = 34907)

    /** 화면 표시 크기(팀장 판정 Q-A2): 받는 양 약 370 MB, 설치 후 약 620 MB. */
    const val DISPLAY_DOWNLOAD_BYTES = 370_000_000L
    const val DISPLAY_INSTALLED_BYTES = 620_000_000L
}
