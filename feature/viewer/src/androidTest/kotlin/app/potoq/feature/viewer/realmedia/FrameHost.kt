package app.potoq.feature.viewer.realmedia

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.potoq.core.designsystem.PotoqViewerTheme
import kotlin.math.roundToInt

internal const val FRAME_TAG = "qa_frame"

/**
 * 시험 틀: 뷰어 테마·검정 바탕 위 가운데 고정 크기(dp) 상자 하나. 그 안에 뷰어 컴포저블을 띄우고, 창 좌표 경계를 적어 둔다.
 * 캡처는 이 상자 영역만(창 PixelCopy).
 */
internal class FrameHost(private val widthDp: Int, private val heightDp: Int) {
    @Volatile var rect: Rect? = null
        private set

    @Composable
    fun Content(content: @Composable BoxScope.() -> Unit) {
        PotoqViewerTheme {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(widthDp.dp, heightDp.dp)
                        .testTag(FRAME_TAG)
                        .onGloballyPositioned { c ->
                            val b = c.boundsInWindow()
                            rect = Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
                        },
                    content = content,
                )
            }
        }
    }

    val width: Int get() = requireNotNull(rect).width()
    val height: Int get() = requireNotNull(rect).height()

    /** 틀 안 좌표의 [aspect] 맞춤 상자. */
    fun box(aspect: Float): Rect = fitBox(width, height, aspect)

    /** 이 틀 영역의 창 픽셀(이 시험 액티비티 창만). */
    fun capture(activity: Activity): Bitmap? = rect?.let { Copier.window(activity, it) }

    /** 창 좌표 → 틀 좌표. */
    fun local(r: Rect): Rect = Rect(r).apply { offset(-requireNotNull(rect).left, -requireNotNull(rect).top) }
}

internal fun Bitmap.crop(r: Rect): Bitmap {
    val c = Rect(r).apply { intersect(0, 0, width, height) }
    return Bitmap.createBitmap(this, c.left, c.top, c.width().coerceAtLeast(1), c.height().coerceAtLeast(1))
}

internal fun Bitmap.half(): Bitmap = Bitmap.createScaledBitmap(this, (width / 2).coerceAtLeast(1), (height / 2).coerceAtLeast(1), true)
