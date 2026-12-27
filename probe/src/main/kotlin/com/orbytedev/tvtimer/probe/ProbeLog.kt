package com.orbytedev.tvtimer.probe

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ghi ra file để còn đọc được sau khi rút điện. */
class ProbeLog(context: Context) {
    private val file = File(context.filesDir, "probe.log")

    @Synchronized
    fun add(message: String) {
        if (file.length() > 200_000) file.writeText(file.readText().takeLast(100_000))
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        // "+Ns" là số giây kể từ lúc TV khởi động.
        file.appendText("$time +${SystemClock.elapsedRealtime() / 1000}s $message\n")
        Log.i("TvProbe", message)
    }

    @Synchronized
    fun read(): String = if (file.exists()) file.readText() else ""
}
