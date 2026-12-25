package app.potoq.buildlogic

import com.android.build.api.dsl.CommonExtension

/**
 * APK 의 QNN 네이티브 라이브러리 포장(ARCHITECTURE 2.1). 목록은 여기 한 곳(아키텍처 리뷰 m5).
 * `potoq.qnn.packaging` 플러그인으로 :app(앱 컨벤션이 자동 적용), :core:ml·:core:data(기기 테스트 APK: EncoderVerifyTest, CocoHit10Test)에 건다.
 * - 넣는 것: libQnnHtp, libQnnHtpPrepare, libQnnSystem, libQnnHtpV73/V75/V79/V81 Stub+Skel.
 * - `useLegacyPackaging = true`: so 가 nativeLibraryDir 에 파일로 풀려야 DSP(FastRPC)가 Skel 을 읽는다(용량 이유만이 아님).
 */
internal object QnnPackaging {
    val excludes = listOf(
        "**/libQnnDsp*.so", "**/libQnnGpu*.so", "**/libQnnCpu.so", "**/libQnnSaver.so",
        "**/libQnnHtpV68*.so", "**/libQnnHtpV69*.so", "**/libQnnHtpV85*.so",
    )

    fun configure(android: CommonExtension) {
        android.packaging.jniLibs.useLegacyPackaging = true
        android.packaging.jniLibs.excludes += excludes
    }
}
