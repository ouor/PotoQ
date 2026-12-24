package app.potoq.core.ml.runtime

import android.content.Context
import android.os.Build
import android.system.Os
import java.io.File

/**
 * 앱 프로세스에서 QNN HTP 를 쓰기 위한 환경(ARCHITECTURE 2.1).
 *
 * - QNN so 는 APK 의 `nativeLibraryDir` 에 파일로 풀려 있어야 한다(`useLegacyPackaging = true`).
 * - [setAdspLibraryPath]: 세션 생성 전에 `ADSP_LIBRARY_PATH=nativeLibraryDir` 를 둘지. M1 A/B 실측(S23U)에서
 *   없이도 NPU 가 동일하게 동작해 기본값은 false (docs/dev/core-a/M1-npu.md).
 * - 매니페스트 `uses-native-library libcdsprpc.so`(이 모듈의 AndroidManifest 가 선언, 앱에 병합된다).
 */
class QnnEnvironment(
    val nativeLibraryDir: File,
    val socModel: String,
    val cacheRoot: File,
    val setAdspLibraryPath: Boolean = false,
) {
    val htpBackendPath: String get() = File(nativeLibraryDir, "libQnnHtp.so").absolutePath

    /** QNN 백엔드 so 가 APK 에 들어 있는가(아니면 NPU 를 시도하지 않는다). */
    fun hasHtpLibraries(): Boolean = File(nativeLibraryDir, "libQnnHtp.so").isFile

    private var adspSet = false

    @Synchronized
    fun prepareProcess() {
        if (setAdspLibraryPath && !adspSet) {
            Os.setenv("ADSP_LIBRARY_PATH", nativeLibraryDir.absolutePath, true)
            adspSet = true
        }
    }

    companion object {
        fun from(context: Context, setAdspLibraryPath: Boolean = false): QnnEnvironment = QnnEnvironment(
            nativeLibraryDir = File(context.applicationInfo.nativeLibraryDir),
            socModel = Build.SOC_MODEL,
            cacheRoot = File(context.noBackupFilesDir, "ctx-cache"),
            setAdspLibraryPath = setAdspLibraryPath,
        )
    }
}
