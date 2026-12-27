package app.potoq.feature.viewer.realmedia

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.PixelCopy
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.media.thumb.MediaThumbnails
import app.potoq.core.model.MediaRef
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.map.Mapper
import coil3.request.crossfade
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * 실제 미디어 시험(androidTest)의 공용 도구. 개인정보 규칙:
 * - MediaStore 를 읽지도 쓰지도 않는다. 미디어는 시험 APK assets(qa/) → 이 앱의 cacheDir 로 복사한 파일뿐.
 * - 화면 캡처는 이 시험 액티비티의 창(Compose 내용)과 시험이 만든 동영상 면(PixelCopy)만. screencap·UiAutomator 없음.
 * - 결과 그림·로그는 이 앱 전용 filesDir/qa-out 에만 쓴다.
 * 고정값은 tools/qa/make_viewer_fixtures.py 의 무늬와 같다.
 */

internal object Fixtures {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    val context get() = instrumentation.targetContext

    /** assets/qa/[name] 을 앱 전용 cacheDir 로 복사한 파일(한 번만). */
    fun file(name: String): File {
        val dir = File(context.cacheDir, "qa-fixtures").apply { mkdirs() }
        val out = File(dir, name)
        if (!out.exists() || out.length() == 0L) {
            instrumentation.context.assets.open("qa/$name").use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        return out
    }

    /** 결과를 쓸 앱 전용 폴더: filesDir/qa-out/[test]. */
    fun outDir(test: String): File = File(context.filesDir, "qa-out/$test").apply { mkdirs() }

    fun savePng(bitmap: Bitmap, test: String, name: String) {
        File(outDir(test), "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun log(test: String, lines: List<String>) {
        File(outDir(test), "log.txt").writeText(lines.joinToString("\n"))
    }

    /** 시험이 만든 가짜 [MediaRef] id → 미리 보기 파일 이름. */
    val posters = java.util.concurrent.ConcurrentHashMap<Long, String>()

    /**
     * 앱과 같은 설정의 로더([MediaThumbnails.newImageLoader], crossfade 끔 = PotoqImageLoader). 다른 점 하나: [MediaRef] 를
     * 시험 파일로 바꾸는 Mapper 를 앞에 둔다. 그래서 ThumbnailFetcher(MediaStore loadThumbnail)에는 절대 닿지 않는다.
     */
    fun installLoader(): ImageLoader {
        val loader = MediaThumbnails.newImageLoader(
            context,
            components = {
                add(Mapper<MediaRef, File> { ref, _ -> File(File(context.cacheDir, "qa-fixtures"), posters[ref.id] ?: "missing-${ref.id}") })
            },
        ) { crossfade(false) }
        SingletonImageLoader.setUnsafe(loader)
        return loader
    }
}

/** 고정 무늬 색(make_viewer_fixtures.py 와 같다). */
internal object Palette {
    val BLUE = Color.rgb(0, 60, 200)
    val GREEN = Color.rgb(0, 160, 60)
    val ORANGE = Color.rgb(230, 120, 0)
    val RED = Color.rgb(230, 0, 0)
    val YELLOW = Color.rgb(255, 230, 0)
    val MAGENTA = Color.rgb(230, 0, 230)
    val WHITE = Color.rgb(255, 255, 255)
    val CYAN = Color.rgb(0, 230, 230)

    val VIDEO = intArrayOf(BLUE, RED, YELLOW, MAGENTA, WHITE, CYAN)
    val PHOTO = intArrayOf(GREEN, RED, YELLOW, MAGENTA, WHITE)
    val STILL = intArrayOf(ORANGE, RED, YELLOW, MAGENTA, WHITE)

    fun near(c: Int, ref: Int, tol: Int = 70): Boolean =
        Color.alpha(c) > 200 &&
            abs(Color.red(c) - Color.red(ref)) <= tol &&
            abs(Color.green(c) - Color.green(ref)) <= tol &&
            abs(Color.blue(c) - Color.blue(ref)) <= tol

    fun any(c: Int, set: IntArray): Boolean = set.any { near(c, it) }
}

/** 비트맵 픽셀(한 번에 읽어 둔다). */
internal class Pixels(val w: Int, val h: Int, private val px: IntArray) {
    operator fun get(x: Int, y: Int): Int = px[y * w + x]

    /** [pred] 를 만족하는 픽셀의 경계(right·bottom 은 끝 다음). 줄·칸마다 [minRun] 개 이상일 때만 센다(JPEG 번짐 무시). */
    fun bbox(minRun: Int = 3, pred: (Int) -> Boolean): Rect? {
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) {
            var n = 0; var first = -1; var last = -1
            for (x in 0 until w) if (pred(px[y * w + x])) { n++; if (first < 0) first = x; last = x }
            if (n >= minRun) { if (y < t) t = y; if (y > b) b = y; if (first < l) l = first; if (last > r) r = last }
        }
        return if (r < 0) null else Rect(l, t, r + 1, b + 1)
    }

    /** ([x],[y]) 를 지나는 [pred] 연속 구간 길이(가로 또는 세로). 그 점이 아니면 0. */
    fun run(x: Int, y: Int, horizontal: Boolean, pred: (Int) -> Boolean): Int {
        if (x !in 0 until w || y !in 0 until h || !pred(get(x, y))) return 0
        var a = 0; var b = 0
        if (horizontal) {
            while (x - a - 1 >= 0 && pred(get(x - a - 1, y))) a++
            while (x + b + 1 < w && pred(get(x + b + 1, y))) b++
        } else {
            while (y - a - 1 >= 0 && pred(get(x, y - a - 1))) a++
            while (y + b + 1 < h && pred(get(x, y + b + 1))) b++
        }
        return a + b + 1
    }

    fun count(rect: Rect, pred: (Int) -> Boolean): Int {
        var n = 0
        for (y in maxOf(0, rect.top) until minOf(h, rect.bottom)) for (x in maxOf(0, rect.left) until minOf(w, rect.right)) if (pred(get(x, y))) n++
        return n
    }

    /** [pred] 픽셀들의 가운데 x(0..w). 없으면 null. */
    fun centroidX(pred: (Int) -> Boolean): Float? {
        var sum = 0L; var n = 0
        for (y in 0 until h) for (x in 0 until w) if (pred(px[y * w + x])) { sum += x; n++ }
        return if (n < 20) null else sum.toFloat() / n
    }

    companion object {
        fun of(b: Bitmap): Pixels {
            val a = IntArray(b.width * b.height)
            b.getPixels(a, 0, b.width, 0, 0, b.width, b.height)
            return Pixels(b.width, b.height, a)
        }
    }
}

/**
 * 동영상 무늬 한 장(동영상 면 복사본 또는 틀 안의 영역)의 판정.
 * - 가운데 흰 원의 가로/세로 = 1 이어야 늘어나지 않은 것(면은 디코더가 면 크기로 늘려 그린다: 틀 비율이 틀리면 원이 찌그러진다).
 * - 네 모서리 표지(빨·노·자·흰)가 각 모서리에 있어야 잘리거나 밀리지 않은 것.
 * - 하늘색 네모의 위치 = 재생 시점(0..1).
 */
internal data class VideoLook(val circleRatio: Float?, val circleFrac: Float?, val corners: Boolean, val progress: Float?, val blueFrac: Float) {
    val round: Boolean get() = circleRatio != null && circleRatio in 0.9f..1.1f && circleFrac != null && circleFrac in 0.33f..0.47f

    companion object {
        fun of(p: Pixels): VideoLook {
            val s = minOf(p.w, p.h)
            val cx = p.w / 2; val cy = p.h / 2
            val white = { c: Int -> Palette.near(c, Palette.WHITE, 60) }
            val ww = p.run(cx, cy, true, white).toFloat()
            val wh = p.run(cx, cy, false, white).toFloat()
            val m = (0.06f * s).roundToInt().coerceAtLeast(1)
            val corners = Palette.near(p[m, m], Palette.RED) &&
                Palette.near(p[p.w - 1 - m, m], Palette.YELLOW) &&
                Palette.near(p[m, p.h - 1 - m], Palette.MAGENTA) &&
                Palette.near(p[p.w - 1 - m, p.h - 1 - m], Palette.WHITE)
            val cyanX = p.centroidX { Palette.near(it, Palette.CYAN, 60) }
            val progress = cyanX?.let { ((it / p.w) - 0.2f) / 0.6f }
            val blue = p.count(Rect(0, 0, p.w, p.h)) { Palette.near(it, Palette.BLUE) }.toFloat() / (p.w * p.h)
            return VideoLook(if (ww > 0 && wh > 0) ww / wh else null, if (wh > 0) wh / s else null, corners, progress, blue)
        }
    }
}

/** 틀(px) 안에 [aspect] 비율로 맞춘 가운데 상자. Compose `aspectRatio` 와 같은 규칙(폭 먼저, 넘치면 높이). */
internal fun fitBox(frameW: Int, frameH: Int, aspect: Float): Rect {
    var w = frameW
    var h = (frameW / aspect).roundToInt()
    if (h > frameH) { h = frameH; w = (frameH * aspect).roundToInt() }
    val l = ((frameW - w) / 2f).roundToInt()
    val t = ((frameH - h) / 2f).roundToInt()
    return Rect(l, t, l + w, t + h)
}

internal fun Rect.near(o: Rect, tol: Int): Boolean =
    abs(left - o.left) <= tol && abs(top - o.top) <= tol && abs(right - o.right) <= tol && abs(bottom - o.bottom) <= tol

internal fun Rect.within(o: Rect, tol: Int): Boolean =
    left >= o.left - tol && top >= o.top - tol && right <= o.right + tol && bottom <= o.bottom + tol

/** PixelCopy: 이 시험 액티비티의 창(그 영역만)과 시험이 띄운 동영상 면. 기기 화면 전체 캡처가 아니다. */
internal object Copier {
    private val thread = HandlerThread("qa-pixelcopy").apply { start() }
    private val handler = Handler(thread.looper)

    fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var out: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    private fun await(request: (PixelCopy.OnPixelCopyFinishedListener) -> Unit): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        request { result -> ok = result == PixelCopy.SUCCESS; latch.countDown() }
        return latch.await(2, TimeUnit.SECONDS) && ok
    }

    /** 창의 [rect](창 좌표) 영역. 실패하면 null. */
    fun window(activity: Activity, rect: Rect): Bitmap? {
        val bmp = Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
        return if (await { PixelCopy.request(activity.window, rect, bmp, it, handler) }) bmp else null
    }

    /** 동영상 면의 지금 버퍼를 면 크기 비트맵으로(디코더가 그린 그대로). 아직 그린 것이 없으면 null. */
    fun surface(view: SurfaceView): Bitmap? {
        val (w, h) = onMain { view.width to view.height }
        if (w <= 0 || h <= 0) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return if (await { PixelCopy.request(view, bmp, it, handler) }) bmp else null
    }
}

internal inline fun <reified T : View> View.findAll(): List<T> = allViews().filterIsInstance<T>()

internal fun View.allViews(): List<View> {
    val out = mutableListOf<View>()
    val stack = ArrayDeque<View>().apply { add(this@allViews) }
    while (stack.isNotEmpty()) {
        val v = stack.removeLast()
        out += v
        if (v is ViewGroup) for (i in 0 until v.childCount) stack.add(v.getChildAt(i))
    }
    return out
}

internal fun Activity.surfaceViews(): List<SurfaceView> = Copier.onMain { window.decorView.findAll<SurfaceView>() }

internal fun Activity.textureViews(): List<TextureView> = Copier.onMain { window.decorView.findAll<TextureView>() }

/** 창 좌표의 뷰 경계(보이는 크기 0 이면 null). 메인 스레드에서. */
internal fun View.windowRect(): Rect? {
    if (!isAttachedToWindow || width <= 0 || height <= 0) return null
    val loc = IntArray(2)
    getLocationInWindow(loc)
    return Rect(loc[0], loc[1], loc[0] + width, loc[1] + height)
}

/**
 * 매 vsync(Choreographer) 마다 창 안 SurfaceView 들의 경계를 적는다. 샘플 캡처 사이의 프레임도 놓치지 않는다.
 */
internal class SurfaceGeometryRecorder(private val activity: Activity) : Choreographer.FrameCallback {
    data class Entry(val atNanos: Long, val rects: List<Rect>)

    val entries = java.util.Collections.synchronizedList(mutableListOf<Entry>())
    @Volatile private var running = false

    fun start() = Copier.onMain { running = true; Choreographer.getInstance().postFrameCallback(this) }

    fun stop() = Copier.onMain { running = false; Choreographer.getInstance().removeFrameCallback(this) }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val rects = activity.window.decorView.findAll<SurfaceView>().mapNotNull { if (it.visibility == View.VISIBLE) it.windowRect() else null }
        entries += Entry(frameTimeNanos, rects)
        Choreographer.getInstance().postFrameCallback(this)
    }
}
