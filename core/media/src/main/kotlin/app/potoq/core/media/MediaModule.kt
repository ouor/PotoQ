package app.potoq.core.media

import app.potoq.core.media.boundary.MediaChangeEvents
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.media.decode.AndroidMediaDecoder
import app.potoq.core.media.sync.MediaSyncer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 경계 인터페이스 구현(코어 A: MediaDecoder, 코어 C: MediaChangeEvents). 가짜 전환 대상이 아니다. */
@Module
@InstallIn(SingletonComponent::class)
interface MediaModule {
    @Binds fun mediaDecoder(impl: AndroidMediaDecoder): MediaDecoder

    @Binds fun mediaChangeEvents(impl: MediaSyncer): MediaChangeEvents
}
