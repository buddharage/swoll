package com.swoll.app.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.swoll.app.data.db.SeedData
import com.swoll.app.data.db.Seeder
import com.swoll.app.data.db.SetLogEntity
import com.swoll.app.data.db.SwollDatabase
import com.swoll.app.data.db.WorkoutSessionEntity
import com.swoll.app.data.repo.ProgramRepository
import com.swoll.app.domain.Location
import com.swoll.app.domain.ProgramSource
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private lateinit var db: SwollDatabase
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, SwollDatabase::class.java).build()
    }

    @After fun tearDown() = db.close()

    private fun asset(name: String) = context.assets.open(name).bufferedReader().use { it.readText() }

    @Test fun seederInsertsLibraryAndStarterProgram() = runTest {
        val programs = ProgramRepository(db)
        Seeder(db, ::asset) { programs.save(it, ProgramSource.STARTER) }.run()
        assertEquals(SeedData.parseExercises(asset("exercises.json")).size, db.exercises().count())
        val active = programs.active()
        assertNotNull(active)
        assertEquals(3, active!!.days.size)
        assertEquals(3, db.profile().locationEquipment().size)
    }

    @Test fun lastSessionSetsPerExercise() = runTest {
        val old = WorkoutSessionEntity(programDayId = null, name = "old", location = Location.GYM, startedAt = 1000, endedAt = 2000)
        val recent = WorkoutSessionEntity(programDayId = null, name = "recent", location = Location.GYM, startedAt = 3000, endedAt = 4000)
        val live = WorkoutSessionEntity(programDayId = null, name = "live", location = Location.GYM, startedAt = 5000)
        listOf(old, recent, live).forEach { db.sessions().upsert(it) }
        fun set(session: String, ex: String, w: Double, i: Int) =
            SetLogEntity(sessionId = session, sessionExerciseId = "x", exerciseId = ex, setIndex = i, weightKg = w, reps = 10)
        db.sets().upsert(set(old.id, "goblet_squat", 10.0, 0))
        db.sets().upsert(set(recent.id, "goblet_squat", 12.0, 0))
        db.sets().upsert(set(recent.id, "goblet_squat", 12.0, 1))
        db.sets().upsert(set(recent.id, "lat_pulldown", 30.0, 0))
        db.sets().upsert(set(live.id, "goblet_squat", 14.0, 0))

        val last = db.sets().lastSessionSets("goblet_squat", excludeSessionId = live.id)
        assertEquals(2, last.size)
        assertEquals(12.0, last.first().weightKg, 0.0)
    }
}
