package app.potoq.core.ui.review

import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * [ReviewMarksBridge] 는 선택 바인딩(ARCHITECTURE r8 3.2 규칙 6): `:feature:cleanup` 이 `@Binds` 로 채우고,
 * 없으면 뷰어는 `Optional.empty()` 를 받아 보통 뷰어로 동작한다.
 */
@Module
@InstallIn(SingletonComponent::class)
interface ReviewMarksBridgeOptionalModule {
    @BindsOptionalOf
    fun reviewMarksBridge(): ReviewMarksBridge
}
