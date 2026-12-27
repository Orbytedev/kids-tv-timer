package com.orbytedev.tvtimer.tvui.screen

/** Địa chỉ trang điện thoại theo cách hiện trên TV: bỏ "http://" và dấu gạch cuối. */
internal fun displayAddress(url: String) = url.substringAfter("://").trimEnd('/')
