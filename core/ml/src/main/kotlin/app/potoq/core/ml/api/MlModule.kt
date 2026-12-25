package app.potoq.core.ml.api

import app.potoq.core.ml.runtime.ModelRuntime
import app.potoq.core.ml.vector.NativeVectorKernel
import app.potoq.core.ml.vector.VectorKernel
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 포트 → ModelRuntime, 벡터 커널 → NEON(ARCHITECTURE 12.2-2·12.2-3, ADR-0005 r5). */
@Module
@InstallIn(SingletonComponent::class)
abstract class MlModule {
    @Binds abstract fun status(r: ModelRuntime): ModelStatus

    @Binds abstract fun image(r: ModelRuntime): ImageEmbedder

    @Binds abstract fun text(r: ModelRuntime): TextEmbedder

    @Binds abstract fun ocr(r: ModelRuntime): TextRecognizer

    companion object {
        /** dotprod 가 없는 기기는 커널 안에서 NEON 경로로 바뀐다(HWCAP 확인). */
        @Provides fun vectorKernel(): VectorKernel = NativeVectorKernel
    }
}
