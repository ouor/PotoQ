package app.potoq.core.ml

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.common.log.PotoqLog
import java.io.File
import org.junit.Assume.assumeTrue

/**
 * 기기 테스트용 모델 위치. `scripts/dev/push-models.ps1 -Package app.potoq.core.ml.test -Inbox files/potoq-models-v1`
 * 처럼 테스트 APK 의 외부 파일 폴더에 넣는다(개인 사진 없음, 모델·합성 자료만).
 */
object TestBundle {
    val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    val args get() = InstrumentationRegistry.getArguments()

    val root: File get() = File(context.getExternalFilesDir(null), args.getString("bundle") ?: "potoq-models-v1")

    fun requireBundle(): File {
        assumeTrue("모델 묶음 없음: $root", File(root, "siglip2/image_encoder.onnx").isFile)
        return root
    }

    fun flag(name: String, default: Boolean): Boolean = args.getString(name)?.let { it == "1" || it == "true" } ?: default

    init {
        PotoqLog.sink = PotoqLog.Sink { p, tag, msg, e -> android.util.Log.println(p.ordinal + 3, tag, msg + (e?.let { "\n" + android.util.Log.getStackTraceString(it) } ?: "")) }
    }
}

/** 측정값을 logcat(태그 Potoq/Measure)에 남긴다. */
fun measure(key: String, value: Any) {
    android.util.Log.i("Potoq/Measure", "$key=$value")
}
