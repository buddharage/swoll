package com.swoll.app.timer

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** In-process controller shared by the workout screen, the Coach tools and the notification actions. */
object RestTimer {
    private val _state = MutableStateFlow<RestTimerState?>(null)
    val state: StateFlow<RestTimerState?> = _state

    fun start(context: Context, label: String, seconds: Int) {
        _state.value = RestTimerState.start(label, seconds, System.currentTimeMillis())
        context.startForegroundService(Intent(context, RestTimerService::class.java))
    }

    fun adjust(deltaSeconds: Int) {
        _state.value = _state.value?.adjust(deltaSeconds, System.currentTimeMillis())
    }

    fun markFinished() {
        _state.value = _state.value?.copy(finished = true)
    }

    fun stop() {
        _state.value = null
    }
}
