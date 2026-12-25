# 릴리스·벤치마크 R8 규칙(코어 C, M4). 라이브러리(Hilt·Room·WorkManager·media3·kotlinx.serialization·Compose)는
# 자기 consumer 규칙을 싣고 온다. 여기에는 그 밖에 이름으로 찾는 것만 둔다.

# --- 로그: 릴리스·벤치마크는 PotoqLog 수준 OFF, sink 없음(VariantInit). 호출과 메시지 람다를 통째로 지운다. ---
-assumenosideeffects class app.potoq.core.common.log.PotoqLog {
    public void d(java.lang.String, kotlin.jvm.functions.Function0);
    public void i(java.lang.String, kotlin.jvm.functions.Function0);
    public void w(java.lang.String, java.lang.Throwable, kotlin.jvm.functions.Function0);
    public void e(java.lang.String, java.lang.Throwable, kotlin.jvm.functions.Function0);
    public static void w$default(app.potoq.core.common.log.PotoqLog, java.lang.String, java.lang.Throwable, kotlin.jvm.functions.Function0, int, java.lang.Object);
    public static void e$default(app.potoq.core.common.log.PotoqLog, java.lang.String, java.lang.Throwable, kotlin.jvm.functions.Function0, int, java.lang.Object);
}
# 라이브러리 안의 android.util.Log 호출(반환값을 쓰지 않는 것)도 지운다. 우리 코드는 PotoqDirectLog lint 로 이미 막는다.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static boolean isLoggable(java.lang.String, int);
}

# --- JNI(core:ml). native 메서드 클래스·이름은 기본 규칙(keepclasseswithmembernames native)이 지킨다. ---
# potoq_ort.cpp throwOrt(): FindClass("app/potoq/core/ml/runtime/OrtNativeException") + GetMethodID("<init>", "(ILjava/lang/String;)V").
-keep class app.potoq.core.ml.runtime.OrtNativeException {
    <init>(int, java.lang.String);
}
# native 메서드가 있는 우리 클래스는 이름을 바꾸지 않는다(Java_app_potoq_... 기호와 맞아야 한다).
-keepclasseswithmembernames,includedescriptorclasses class app.potoq.** {
    native <methods>;
}
