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
 * 값은 `tools/model-bundle`(코어 A)이 생성한 결과를 그대로 붙여넣는다. 저장소 주소는 M4 전에 `<org>/potoq` 만 바꾼다(Q-A5).
 * 디버그 사이드로더도 이 해시로 adb 주입 파일을 검증한다.
 */
object ModelManifest {
    const val BUNDLE_ID = "potoq-models-v1"

    val ALLOWED_HOSTS = setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    /** `models/potoq-models-v1.ModelManifest.kt.txt`(tools/model-bundle 생성) 그대로. 원본 437_731_587 B, 받는 양 361_759_359 B. */
    val files: List<ModelFile> = listOf(
        ModelFile("LICENSES/APACHE-2.0.txt", 11_558L, "49bbe9114e49214df2ccc324cb3ac8d1d1aa1c3a0947f94c286765e86647b32e", listOf("https://github.com/<org>/potoq/releases/download/models-v1/LICENSES__APACHE-2.0.txt.gz"), Compression.GZIP, 3_981L, "9622b90e1e2a9790428c2801aabe31892e701b4b96fd7763203081df1e6e6719"),
        ModelFile("LICENSES/NOTICE.txt", 1_168L, "18c95548a71bd79a3ee687c2e91c3d4e721165baebb9e40d5fad7447d0e5279a", listOf("https://github.com/<org>/potoq/releases/download/models-v1/LICENSES__NOTICE.txt.gz"), Compression.GZIP, 671L, "03ae20774e7aba6ab8915c5607383d58c425a44f2197847e67aa0f232dd4a46f"),
        ModelFile("ocr/det.onnx", 4_826_466L, "a619961065d895f7ae990cc604ebbf880e0e26d051d364167203b5e55bd09446", listOf("https://github.com/<org>/potoq/releases/download/models-v1/ocr__det.onnx.gz"), Compression.GZIP, 4_533_659L, "52c3b55c0e913b40f3a724b75fa968931d8b095cc81371092088292f7c7182ee"),
        ModelFile("ocr/rec_korean.onnx", 13_418_760L, "1a9ea81c59cd8a64766645f6a319abb6354b146ee01a08343c01e5cf2ce11537", listOf("https://github.com/<org>/potoq/releases/download/models-v1/ocr__rec_korean.onnx.gz"), Compression.GZIP, 8_304_806L, "489509fc7f4045d1d0ef98d205ec1e0aac133a832764a8ef2862d28ccb0c061c"),
        ModelFile("ocr/rec_korean_dict.txt", 47_453L, "bced5f0a26181e5b728e7468d4ff17459824bab39798a952932edacf9ef6533a", listOf("https://github.com/<org>/potoq/releases/download/models-v1/ocr__rec_korean_dict.txt.gz"), Compression.GZIP, 22_590L, "05801c528b970bf849f37f94e71668c7ae774a24f02efde198a1eeb1fd98ca5e"),
        ModelFile("selftest/image_input.u16", 301_056L, "cfffd5810c5abc237110f2640bb264f6321fd2e0d6834e57554a3f2e6acfeb7d", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__image_input.u16.gz"), Compression.GZIP, 3_515L, "34d5b25fa5d8442bf22bfb2b72de19017c4f95f9abe0593a25ebe613e500761a"),
        ModelFile("selftest/image_ref.u16", 1_536L, "3894634e11749935284e27672d8543226565215aaf8ce8dd91501251c1d27174", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__image_ref.u16.gz"), Compression.GZIP, 1_455L, "7046213aa87437ff22bf8146556da4730e88b1ac577adfde1cf526874c40003f"),
        ModelFile("selftest/ocr_det.png", 36_062L, "ba3a06bfa46d31240120d1e13d0f3f7c0a79eb19b453cf8d3e16979126798a9d", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__ocr_det.png.gz"), Compression.GZIP, 30_397L, "07a95a32625aa5e9de9d501144464aaa42ae04c972cd064798a1b81a61d22a04"),
        ModelFile("selftest/ocr_det_ref.f32", 3_686_400L, "fc7420a87b11a538b251c1610a3f707e8e723ff318df02f11fbe9cc43de6f9d3", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__ocr_det_ref.f32.gz"), Compression.GZIP, 95_234L, "b04e67b571525664aef702ee5c4e90af08fbd226015bbf3eb68a366f72888260"),
        ModelFile("selftest/ocr_rec.png", 3_171L, "614ce9c9c654889c10d502e07050745330f75e9ca2d56203de139cfa99a3835f", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__ocr_rec.png.gz"), Compression.GZIP, 3_176L, "4e3102dbeafb5187ec0ec3b36ab28b681f7d8f1f37bf76fd46f06347db8c6383"),
        ModelFile("selftest/ocr_rec_ref.f32", 1_911_520L, "fd16af41a18c04d63b83f4722bde0f3545d7429fc805084de92bf5b17904fc64", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__ocr_rec_ref.f32.gz"), Compression.GZIP, 412_357L, "1fef1ae4d94cf3bc130e3c5515341d34228914026f624e1aba2b0ca9afa280b4"),
        ModelFile("selftest/selftest.json", 1_041L, "e28c1dd21b48148034321565a29dabf333ce6a5e82a7c2739932e16a53faca81", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__selftest.json.gz"), Compression.GZIP, 397L, "c31906c6d1d71512cdb79d25f60b25676b1918caf5153155b969fb0eecad36fb"),
        ModelFile("selftest/text_embedding_q.u16", 98_304L, "368fbec33aabad0b4dce32feb0774e8682f7445ed537583635d56e319c6f84ca", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__text_embedding_q.u16.gz"), Compression.GZIP, 8_532L, "9efdf221fe4d0ded13158c09c67ff983ab710a069e437e9fbff6bb32d4501613"),
        ModelFile("selftest/text_ids.i32", 256L, "0a1c33bdd4d1b6b81e7e99450bc69ff34757673764b37833e3e6355c21d93ac0", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__text_ids.i32.gz"), Compression.GZIP, 44L, "666798c45c2c9d19cf31525520fe9360d0edf96ada32609cdc6225ceec114c95"),
        ModelFile("selftest/text_ref.u16", 1_536L, "a9b7e081c19411784465a13d6b8665d55be4b33cb4376fd4973c0603f85e83a4", listOf("https://github.com/<org>/potoq/releases/download/models-v1/selftest__text_ref.u16.gz"), Compression.GZIP, 1_417L, "fd7f059d8b07114a8a0250ae7660049d1b5948bca400c609c6f474de60f03bb8"),
        ModelFile("siglip2/image_encoder.data", 93_821_952L, "5cb6003fa75c5e4d786ec8b57899d309220e931654cea643b40a3bae4fb55994", listOf("https://github.com/<org>/potoq/releases/download/models-v1/siglip2__image_encoder.data.gz"), Compression.GZIP, 83_094_393L, "469a340b9eee0eb0b51ecfb1a04ccbfc1fa56ba9ade6cf21ae21149332ae1aeb"),
        ModelFile("siglip2/image_encoder.onnx", 278_945L, "1e4fabfdf2dfa13b26b0ef90e47234046613da521ddbc8cd251682828034e034", listOf("https://github.com/<org>/potoq/releases/download/models-v1/siglip2__image_encoder.onnx.gz"), Compression.GZIP, 55_016L, "ca0a62a276b8a7eaab4e5cf0e1f9d41f475fa2667d3deb0a001462a43ea1d192"),
        ModelFile("siglip2/text_encoder_body.data", 87_029_760L, "b61f04c0dcd79c84f04f2c1b4272fc2d66e8f66eaeff91ed66b4049cd8ff03b8", listOf("https://github.com/<org>/potoq/releases/download/models-v1/siglip2__text_encoder_body.data.gz"), Compression.GZIP, 78_937_000L, "23dd4bb49b44c04ade520fb3580262a7ffcfb023e0be4ea4715fc60f51f11dce"),
        ModelFile("siglip2/text_encoder_body.onnx", 259_604L, "2a2a2db007791a4b9e66eaf6a5271a71d9a773196944ea7dcfe2d92dc9946a32", listOf("https://github.com/<org>/potoq/releases/download/models-v1/siglip2__text_encoder_body.onnx.gz"), Compression.GZIP, 50_934L, "6520c6138847024e873a7b3d32e9b6c9dc4f7eb08947362eb3a882a88c0f9ebb"),
        ModelFile("siglip2/token_embed_i8.bin", 196_608_000L, "b80c65ca6700da64e10dbbc121dd8f78c5190db2e33f5cb3522fe013605b9f1c", listOf("https://github.com/<org>/potoq/releases/download/models-v1/siglip2__token_embed_i8.bin.gz"), Compression.GZIP, 180_069_246L, "82e35e9076243e9e289fc7331e76e218fa1812867128ff82683958047ec93fb2"),
        ModelFile("siglip2/token_embed_i8_scale.f32", 1_024_000L, "1a36c27a9a41cc2bbf784640e3f852b8d9dedc195b6a647a0ccc87ee8e423553", listOf("https://github.com/<org>/potoq/releases/download/models-v1/siglip2__token_embed_i8_scale.f32.gz"), Compression.GZIP, 673_218L, "0b28da8c6d0f0c806077f6e7ede012e7cd3babeb7314350f20ab8b91a7c53add"),
        ModelFile("siglip2/tokenizer.json", 34_363_039L, "cb9140fae3ac5122c972d37adf83e1248471a38147ad76f8215c8872c6fd8322", listOf("https://github.com/<org>/potoq/releases/download/models-v1/siglip2__tokenizer.json.gz"), Compression.GZIP, 5_457_321L, "dff65bae282e1f8c3a01343b4ef6320518884d7412b3ca5ad073355b3419d2b1"),
    )

    /** 실제 받기에 쓰는 묶음(HTTPS + 허용 호스트). */
    val bundle: BundleSpec get() = BundleSpec(BUNDLE_ID, files, ALLOWED_HOSTS, requireHttps = true)

    val textEmbed = TokenEmbedParams(u16Scale = 0.00024010967172216624, u16ZeroPoint = 34907)

    /** 화면 표시 크기(팀장 판정 Q-A2): 받는 양 약 370 MB, 설치 후 약 620 MB. */
    const val DISPLAY_DOWNLOAD_BYTES = 370_000_000L
    const val DISPLAY_INSTALLED_BYTES = 620_000_000L
}
