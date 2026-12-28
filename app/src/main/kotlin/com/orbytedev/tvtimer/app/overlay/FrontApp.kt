package com.orbytedev.tvtimer.app.overlay

/** Windows that appear on top of the app being watched: the Sony volume box and the system bars. */
private val DRAWN_OVER_APPS = setOf("com.sony.dtv.sonysystemservice", "com.android.systemui")

/** The app being watched, as far as window changes tell. */
class FrontApp(private val ownPackage: String) {
    var packageName: String? = null
        private set

    fun onWindow(packageName: String) {
        if (packageName != ownPackage && packageName !in DRAWN_OVER_APPS) this.packageName = packageName
    }
}
