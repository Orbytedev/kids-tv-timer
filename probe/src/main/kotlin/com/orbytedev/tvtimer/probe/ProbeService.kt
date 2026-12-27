package com.orbytedev.tvtimer.probe

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView

class ProbeService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var log: ProbeLog
    private var server: ProbeServer? = null
    private var overlay: TextView? = null
    private var secondsLeft = 0
    private var lastKey = "(chưa bấm phím nào)"

    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener { }
            .build()
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = log.add(intent.action!!.substringAfterLast('.'))
    }

    private val tick = object : Runnable {
        override fun run() {
            if (--secondsLeft <= 0) return hide()
            render()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onServiceConnected() {
        log = ProbeLog(this)
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        log.add("service connected, $version")
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        server = ProbeServer(
            show = { handler.post { show(goHome = false) } },
            homeShow = { handler.post { show(goHome = true) } },
            hide = { handler.post { hide() } },
            log = log,
        ).also { it.start() }
    }

    private fun show(goHome: Boolean) {
        hide()
        log.add(if (goHome) "home-show" else "show")
        if (goHome) {
            log.add("GLOBAL_ACTION_HOME ok=${performGlobalAction(GLOBAL_ACTION_HOME)}")
            val result = getSystemService(AudioManager::class.java).requestAudioFocus(focusRequest)
            log.add("audio focus result=$result")
            // Đợi Home hiện xong rồi mới phủ.
            handler.postDelayed(::addOverlay, 700)
        } else {
            addOverlay()
        }
    }

    private fun addOverlay() {
        if (overlay != null) return
        val view = object : TextView(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                record("window", event)
                return !isVolume(event.keyCode)
            }
        }.apply {
            setBackgroundColor(Color.rgb(0x17, 0x16, 0x3A))
            setTextColor(Color.rgb(0xFF, 0xF8, 0xEC))
            textSize = 28f
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        )
        getSystemService(WindowManager::class.java).addView(view, params)
        view.requestFocus()
        overlay = view
        secondsLeft = 60
        render()
        handler.postDelayed(tick, 1000)
        log.add("overlay added")
    }

    private fun hide() {
        handler.removeCallbacksAndMessages(null)
        overlay?.let {
            getSystemService(WindowManager::class.java).removeView(it)
            overlay = null
            log.add("overlay removed")
        }
        getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focusRequest)
    }

    private fun render() {
        overlay?.text = "TV PROBE: lớp phủ đang bật\nTự gỡ sau $secondsLeft giây\n\nPhím vừa bấm:\n$lastKey"
    }

    private fun record(source: String, event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return
        lastKey = "${KeyEvent.keyCodeToString(event.keyCode)} (${event.keyCode})"
        log.add("key $lastKey via $source, overlay=${overlay != null}")
        render()
    }

    private fun isVolume(code: Int) =
        code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE

    // Chỉ nuốt phím khi đang phủ; không phủ thì remote phải dùng bình thường.
    override fun onKeyEvent(event: KeyEvent): Boolean {
        record("filter", event)
        return overlay != null && !isVolume(event.keyCode)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            log.add("window ${event.packageName} ${event.className}")
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        log.add("service unbound")
        hide()
        server?.stop()
        unregisterReceiver(screen)
        return super.onUnbind(intent)
    }
}
