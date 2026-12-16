package com.swoll.app.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.swoll.app.data.db.Seeder
import com.swoll.app.data.db.SlotSpec
import com.swoll.app.data.db.SwollDatabase
import com.swoll.app.data.repo.HealthRepository
import com.swoll.app.data.repo.ProfileRepository
import com.swoll.app.data.repo.ProgramRepository
import com.swoll.app.data.repo.WorkoutRepository
import com.swoll.app.domain.Location
import com.swoll.app.domain.ProgramSource
import com.swoll.app.domain.ReadinessScale
import com.swoll.app.health.HealthConnectManager
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutRepositoryTest {
    private lateinit var db: SwollDatabase
    private lateinit var workouts: WorkoutRepository
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(context, SwollDatabase::class.java).build()
        val programs = ProgramRepository(db)
        Seeder(db, { context.assets.open(it).bufferedReader().readText() }) { programs.save(it, ProgramSource.STARTER) }.run()
        workouts = WorkoutRepository(db, programs, ProfileRepository(db), HealthRepository(db, HealthConnectManager { null }))
    }

    @After fun tearDown() = db.close()

    @Test fun swapKeepsCompletedSets() = runTest {
        workouts.start(Location.GYM, ReadinessScale.NORMAL, null, null)
        val first = workouts.live()!!.exercises.first()
        workouts.logSet(first.entry.id, 10.0, 10, 7, false)
        val alt = workouts.alternatives(first.entry.id, jointFriendlyOnly = false, unavailable = emptySet()).first()
        workouts.swap(first.entry.id, alt.id)

        val live = workouts.live()!!
        val original = live.exercises.first { it.entry.id == first.entry.id }
        assertEquals(first.exercise.id, original.exercise.id)
        assertEquals(1, original.entry.targetSets)
        assertEquals(1, original.sets.size)
        val replacement = live.exercises[1]
        assertEquals(alt.id, replacement.exercise.id)
        assertEquals(first.entry.targetSets - 1, replacement.entry.targetSets)
    }

    @Test fun compressFitsTimeBudget() = runTest {
        workouts.start(Location.GYM, ReadinessScale.NORMAL, null, null)
        val r = workouts.compress(20)
        assertTrue(r.changes.isNotEmpty())
        assertTrue("estimate ${r.estimatedMinutes}", r.fits && r.estimatedMinutes <= 20)
    }

    @Test fun oneOffWorkoutLeavesRotationAlone() = runTest {
        val programs = ProgramRepository(db)
        val next = programs.nextDay()!!.day.id
        val s = workouts.startOneOff("Extra: Arms", Location.GYM, listOf(SlotSpec("dumbbell_curl", 3, 10, 15)), ReadinessScale.NORMAL, null, null)
        assertNull(s.programDayId)
        val curl = workouts.live()!!.exercises.single()
        assertEquals("dumbbell_curl", curl.exercise.id)
        assertEquals(3, curl.entry.targetSets)
        assertTrue(runCatching { workouts.startOneOff("Again", Location.GYM, listOf(SlotSpec("dumbbell_curl", 3, 10, 15)), ReadinessScale.NORMAL, null, null) }.isFailure)
        workouts.logSet(curl.entry.id, 10.0, 12, null, false)
        workouts.finish()
        assertEquals(next, programs.nextDay()!!.day.id)
    }

    @Test fun homeSwapsGymExercises() = runTest {
        val plan = workouts.plan(Location.HOME)
        assertTrue(plan.items.any { it.substituted })
        assertTrue(plan.items.all { it.fits })
    }

    @Test fun noWarmupSetsUntilCoachAddsThem() = runTest {
        workouts.start(Location.GYM, ReadinessScale.NORMAL, null, null)
        assertTrue(workouts.live()!!.exercises.all { it.warmups.isEmpty() })
        val first = workouts.live()!!.exercises.first()
        val ramp = listOf(com.swoll.app.domain.WarmupSet(10.0, 8), com.swoll.app.domain.WarmupSet(15.0, 5))
        workouts.editSessionExercise(first.entry.id, null, null, null, null, warmupSets = ramp)
        assertEquals(ramp, workouts.live()!!.exercises.first().warmups)
        workouts.editSessionExercise(first.entry.id, null, null, null, null, warmupSets = emptyList())
        assertTrue(workouts.live()!!.exercises.first().warmups.isEmpty())
    }

    @Test fun swapDropsWarmupsPlannedForTheOldLift() = runTest {
        workouts.start(Location.GYM, ReadinessScale.NORMAL, null, null)
        val first = workouts.live()!!.exercises.first()
        workouts.editSessionExercise(first.entry.id, null, null, null, null, warmupSets = listOf(com.swoll.app.domain.WarmupSet(10.0, 8)))
        val alt = workouts.alternatives(first.entry.id, jointFriendlyOnly = false, unavailable = emptySet()).first()
        workouts.swap(first.entry.id, alt.id)
        assertTrue(workouts.live()!!.exercises.first().warmups.isEmpty())
    }

    @Test fun reorderMovesOneExerciseAndShiftsTheRest() = runTest {
        workouts.start(Location.GYM, ReadinessScale.NORMAL, null, null)
        val before = workouts.live()!!.exercises.map { it.entry.id }
        workouts.editSessionExercise(before.last(), null, null, null, null, position = 0)
        val after = workouts.live()!!.exercises
        assertEquals(listOf(before.last()) + before.dropLast(1), after.map { it.entry.id })
        assertEquals(after.indices.toList(), after.map { it.entry.position })
        assertTrue(runCatching { workouts.editSessionExercise(before.first(), null, null, null, null, position = before.size) }.isFailure)
    }

    @Test fun finishingWhenAllExercisesAreDoneIsReady() = runTest {
        workouts.startOneOff("Extra", Location.GYM, listOf(SlotSpec("dumbbell_curl", 1, 10, 15)), ReadinessScale.NORMAL, null, null)
        val curl = workouts.live()!!.exercises.single()
        assertTrue(!workouts.live()!!.readyToFinish)
        workouts.logSet(curl.entry.id, 10.0, 12, null, false)
        assertTrue(workouts.live()!!.readyToFinish)
    }
}
