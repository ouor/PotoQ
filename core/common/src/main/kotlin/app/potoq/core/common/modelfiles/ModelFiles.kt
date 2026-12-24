package app.potoq.core.common.modelfiles

import java.io.File
import kotlinx.coroutines.flow.StateFlow

/*
 * 경계 인터페이스 ModelFiles (코어 C → 코어 A). ARCHITECTURE 7장 "경계 인터페이스", 2.2, 2.8.
 *
 * - 구현: 코어 C `:core:download`(검증·설치를 끝낸 묶음을 알려준다. 디버그 adb 주입도 같은 경로).
 * - 사용: 코어 A `:core:ml`(세션 생성, 토크나이저·임베딩 표 로드), `:core:analysis` 의 A 단계.
 * - 위치가 `:core:common` 인 이유: `:core:download` 는 `:core:common` 외에 의존할 수 없고(ADR-0007),
 *   `:core:ml` 은 `:core:download` 에 의존할 수 없다. 양쪽이 보는 유일한 모듈이다.
 * - 이 파일을 바꾸려면 코어 A·C 합의 + 아키텍트 확인(ARCHITECTURE 7장).
 */

/**
 * 묶음 안 파일. [relativePath] 는 설치 폴더(`noBackupFilesDir/models/<bundleId>/`) 기준이며
 * `tools/model-bundle`(코어 A)이 만드는 묶음 구조와 1:1 이다. ONNX 외부 데이터(`.data`)는 같은 폴더에 있어야 하므로
 * 별도 항목으로 두지 않는다(ORT가 `.onnx` 옆에서 찾는다).
 */
enum class ModelAsset(val relativePath: String) {
    IMAGE_ENCODER("siglip2/image_encoder.onnx"),
    TEXT_ENCODER_BODY("siglip2/text_encoder_body.onnx"),
    TOKEN_EMBED_I8("siglip2/token_embed_i8.bin"),
    TOKEN_EMBED_I8_SCALE("siglip2/token_embed_i8_scale.f32"),
    TOKENIZER("siglip2/tokenizer.json"),
    OCR_DET("ocr/det.onnx"),
    OCR_REC_KOREAN("ocr/rec_korean.onnx"),
    OCR_REC_KOREAN_DICT("ocr/rec_korean_dict.txt"),

    /** NPU 자가 시험 자료 폴더(2.1 NPU 판정). 안의 파일 이름 규칙은 코어 A가 정한다. */
    SELFTEST_DIR("selftest"),
}

/** 질의 벡터 재양자화 상수(2.2): int8 표 → 실수 → 텐서 단위 uint16(`embedding_q` 입력). */
data class TextEmbedQuant(val u16Scale: Double, val u16ZeroPoint: Int)

/**
 * 검증(크기·SHA-256)이 끝나 쓸 수 있는 묶음.
 *
 * @property bundleId 예: "potoq-models-v1". 컨텍스트 캐시 키·벡터 버전 판단에 쓴다.
 * @property root 설치 폴더(읽기 전용으로 취급한다. 코어 A는 이 안에 쓰지 않는다. 캐시는 `ctx-cache/`).
 * @property manifestSha256 설치된 manifest 의 해시. 같으면 같은 파일이다(컨텍스트 캐시 키 일부).
 */
data class InstalledModelBundle(
    val bundleId: String,
    val root: File,
    val manifestSha256: String,
    val textEmbed: TextEmbedQuant,
) {
    fun file(asset: ModelAsset): File = File(root, asset.relativePath)
}

/** [ModelFiles.reportUnusable] 사유. */
enum class ModelFileProblem {
    /** 파일이 없거나 읽을 수 없다. */
    MISSING,

    /** 세션 생성·파싱이 형식 오류로 실패했다(손상 의심). NPU/컴파일 실패는 여기에 넣지 않는다(CPU 폴백은 코어 A 일). */
    CORRUPT,
}

interface ModelFiles {
    /**
     * 현재 설치된 묶음. null = 없음(받기 전·받는 중·검증 중). 설치 완료·다시 받기·삭제 때 바뀐다.
     * 값이 바뀌면 코어 A는 열린 세션을 닫고 새 [InstalledModelBundle] 로 다시 준비한다.
     * 아무 스레드에서 읽어도 된다.
     */
    val installed: StateFlow<InstalledModelBundle?>

    /**
     * 설치된 파일이 쓸 수 없음을 코어 C 에 알린다. 코어 C 는 해당 파일 해시를 다시 확인하고,
     * 틀리면 [installed] 를 null 로 바꾸고 "받은 파일이 손상됐어요"(다시 받기) 상태로 간다.
     * main-safe. 같은 파일을 여러 번 보고해도 된다.
     */
    suspend fun reportUnusable(asset: ModelAsset, problem: ModelFileProblem, detail: String)
}
