package com.orbytedev.tvtimer.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry

/** Đọc chữ đang có trên màn hình TV, gồm cả lớp phủ của app, qua cây accessibility như UiAutomator. */
object TvScreenReader {
    fun texts(): List<String> = ArrayList<String>().also { found -> roots().forEach { collect(it, found) } }

    fun shows(text: String) = texts().any { text in it }

    /** Chữ trong nút đang được focus trên lớp phủ của app, tức là nút mà phím OK của remote sẽ bấm. */
    fun focusedTexts(): List<String> {
        val ours = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        val focused = roots().filter { it.packageName == ours }.firstNotNullOfOrNull(::findFocused)
        return ArrayList<String>().also { found -> focused?.let { collect(it, found) } }
    }

    private fun roots(): List<AccessibilityNodeInfo> {
        val automation = EmulatorDevice.automation
        val info = automation.serviceInfo
        val wanted = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        if (info.flags and wanted == 0) automation.serviceInfo = info.apply { flags = flags or wanted }
        return automation.windows.mapNotNull { it.root }
    }

    private fun findFocused(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        node.refresh()
        if (node.isFocused && node.isClickable) return node
        return (0 until node.childCount).firstNotNullOfOrNull { node.getChild(it)?.let(::findFocused) }
    }

    private fun collect(node: AccessibilityNodeInfo, into: MutableList<String>) {
        // Bộ nhớ đệm của cây có thể còn chữ của màn hình trước.
        node.refresh()
        node.text?.let { into.add(it.toString()) }
        node.contentDescription?.let { into.add(it.toString()) }
        for (index in 0 until node.childCount) node.getChild(index)?.let { collect(it, into) }
    }
}
