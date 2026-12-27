package app.potoq.feature.viewer

/**
 * 뷰어 동영상 한 장의 상태(0.9.2 정리). 상태는 이것 하나뿐이고 바꾸는 길은 [reduce] 하나뿐이다.
 * 화면은 `when (state)` 한 번으로 그린다. 플레이어는 [isActive] 일 때만 있다.
 *
 * ```
 *            Play                FirstFrame
 *   Idle ───────────▶ Preparing ───────────▶ Showing(playWhenReady, ended)
 *    ▲  ◀── Leave ──── (가림막)   ◀── Cover/SurfaceLost ──┘   │ Play(끝났으면 처음부터)·Pause·PlayWhenReady·Ended
 *    │                  │  Error                            │ Error
 *    └──── Leave ── Failed ◀────────────────────────────────┘
 * ```
 * - Idle: 플레이어 없음. 미리 보기 + 재생 버튼.
 * - Preparing: 플레이어 있음, 첫 프레임 전. 미리 보기가 동영상 면을 가린다(같은 틀 안).
 * - Showing: 동영상 면이 보인다. 버튼은 playWhenReady(재생 의도)로 정한다: 버퍼링으로 isPlaying 이 잠깐 꺼져도 깜빡이지 않는다.
 * - Failed: 재생할 수 없음. 미리 보기 + 깨진 표시.
 */
internal sealed interface VideoUi {
    data object Idle : VideoUi

    data class Preparing(val playWhenReady: Boolean) : VideoUi

    data class Showing(val playWhenReady: Boolean, val ended: Boolean) : VideoUi

    data object Failed : VideoUi
}

internal sealed interface VideoEvent {
    /** 재생 버튼. 끝난 뒤라면 처음부터(부작용은 media3 `Util.handlePlayButtonAction`). */
    data object Play : VideoEvent

    data object Pause : VideoEvent

    /** 플레이어가 새 면에 첫 프레임을 그렸다. */
    data object FirstFrame : VideoEvent

    data class PlayWhenReady(val value: Boolean) : VideoEvent

    data object Ended : VideoEvent

    data object Error : VideoEvent

    /** 홈·화면 끄기(ON_STOP): 멈추고 다시 첫 프레임이 올 때까지 가린다. */
    data object Cover : VideoEvent

    /** 면이 사라졌다(크기 0): 재생 의도는 그대로, 새 첫 프레임까지 가린다. */
    data object SurfaceLost : VideoEvent

    /** 이 페이지를 떠났거나 뷰어가 닫히기 시작했다: 플레이어를 놓고 미리 보기로. */
    data object Leave : VideoEvent
}

internal val VideoUi.isActive: Boolean get() = this is VideoUi.Preparing || this is VideoUi.Showing

/** 미리 보기가 동영상 면을 가리는지. 면이 보이는 건 Showing 뿐이다. */
internal val VideoUi.coverVisible: Boolean get() = this !is VideoUi.Showing

/** 버튼이 "멈춤"인지(아니면 "재생"). */
internal val VideoUi.showsPause: Boolean
    get() = when (this) {
        is VideoUi.Preparing -> playWhenReady
        is VideoUi.Showing -> playWhenReady && !ended
        VideoUi.Idle, VideoUi.Failed -> false
    }

internal fun reduce(state: VideoUi, event: VideoEvent): VideoUi = when (event) {
    VideoEvent.Leave -> VideoUi.Idle
    VideoEvent.Error -> if (state.isActive) VideoUi.Failed else state
    VideoEvent.Play -> when (state) {
        VideoUi.Idle -> VideoUi.Preparing(playWhenReady = true)
        is VideoUi.Preparing -> state.copy(playWhenReady = true)
        is VideoUi.Showing -> VideoUi.Showing(playWhenReady = true, ended = false)
        VideoUi.Failed -> state
    }
    VideoEvent.Pause -> when (state) {
        is VideoUi.Preparing -> state.copy(playWhenReady = false)
        is VideoUi.Showing -> state.copy(playWhenReady = false)
        else -> state
    }
    is VideoEvent.PlayWhenReady -> when (state) {
        is VideoUi.Preparing -> state.copy(playWhenReady = event.value)
        is VideoUi.Showing -> state.copy(playWhenReady = event.value)
        else -> state
    }
    VideoEvent.FirstFrame -> if (state is VideoUi.Preparing) VideoUi.Showing(state.playWhenReady, ended = false) else state
    VideoEvent.Ended -> when (state) {
        is VideoUi.Showing -> state.copy(ended = true)
        // 첫 프레임도 없이 끝났다(아주 짧거나 그림 없는 파일): 빈 면 대신 처음 모습으로.
        is VideoUi.Preparing -> VideoUi.Idle
        else -> state
    }
    VideoEvent.Cover -> if (state.isActive) VideoUi.Preparing(playWhenReady = false) else state
    VideoEvent.SurfaceLost -> if (state is VideoUi.Showing) VideoUi.Preparing(state.playWhenReady && !state.ended) else state
}

/**
 * 화면 회전 등 액티비티를 다시 만들 때 남길 값(0 = 처음 모습, 1 = 멈춘 채 이어 보기, 2 = 재생하며 이어 보기).
 * 끝난 동영상·실패는 처음 모습으로 돌아간다(다시 누르면 처음부터).
 */
internal object VideoRestore {
    fun save(state: VideoUi): Int = when (state) {
        is VideoUi.Preparing -> if (state.playWhenReady) 2 else 1
        is VideoUi.Showing -> when {
            state.ended -> 0
            state.playWhenReady -> 2
            else -> 1
        }
        VideoUi.Idle, VideoUi.Failed -> 0
    }

    /** 되살린 상태는 늘 Preparing: 이어 볼 자리에서 새 첫 프레임이 올 때까지 미리 보기로 가린다. */
    fun restore(saved: Int): VideoUi = when (saved) {
        1 -> VideoUi.Preparing(playWhenReady = false)
        2 -> VideoUi.Preparing(playWhenReady = true)
        else -> VideoUi.Idle
    }
}

/**
 * 동영상 틀의 비율(폭/높이) 주인은 하나다: 플레이어가 생기기 전 [MediaItem] 폭·높이로 정하고,
 * 플레이어가 알려 주는 값은 그것을 *고칠* 뿐이다(트랙 Format → 디코딩한 VideoSize 순으로 더 믿는다).
 * MediaStore 의 동영상 WIDTH·HEIGHT 는 API 29+ 에서 회전이 반영된 표시 크기다(MediaItem 에 회전 값은 없다).
 * 그래도 틀리면 Format(회전·픽셀 비율 포함)이 첫 프레임 전에 고친다.
 */
internal object VideoAspect {
    /** 폭·높이·픽셀 비율·회전으로 표시 비율. 회전 90·270 이면 폭·높이를 바꾼다. 모르면 null. */
    fun of(width: Int, height: Int, pixelWidthHeightRatio: Float = 1f, rotationDegrees: Int = 0): Float? {
        if (width <= 0 || height <= 0) return null
        val par = if (pixelWidthHeightRatio > 0f && pixelWidthHeightRatio.isFinite()) pixelWidthHeightRatio else 1f
        val a = width * par / height
        return if (Math.floorMod(rotationDegrees, 180) == 90) 1f / a else a
    }

    /** 최종 비율: 디코딩 크기 > 트랙 Format > 목록 항목. 셋 다 모르면 null(틀 없이 미리 보기만). */
    fun resolve(prior: Float?, format: Float?, decoded: Float?): Float? = decoded ?: format ?: prior
}
