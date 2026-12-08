package com.swoll.app.timer

/** Pure countdown state; time is passed in so it can be tested without a clock. */
data class RestTimerState(
    val label: String,
    val endsAtMillis: Long,
    val totalSeconds: Int,
    val finished: Boolean = false,
) {
    fun remainingSeconds(now: Long): Int = (((endsAtMillis - now).coerceAtLeast(0) + 999) / 1000).toInt()

    /** Adds or removes time; never ends in the past. */
    fun adjust(deltaSeconds: Int, now: Long): RestTimerState {
        val end = (endsAtMillis + deltaSeconds * 1000L).coerceAtLeast(now)
        return copy(endsAtMillis = end, totalSeconds = (totalSeconds + deltaSeconds).coerceAtLeast(0), finished = false)
    }

    companion object {
        fun start(label: String, seconds: Int, now: Long) = RestTimerState(label, now + seconds * 1000L, seconds)
    }
}
