package com.orbytedev.tvtimer.probe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.net.Inet4Address
import java.net.NetworkInterface

/** Hiện địa chỉ để mở trên điện thoại và nút vào trang Trợ năng. */
class ProbeActivity : Activity() {
    override fun onResume() {
        super.onResume()
        val ip = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .joinToString("\n") { "http://${it.hostAddress}:8080" }
            .ifEmpty { "(TV chưa có mạng)" }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(TextView(context).apply {
                text = "TV Probe\n\nBật dịch vụ TV Probe trong Trợ năng, rồi mở trên điện thoại:\n$ip\n"
                textSize = 24f
                gravity = Gravity.CENTER
            })
            addView(Button(context).apply {
                text = "Mở cài đặt Trợ năng"
                setOnClickListener {
                    runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        })
    }
}
