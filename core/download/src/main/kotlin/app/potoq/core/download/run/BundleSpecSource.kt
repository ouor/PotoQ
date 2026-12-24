package app.potoq.core.download.run

import app.potoq.core.download.BundleSpec

/**
 * 받을 묶음. 릴리스는 항상 `ModelManifest.bundle`. 디버그는 로컬 시험 서버 묶음이 놓여 있으면 그것을 쓴다
 * (`scripts/dev/model-test-server.py`, src/debug 의 바인딩).
 */
fun interface BundleSpecSource {
    fun current(): BundleSpec
}
