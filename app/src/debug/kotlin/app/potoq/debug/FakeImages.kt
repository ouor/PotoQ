package app.potoq.image

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import app.potoq.core.model.MediaRef
import app.potoq.di.BindingSelector
import coil3.ComponentRegistry
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.pxOrElse
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlin.random.Random

/** 디버그: 가짜 라이브러리를 쓰는 동안 사진 요청을 합성 이미지로 바꾼다(개인 사진 금지, TEAM_RULES). */
internal object VariantImages {
    fun install(builder: ComponentRegistry.Builder, context: Context) {
        builder.add(FakeImageInterceptor { usingFakeLibrary(context) })
    }

    private fun usingFakeLibrary(context: Context): Boolean {
        val selector = EntryPointAccessors.fromApplication(context.applicationContext, ImagesEntryPoint::class.java).selector()
        return selector.snapshot().firstOrNull { it.name == "LibraryRepository" }?.usingFake ?: selector.preferFakes
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ImagesEntryPoint {
    fun selector(): BindingSelector
}

/** `MediaRef`(썸네일)와 `content://media/...`(뷰어 원본) 요청을 가로챈다. 다른 uri 는 그대로. */
internal class FakeImageInterceptor(private val enabled: () -> Boolean) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val seed = when (val data = chain.request.data) {
            is MediaRef -> data.id
            is Uri -> if (data.scheme == "content" && data.authority == "media") runCatching { ContentUris.parseId(data) }.getOrNull() else null
            else -> null
        }
        if (seed == null || !enabled()) return chain.proceed()
        val w = chain.size.width.pxOrElse { 512 }.coerceIn(64, 1440)
        val h = chain.size.height.pxOrElse { w }.coerceIn(64, 1440)
        val portrait = seed % 3 == 0L
        val bitmap = SyntheticPhotoPainter.draw(seed, w, if (portrait && h == w) (w * 4 / 3) else h)
        return SuccessResult(image = bitmap.asImage(), request = chain.request, dataSource = DataSource.MEMORY)
    }
}

/** 하늘·땅·흐린 원으로 된 합성 사진(시안과 같은 느낌, 결정적). */
internal object SyntheticPhotoPainter {
    private val skies = intArrayOf(0xFFA9C8E8.toInt(), 0xFFF2C6A0.toInt(), 0xFFD9CDE8.toInt(), 0xFFE8E2D6.toInt(), 0xFF1B2638.toInt(), 0xFFCFE3D8.toInt())
    private val grounds = intArrayOf(0xFF5E8A55.toInt(), 0xFF2F4A6B.toInt(), 0xFF6E5E80.toInt(), 0xFF8A6E52.toInt(), 0xFF0E1320.toInt(), 0xFF2E6B57.toInt())
    private val blobs = intArrayOf(0xFFF4C95D.toInt(), 0xFFE88A7A.toInt(), 0xFF3E5C8A.toInt(), 0xFFFFE6C4.toInt(), 0xFF7AB86A.toInt(), 0xFFD0453A.toInt())

    fun draw(seed: Long, w: Int, h: Int): Bitmap {
        val r = Random(seed)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val i = r.nextInt(skies.size)
        val horizon = h * (0.45f + r.nextFloat() * 0.2f)
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(lighten(skies[i]), skies[i], grounds[i], darken(grounds[i])), floatArrayOf(0f, horizon / h - 0.03f, horizon / h + 0.03f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        repeat(1 + r.nextInt(2)) {
            val cx = w * (0.25f + r.nextFloat() * 0.5f)
            val cy = h * (0.3f + r.nextFloat() * 0.45f)
            val rad = w * (0.12f + r.nextFloat() * 0.18f)
            val col = blobs[r.nextInt(blobs.size)]
            p.shader = RadialGradient(cx, cy, rad, intArrayOf(col, col, Color.TRANSPARENT), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rad, p)
        }
        return bmp
    }

    private fun lighten(c: Int) = Color.rgb((Color.red(c) + 255) / 2, (Color.green(c) + 255) / 2, (Color.blue(c) + 255) / 2)
    private fun darken(c: Int) = Color.rgb(Color.red(c) * 3 / 4, Color.green(c) * 3 / 4, Color.blue(c) * 3 / 4)
}
