package com.orbytedev.tvtimer.app.runtime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.TimerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Báo cho bộ đếm khi màn hình tắt hoặc bật. Hai broadcast này không khai báo được trong manifest,
 * nên service phải gọi [register] và `unregisterReceiver`.
 */
class ScreenStateReceiver(
    private val controller: TimerController,
    private val scope: CoroutineScope,
    private val onScreenOff: () -> Unit = {},
) : BroadcastReceiver() {

    fun register(context: Context) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        context.registerReceiver(this, filter)
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        val command = commandFor(intent?.action) ?: return
        if (command == Command.ScreenOff) onScreenOff()
        // UNDISPATCHED: lệnh xếp hàng ngay, nên tắt rồi bật liền nhau không bị đảo thứ tự.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { controller.dispatch(command) }
    }
}

internal fun commandFor(action: String?): Command? = when (action) {
    Intent.ACTION_SCREEN_OFF -> Command.ScreenOff
    Intent.ACTION_SCREEN_ON -> Command.ScreenOn
    else -> null
}
