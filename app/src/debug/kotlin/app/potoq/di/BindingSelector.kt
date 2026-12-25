package app.potoq.di

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * 디버그 빌드에서 도메인 인터페이스마다 실제/가짜를 고른다.
 * 규칙: "가짜 데이터 우선"이 켜져 있으면 가짜. 실제 구현은 늘 있다(빠지면 Dagger 가 빌드에서 잡는다). 설정은 앱을 다시 시작해야 적용된다
 * (Hilt 싱글턴이 이미 만들어졌으므로). 고른 결과는 디버그 메뉴에 그대로 보인다.
 */
@Singleton
class BindingSelector @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Choice(val name: String, val realAvailable: Boolean, val usingFake: Boolean)

    private val choices = ConcurrentHashMap<String, Choice>()

    val preferFakes: Boolean get() = prefs.getBoolean(KEY_PREFER_FAKES, true)

    fun setPreferFakes(value: Boolean) {
        prefs.edit().putBoolean(KEY_PREFER_FAKES, value).commit()
    }

    fun <T : Any> pick(name: String, real: Provider<out T>, fake: Provider<out T>): T {
        val useFake = preferFakes
        choices[name] = Choice(name, realAvailable = true, usingFake = useFake)
        return if (useFake) fake.get() else real.get()
    }

    /** 지금까지 주입된 인터페이스의 선택(주입되지 않은 것은 아직 없다). */
    fun snapshot(): List<Choice> = choices.values.sortedBy { it.name }

    private companion object {
        const val PREFS = "potoq_debug_bindings"
        const val KEY_PREFER_FAKES = "prefer_fakes"
    }
}
