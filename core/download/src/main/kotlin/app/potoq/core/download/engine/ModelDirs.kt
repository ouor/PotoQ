package app.potoq.core.download.engine

import app.potoq.core.download.ModelFile
import java.io.File

/**
 * 디렉터리 배치(ARCHITECTURE 4.3). 모두 `noBackupFilesDir/models/` 아래.
 * - `<bundleId>/`: 설치본(읽기 전용 취급). 마지막에 `installed.json`.
 * - `staging/<path>.part`: 받는 중인 압축 파일. `staging/extracted/<path>`: 풀어서 해시 확인을 끝낸 원본.
 * - `<bundleId>.incoming/`: 설치 직전 모으는 곳. 다 모이면 이름 바꾸기로 한 번에 교체한다.
 */
internal class ModelDirs(val root: File) {
    val staging: File get() = File(root, "staging")

    fun bundle(bundleId: String) = File(root, bundleId)

    fun incoming(bundleId: String) = File(root, "$bundleId.incoming")

    fun retired(bundleId: String) = File(root, "$bundleId.old")

    fun part(file: ModelFile) = File(staging, file.path + ".part")

    fun extracted(file: ModelFile) = File(File(staging, "extracted"), file.path)
}
