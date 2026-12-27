package com.orbytedev.tvtimer.app.guard

/**
 * Các app chỉ bố mẹ được mở. Trên TV Sony, màn hình Cài đặt tên là
 * com.sony.dtv.settings.MainSettings nhưng package vẫn là com.android.tv.settings
 * (xem docs/tv-sony-findings.md). Hộp âm lượng com.sony.dtv.sonysystemservice không được chặn.
 */
val DEFAULT_BLOCKED: Set<String> = setOf(
    "com.android.tv.settings",
    "com.android.settings",
    "com.android.vending",
    "com.google.android.packageinstaller",
    "com.android.packageinstaller",
)

class SettingsGuard(private val blocked: Set<String>) {
    fun shouldBlock(packageName: String, parentMode: Boolean): Boolean =
        !parentMode && packageName in blocked
}
