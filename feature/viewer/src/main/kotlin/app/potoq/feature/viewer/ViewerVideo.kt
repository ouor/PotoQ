package app.potoq.feature.viewer

import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MotionVideo
import app.potoq.core.ui.common.ViewerOpenTrace
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.motion.LocalSharedTransitionScope

/*
 * 뷰어 동영상(0.9.2 정리). 규칙 셋:
 * 1. 틀은 하나: [VideoFrame] 의 `Box(aspectRatio)` 안에 미리 보기와 동영상 면이 함께 있다(같은 경계).
 * 2. 비율 주인은 하나: [VideoAspect] — 목록 항목 → 트랙 Format → VideoSize 순으로 고칠 뿐.
 * 3. 상태는 하나: [VideoUi] + [reduce]. 플레이어 리스너 하나([observePlayer])가 사건만 넘긴다.
 */

/** 미리 보기 썸네일. 틀 안에서도, 비율을 모를 때 화면 전체에서도 원본 비율 그대로(Fit): 어디서도 잘리지 않는다. */
@Composable
@VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
internal fun VideoPoster(ref: MediaRef) {
    MediaThumbnail(ref, sizePx = MediaImages.LARGE, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
}

/**
 * 동영상 틀. [aspect] 를 알면 화면 안에 맞춘 상자 하나에 동영상 면([player] 가 있을 때)과 가림막([cover], [coverVisible] 일 때)을
 * 겹친다. 모르면 면은 두지 않고 가림막만 화면 전체에(비율을 알게 되면 그때 틀이 생긴다).
 */
@Composable
@androidx.annotation.OptIn(UnstableApi::class)
private fun VideoFrame(aspect: Float?, player: Player?, surfaceType: Int, coverVisible: Boolean, cover: (@Composable () -> Unit)?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (aspect == null) {
            if (cover != null) cover()
        } else {
            Box(Modifier.aspectRatio(aspect)) {
                if (player != null) PlayerSurface(player = player, modifier = Modifier.fillMaxSize(), surfaceType = surfaceType)
                if (coverVisible && cover != null) cover()
            }
        }
    }
}

/** 플레이어가 알려 주는 비율 고침값(틀 비율의 보조). */
@Stable
private class PlayerAspect {
    var format by mutableStateOf<Float?>(null)
    var decoded by mutableStateOf<Float?>(null)
}

/** 플레이어 리스너 하나: 사건은 [onEvent] 로, 비율 고침값은 돌려주는 [PlayerAspect] 로. */
@Composable
@androidx.annotation.OptIn(UnstableApi::class)
private fun observePlayer(player: Player, onEvent: (VideoEvent) -> Unit): PlayerAspect {
    val aspect = remember(player) { PlayerAspect() }
    val currentOnEvent by rememberUpdatedState(onEvent)
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() = currentOnEvent(VideoEvent.FirstFrame)

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = currentOnEvent(VideoEvent.PlayWhenReady(playWhenReady))

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) currentOnEvent(VideoEvent.Ended)
            }

            override fun onPlayerError(error: PlaybackException) {
                PotoqLog.d("Viewer") { "video error ${error.errorCodeName}" }
                currentOnEvent(VideoEvent.Error)
            }

            override fun onSurfaceSizeChanged(width: Int, height: Int) {
                if (width == 0 || height == 0) currentOnEvent(VideoEvent.SurfaceLost)
            }

            override fun onTracksChanged(tracks: Tracks) {
                val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected } ?: return
                val f = (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { group.getTrackFormat(it) } ?: return
                aspect.format = VideoAspect.of(f.width, f.height, f.pixelWidthHeightRatio, f.rotationDegrees)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                // API 21+ 디코더가 회전을 적용해 폭·높이를 돌려 알려 준다(unappliedRotationDegrees 는 늘 0).
                aspect.decoded = VideoAspect.of(videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return aspect
}

/** 한 페이지의 상태와 이어 볼 위치. 회전으로 액티비티를 다시 만들어도 [VideoRestore] 로 되살린다. */
@Stable
private class VideoSession(initial: VideoUi, private var resumeMs: Long) {
    var ui by mutableStateOf(initial)
        private set

    /** 지금 플레이어(있을 때만). 저장할 때 위치를 읽는다. 상태가 아니다. */
    var player: Player? = null

    fun dispatch(event: VideoEvent) {
        ui = reduce(ui, event)
    }

    /** 새 플레이어가 시작할 위치. 한 번만 쓴다. */
    fun takeResumeMs(): Long = resumeMs.also { resumeMs = 0L }

    companion object {
        val Saver = Saver<VideoSession, LongArray>(
            save = { s ->
                val kind = VideoRestore.save(s.ui)
                longArrayOf(kind.toLong(), if (kind == 0) 0L else (s.player?.currentPosition ?: s.resumeMs))
            },
            restore = { VideoSession(VideoRestore.restore(it[0].toInt()), it[1]) },
        )
    }
}

/** 뷰어가 닫히는(다른 화면으로 넘어가는) 전환이 시작됐는지. 내비게이션 밖(시험)에서는 늘 false. */
@Composable
internal fun viewerExiting(): Boolean {
    if (LocalSharedTransitionScope.current == null) return false
    return LocalNavAnimatedContentScope.current.transition.targetState == EnterExitState.PostExit
}

/** 목록의 동영상 한 장. */
@Composable
internal fun VideoPage(item: MediaItem, current: Boolean, exiting: Boolean, onTap: () -> Unit) {
    VideoPlayerPage(
        key = item.ref,
        uri = MediaImages.contentUri(item.ref),
        priorAspect = VideoAspect.of(item.width, item.height),
        current = current,
        exiting = exiting,
        onTap = onTap,
        poster = { VideoPoster(item.ref) },
    )
}

/** 다른 앱이 연 동영상(L-13): 미리 보기·목록 크기가 없다. 비율은 플레이어가 알려 줄 때 정해진다. */
@Composable
internal fun ForeignVideoPage(uri: String, exiting: Boolean, onTap: () -> Unit) {
    VideoPlayerPage(uri, Uri.parse(uri), priorAspect = null, current = true, exiting = exiting, onTap = onTap, poster = null)
}

/** 목록이 준비되기 전 누른 동영상: 같은 틀(비율 모름 → 원본 비율 미리 보기). 잘린 화면 가득 썸네일이 비치지 않는다. */
@Composable
internal fun TappedVideoPlaceholder(ref: MediaRef) {
    VideoFrame(aspect = null, player = null, surfaceType = SURFACE_TYPE_SURFACE_VIEW, coverVisible = true, cover = { VideoPoster(ref) })
}

/** 목록·다른 앱 동영상 페이지의 본체. 시험(androidTest)은 MediaStore 없이 앱 전용 파일 uri 로 이것을 직접 띄운다. */
@Composable
@androidx.annotation.OptIn(UnstableApi::class)
@VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
internal fun VideoPlayerPage(
    key: Any,
    uri: Uri,
    priorAspect: Float?,
    current: Boolean,
    exiting: Boolean,
    onTap: () -> Unit,
    poster: (@Composable () -> Unit)?,
) {
    val context = LocalContext.current
    if (current) LaunchedEffect(Unit) { withFrameNanos { }; ViewerOpenTrace.end() } // 동영상은 첫 화면(미리 보기)까지
    val session = rememberSaveable(key, saver = VideoSession.Saver) { VideoSession(VideoUi.Idle, 0L) }
    val ui = session.ui
    // 페이지를 떠나거나 뷰어가 닫히기 시작하면 플레이어를 놓는다: 닫힘 전환은 미리 보기로 줄어든다(SurfaceView 는 전환을 따르지 않는다).
    LaunchedEffect(current, exiting) { if (!current || exiting) session.dispatch(VideoEvent.Leave) }

    var player: ExoPlayer? = null
    if (ui.isActive) {
        val p = remember(key) {
            localPlayer(context, uri).apply {
                repeatMode = Player.REPEAT_MODE_OFF
                session.takeResumeMs().takeIf { it > 0 }?.let(::seekTo)
                playWhenReady = (ui as? VideoUi.Preparing)?.playWhenReady ?: true
                prepare()
            }
        }
        DisposableEffect(p) {
            session.player = p
            onDispose {
                session.player = null
                p.release()
            }
        }
        // 홈·화면 끄기·다른 앱: 멈추고 가린다(돌아와도 자동으로 이어 틀지 않는다. 새 첫 프레임이 오면 걷힌다).
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
            p.pause()
            session.dispatch(VideoEvent.Cover)
        }
        player = p
    }
    val reported = player?.let { observePlayer(it, session::dispatch) }
    val aspect = VideoAspect.resolve(priorAspect, reported?.format, reported?.decoded)

    Box(Modifier.fillMaxSize().clickable(onClick = onTap), contentAlignment = Alignment.Center) {
        VideoFrame(aspect, player, SURFACE_TYPE_SURFACE_VIEW, coverVisible = ui.coverVisible, cover = poster)
        when (ui) {
            VideoUi.Failed -> Icon(PotoqIcons.BrokenImage, null, tint = Color.White, modifier = Modifier.size(56.dp))
            else -> PlayButton(ui.showsPause) {
                if (ui.showsPause) {
                    session.dispatch(VideoEvent.Pause)
                    player?.pause()
                } else {
                    session.dispatch(VideoEvent.Play)
                    // 끝났으면 처음으로, 멈췄으면 이어서. Idle 이면 플레이어는 다음 컴포지션에 재생하며 생긴다.
                    player?.let(Util::handlePlayButtonAction)
                }
            }
        }
    }
}

/**
 * 움직이는 사진: 사진 위에서 동영상 구간을 한 번 재생하고 사라진다(끝나면 사진으로).
 * 동영상과 같은 틀·상태 모델을 쓴다. 다른 점은 면 종류(TextureView)와 가림막(없음: 첫 프레임 전엔 투명해 사진이 그대로 보인다).
 * TextureView 인 까닭(0.9.2): SurfaceView 는 창 아래 층이라 사진 겹 위의 이 겹에서 구멍이 사진을 뚫지 못해 소리만 났다.
 * 사진 페이지 안(페이저 안)에 겹친다: 누르면 멈추고, 좌우로 밀면 페이저가 넘긴다(페이지가 바뀌면 뷰어가 끈다).
 */
@Composable
internal fun MotionOverlay(ref: MediaRef, motion: MotionVideo, onEnd: () -> Unit) = MotionOverlay(MediaImages.contentUri(ref), motion, onEnd)

/** [MotionOverlay] 의 본체(사진 파일 [uri] 의 동영상 구간). 시험(androidTest)은 앱 전용 파일 uri 로 직접 띄운다. */
@Composable
@androidx.annotation.OptIn(UnstableApi::class)
@VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
internal fun MotionOverlay(uri: Uri, motion: MotionVideo, onEnd: () -> Unit) {
    val context = LocalContext.current
    val session = remember(uri, motion) { VideoSession(VideoUi.Preparing(playWhenReady = true), 0L) }
    val player = remember(uri, motion) {
        localPlayer(context, uri, motion.offset to motion.length).apply {
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    val reported = observePlayer(player, session::dispatch)
    val ui = session.ui
    val currentOnEnd by rememberUpdatedState(onEnd)
    LaunchedEffect(ui) {
        val done = ui == VideoUi.Failed || ui == VideoUi.Idle || (ui is VideoUi.Showing && ui.ended)
        if (done) currentOnEnd()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onEnd() }
    // 첫 프레임 전: 배경 없음 + 빈 TextureView(투명) → 사진이 그대로 보인다. 그 뒤 뷰어 배경 위 동영상.
    Box(
        Modifier
            .fillMaxSize()
            .background(if (ui is VideoUi.Showing) PotoqTheme.colors.viewerBackground else Color.Transparent)
            .clickable(onClick = onEnd),
    ) {
        VideoFrame(VideoAspect.resolve(null, reported.format, reported.decoded), player, SURFACE_TYPE_TEXTURE_VIEW, coverVisible = false, cover = null)
    }
}

@Composable
private fun PlayButton(playing: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(72.dp).clip(CircleShape).background(PotoqTheme.colors.photoBadge),
    ) {
        Icon(
            if (playing) PotoqIcons.Pause else PotoqIcons.Play,
            stringResource(if (playing) R.string.v_pause else R.string.v_play),
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
    }
}
