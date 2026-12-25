package app.potoq.core.ui.common

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate

/**
 * 오늘 날짜. 자정·시간 변경·시간대 변경 때 바뀐다("오늘"/"어제" 머리글이 앱을 켜 둔 채 자정을 넘겨도 맞게).
 * 타이머 대신 시스템 방송을 쓴다(잠든 기기에서 delay 는 멈춘다).
 */
@Composable
fun rememberToday(): State<LocalDate> {
    val context = LocalContext.current
    val today = remember { mutableStateOf(LocalDate.now()) }
    DisposableEffect(context) {
        today.value = LocalDate.now()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                today.value = LocalDate.now()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED) // 시스템 방송은 그대로 받는다
        onDispose { context.unregisterReceiver(receiver) }
    }
    return today
}
