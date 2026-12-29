package com.orbytedev.tvtimer.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityNodeInfo

/** Đọc chữ đang có trên màn hình TV, gồm cả lớp phủ của app, qua cây accessibility như UiAutomator. */
object TvScreenReader {
    fun texts(): List<String> {
        val automation = EmulatorDevice.automation
        val info = automation.serviceInfo
        val wanted = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        if (info.flags and wanted == 0) automation.serviceInfo = info.apply { flags = flags or wanted }
        val found = ArrayList<String>()
        automation.windows.forEach { window -> window.root?.let { collect(it, found) } }
        return found
    }

    fun shows(text: String) = texts().any { text in it }

    private fun collect(node: AccessibilityNodeInfo, into: MutableList<String>) {
        // Bộ nhớ đệm của cây có thể còn chữ của màn hình trước.
        node.refresh()
        node.text?.let { into.add(it.toString()) }
        node.contentDescription?.let { into.add(it.toString()) }
        for (index in 0 until node.childCount) node.getChild(index)?.let { collect(it, into) }
    }
}
