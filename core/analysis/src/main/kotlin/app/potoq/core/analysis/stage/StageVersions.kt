package app.potoq.core.analysis.stage

import app.potoq.core.index.classify.Prompts

/**
 * 단계 버전 = 자기 로직 버전 + 모델 묶음(manifest 해시) + 의존 단계 버전(ARCHITECTURE 12.2-4, ADR-0008 r5).
 * 결과는 1 이상 Int 이고 크기 순서가 없다: 장부는 같은지(=)만 본다. 묶음이 바뀌면 EMBED 와 그 뒤가 전부 다시 대상.
 * 묶음이 없으면(설치 전) 단계가 열리지 않으므로 값이 쓰이지 않는다.
 */
internal object StageVersions {
    /**
     * 첫 벡터(사진 전체, 하위 단계가 읽는 것)를 만드는 방식이 바뀔 때만 올린다. 올리면 품질·글자·분류까지 모든 사진이 다시 돈다.
     * 파노라마 조각 벡터(S2-60)는 첫 벡터를 바꾸지 않으므로 올리지 않았다: 예전 파노라마만 [PanoramaBackfill] 이 다시 임베딩한다.
     */
    const val EMBED_LOGIC = 1
    const val QUALITY_LOGIC = 1
    const val CLASSIFY_LOGIC = 1

    fun embed(bundle: String?) = mix(bundle, EMBED_LOGIC)

    /** 글자성 프롬프트(텍스트 벡터)와 이미지 벡터를 쓴다. */
    fun quality(bundle: String?) = mix(bundle, QUALITY_LOGIC, Prompts.VERSION, embed(bundle))

    fun ocr(bundle: String?) = mix(bundle, OcrStage.ENGINE_VERSION, quality(bundle))

    fun classify(bundle: String?) = mix(bundle, CLASSIFY_LOGIC, Prompts.VERSION, embed(bundle), ocr(bundle))

    /** 안정 해시(String.hashCode 는 JVM 명세로 고정). */
    internal fun mix(bundle: String?, vararg parts: Int): Int {
        var h = (bundle ?: "").hashCode()
        for (p in parts) h = h * 31 + p
        return (h and 0x7fffffff).coerceAtLeast(1)
    }
}
