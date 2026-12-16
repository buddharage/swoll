package com.swoll.app.data.repo

import com.swoll.app.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RetimeTest {
    private val start = 1_000_000_000_000L
    private val minute = 60_000L
    private fun set(m: Int) = TestData.set("goblet_squat", 20.0, 10).copy(completedAt = start + m * minute)

    @Test fun movingAWorkoutMovesItsSets() {
        val day = 86_400_000L
        val moved = retime(start, listOf(set(5), set(20)), start - day, start - day + 45 * minute)
        assertEquals(listOf(start - day + 5 * minute, start - day + 20 * minute), moved.map { it.completedAt })
    }

    @Test fun shorteningClampsLateSetsToTheNewEnd() {
        val moved = retime(start, listOf(set(5), set(50)), start, start + 30 * minute)
        assertEquals(listOf(start + 30 * minute), moved.map { it.completedAt })
    }

    @Test fun unchangedSetsAreLeftAlone() {
        assertTrue(retime(start, listOf(set(5)), start, start + 60 * minute).isEmpty())
    }

    @Test fun renameKeepsTheExactTiming() {
        // 47.5 minutes: a whole-minute round trip would shorten it.
        val end = start + 47 * minute + 30_000
        assertEquals(start to end, newTiming(start, end, null, null))
        assertTrue(retime(start, listOf(set(47)), start, end).isEmpty())
    }

    @Test fun movingKeepsDurationAndMinutesSetsIt() {
        val end = start + 40 * minute
        assertEquals(start + minute to end + minute, newTiming(start, end, start + minute, null))
        assertEquals(start to start + 25 * minute, newTiming(start, end, null, 25))
        assertTrue(runCatching { newTiming(start, end, null, 0) }.isFailure)
    }

    @Test fun aWorkoutLeftRunningIsSavedAsNinetyMinutes() {
        assertEquals(start + 40 * minute, cappedEnd(start, start + 40 * minute))
        assertEquals(start + 90 * minute, cappedEnd(start, start + 300 * minute))
    }
}
