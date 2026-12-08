package com.swoll.app.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Handles the notification's -15s / +15s / Skip buttons without starting anything new. */
class RestTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PLUS -> RestTimer.adjust(15)
            ACTION_MINUS -> RestTimer.adjust(-15)
            ACTION_SKIP -> RestTimer.stop()
        }
    }

    companion object {
        const val ACTION_PLUS = "com.swoll.app.timer.PLUS"
        const val ACTION_MINUS = "com.swoll.app.timer.MINUS"
        const val ACTION_SKIP = "com.swoll.app.timer.SKIP"
    }
}
