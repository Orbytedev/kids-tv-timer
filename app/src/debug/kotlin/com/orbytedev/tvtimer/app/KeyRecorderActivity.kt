package com.orbytedev.tvtimer.app

import android.app.Activity
import android.view.KeyEvent
import java.util.concurrent.CopyOnWriteArrayList

/** Debug builds only. Records the keys that reach an ordinary app, for the overlay tests. */
class KeyRecorderActivity : Activity() {
    override fun onResume() {
        super.onResume()
        resumes++
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        events.add(KeyEvent(event))
        return true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        focused = hasFocus
    }

    companion object {
        val events = CopyOnWriteArrayList<KeyEvent>()

        @Volatile
        var focused = false

        /** Counts up each time the activity comes to the front, so a test can tell it started. */
        @Volatile
        var resumes = 0
    }
}
