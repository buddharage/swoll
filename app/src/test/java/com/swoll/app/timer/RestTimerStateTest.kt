package com.swoll.app.timer

import org.junit.Assert.assertEquals
import org.junit.Test

class RestTimerStateTest {
    @Test fun countsDown() {
        val s = RestTimerState.start("Squat", 90, now = 0)
        assertEquals(90, s.remainingSeconds(0))
        assertEquals(30, s.remainingSeconds(60_000))
        assertEquals(0, s.remainingSeconds(200_000))
    }

    @Test fun adjustClampsAtZero() {
        val s = RestTimerState.start("Squat", 10, now = 0).adjust(-15, now = 0)
        assertEquals(0, s.remainingSeconds(0))
        assertEquals(25, RestTimerState.start("Squat", 10, now = 0).adjust(15, now = 0).remainingSeconds(0))
    }
}
