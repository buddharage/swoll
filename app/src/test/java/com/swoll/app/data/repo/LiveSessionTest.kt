package com.swoll.app.data.repo

import com.swoll.app.TestData
import com.swoll.app.data.db.SessionExerciseEntity
import com.swoll.app.data.db.WorkoutSessionEntity
import com.swoll.app.domain.Location
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSessionTest {
    private val session = WorkoutSessionEntity(id = "s1", programDayId = null, name = "Day A", location = Location.GYM, startedAt = 0)

    private fun exercise(targetSets: Int, working: Int, warmups: Int = 0) = LiveExercise(
        entry = SessionExerciseEntity(sessionId = "s1", position = 0, slotId = null, exerciseId = "goblet_squat", targetSets = targetSets, repLow = 8, repHigh = 12, targetWeightKg = 20.0),
        exercise = TestData.exercise("goblet_squat"),
        sets = List(warmups) { TestData.set("goblet_squat", 10.0, 8, it, warmup = true) } + List(working) { TestData.set("goblet_squat", 20.0, 10, it) },
        lastTime = emptyList(), warmups = emptyList(), restSeconds = 90,
    )

    @Test fun finishesOnceEveryExerciseIsDone() {
        assertTrue(LiveSession(session, listOf(exercise(3, 3), exercise(2, 2))).readyToFinish)
        assertFalse(LiveSession(session, listOf(exercise(3, 3), exercise(2, 1))).readyToFinish)
    }

    @Test fun neverFinishesAWorkoutWithNoWorkingSets() {
        assertFalse(LiveSession(session, emptyList()).readyToFinish)
        // Everything skipped before a working set: finish() would refuse, so the user abandons it instead.
        assertFalse(LiveSession(session, listOf(exercise(0, 0, warmups = 2))).readyToFinish)
    }

    @Test fun aSkippedExerciseDoesNotHoldUpTheFinish() {
        assertTrue(LiveSession(session, listOf(exercise(3, 3), exercise(0, 0))).readyToFinish)
    }
}
