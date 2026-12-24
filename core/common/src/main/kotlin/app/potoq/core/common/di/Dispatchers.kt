package app.potoq.core.common.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import javax.inject.Qualifier

/**
 * 스레드 규칙(ARCHITECTURE 3.3): UI = Main, DB·파일 = IO, CPU 계산 = Default.
 * NPU 는 `:core:ml` 의 `ModelRuntime` 전용 단일 스레드 디스패처를 쓴다(여기 없음).
 */
enum class PotoqDispatcher { IO, DEFAULT }

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class Dispatcher(val value: PotoqDispatcher)

@Module
@InstallIn(SingletonComponent::class)
object DispatchersModule {
    @Provides
    @Dispatcher(PotoqDispatcher.IO)
    fun ioDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Dispatcher(PotoqDispatcher.DEFAULT)
    fun defaultDispatcher(): CoroutineDispatcher = Dispatchers.Default
}
