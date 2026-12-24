package app.potoq.core.data.di

import app.potoq.core.common.di.RealImpl
import app.potoq.core.data.cleanup.RealCleanupRepository
import app.potoq.core.data.search.RealSearchRepository
import app.potoq.core.data.similar.RealSimilarRepository
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.SearchRepository
import app.potoq.core.domain.SimilarRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 코어 A(검색·비슷한 사진·정리) 실제 구현 바인딩. */
@Module
@InstallIn(SingletonComponent::class)
interface SearchIndexBindings {
    @Binds @RealImpl fun search(impl: RealSearchRepository): SearchRepository
    @Binds @RealImpl fun similar(impl: RealSimilarRepository): SimilarRepository
    @Binds @RealImpl fun cleanup(impl: RealCleanupRepository): CleanupRepository
}
