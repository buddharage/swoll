package com.swoll.app.sync

import com.swoll.app.data.db.DailyRecoveryEntity
import com.swoll.app.data.db.HealthDayEntity
import com.swoll.app.data.db.LocationEquipmentEntity
import com.swoll.app.data.db.ProgramDayEntity
import com.swoll.app.data.db.ProgramEntity
import com.swoll.app.data.db.ProgramSlotEntity
import com.swoll.app.data.db.ReadinessCheckInEntity
import com.swoll.app.data.db.SessionExerciseEntity
import com.swoll.app.data.db.SetLogEntity
import com.swoll.app.data.db.SyncDao
import com.swoll.app.data.db.UserProfileEntity
import com.swoll.app.data.db.WorkoutSessionEntity
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Test

/** In-memory SyncDao covering the tables these tests use; others stay empty. */
private class MemoryDao : SyncDao {
    val sets = mutableMapOf<String, SetLogEntity>()
    val profile = mutableMapOf<String, UserProfileEntity>()
    val programs = mutableMapOf<String, ProgramEntity>()
    val sessionExercises = mutableMapOf<String, SessionExerciseEntity>()
    override suspend fun activePrograms() = programs.values.filter { it.isActive && it.deletedAt == null }
    override suspend fun profile(since: Long) = profile.values.filter { it.updatedAt > since }
    override suspend fun locationEquipment(since: Long) = emptyList<LocationEquipmentEntity>()
    override suspend fun programs(since: Long) = programs.values.filter { it.updatedAt > since }
    override suspend fun programDays(since: Long) = emptyList<ProgramDayEntity>()
    override suspend fun programSlots(since: Long) = emptyList<ProgramSlotEntity>()
    override suspend fun sessions(since: Long) = emptyList<WorkoutSessionEntity>()
    override suspend fun sessionExercises(since: Long) = sessionExercises.values.filter { it.updatedAt > since }
    override suspend fun setLogs(since: Long) = sets.values.filter { it.updatedAt > since }
    override suspend fun checkIns(since: Long) = emptyList<ReadinessCheckInEntity>()
    override suspend fun recovery(since: Long) = emptyList<DailyRecoveryEntity>()
    override suspend fun healthDays(since: Long) = emptyList<HealthDayEntity>()
    override suspend fun upsertProfile(rows: List<UserProfileEntity>) { rows.forEach { profile[it.id] = it } }
    override suspend fun upsertLocationEquipment(rows: List<LocationEquipmentEntity>) {}
    override suspend fun upsertPrograms(rows: List<ProgramEntity>) { rows.forEach { programs[it.id] = it } }
    override suspend fun upsertProgramDays(rows: List<ProgramDayEntity>) {}
    override suspend fun upsertProgramSlots(rows: List<ProgramSlotEntity>) {}
    override suspend fun upsertSessions(rows: List<WorkoutSessionEntity>) {}
    override suspend fun upsertSessionExercises(rows: List<SessionExerciseEntity>) { rows.forEach { sessionExercises[it.id] = it } }
    override suspend fun upsertSetLogs(rows: List<SetLogEntity>) { rows.forEach { sets[it.id] = it } }
    override suspend fun upsertCheckIns(rows: List<ReadinessCheckInEntity>) {}
    override suspend fun upsertRecovery(rows: List<DailyRecoveryEntity>) {}
    override suspend fun upsertHealthDays(rows: List<HealthDayEntity>) {}
    override suspend fun profileStamp(id: String) = profile[id]?.updatedAt
    override suspend fun locationEquipmentStamp(id: String): Long? = null
    override suspend fun programStamp(id: String) = programs[id]?.updatedAt
    override suspend fun programDayStamp(id: String): Long? = null
    override suspend fun programSlotStamp(id: String): Long? = null
    override suspend fun sessionStamp(id: String): Long? = null
    override suspend fun sessionExerciseStamp(id: String) = sessionExercises[id]?.updatedAt
    override suspend fun setLogStamp(id: String) = sets[id]?.updatedAt
    override suspend fun checkInStamp(id: String): Long? = null
    override suspend fun recoveryStamp(id: String): Long? = null
    override suspend fun healthDayStamp(id: String): Long? = null
}

private class MemoryRemote : SyncRemote {
    val tables = mutableMapOf<String, MutableMap<String, JsonObject>>()
    override suspend fun userId() = "user-1"
    override suspend fun upsert(table: String, rows: List<JsonObject>) {
        rows.forEach { tables.getOrPut(table) { mutableMapOf() }[(it["id"] as JsonPrimitive).content] = it }
    }
    override suspend fun changedSince(table: String, since: Long) =
        tables[table].orEmpty().values.filter { (it["updated_at"] as JsonPrimitive).long > since }
}

private fun set(id: String, reps: Int, updatedAt: Long, deletedAt: Long? = null) = SetLogEntity(
    id = id, sessionId = "s", sessionExerciseId = "se", exerciseId = "goblet_squat", setIndex = 0,
    weightKg = 10.0, reps = reps, updatedAt = updatedAt, deletedAt = deletedAt,
)

class SyncRepositoryTest {
    @Test fun newerLocalRowIsPushed() = runTest {
        val dao = MemoryDao().apply { sets["a"] = set("a", 10, 100) }
        val remote = MemoryRemote()
        SyncRepository(dao, remote).sync(0, 0)
        val row = remote.tables.getValue("swoll_set_logs").getValue("a")
        assertEquals("user-1", (row["user_id"] as JsonPrimitive).content)
        assertEquals("10", (row["reps"] as JsonPrimitive).content)
        assertTrue("snake_case columns", "session_exercise_id" in row && "updated_at" in row)
    }

    @Test fun newerRemoteRowOverwritesLocal() = runTest {
        val dao = MemoryDao().apply { sets["a"] = set("a", 10, 100) }
        val remote = MemoryRemote()
        val repo = SyncRepository(dao, remote)
        repo.sync(0, 0)
        val edited = JsonObject(remote.tables.getValue("swoll_set_logs").getValue("a") + mapOf("reps" to JsonPrimitive(12), "updated_at" to JsonPrimitive(200)))
        remote.upsert("swoll_set_logs", listOf(edited))
        repo.sync(150, 100)
        assertEquals(12, dao.sets.getValue("a").reps)
    }

    @Test fun olderRemoteRowDoesNotOverwriteLocal() = runTest {
        val dao = MemoryDao().apply { sets["a"] = set("a", 15, 300) }
        val remote = MemoryRemote()
        remote.upsert("swoll_set_logs", listOf(SyncMappers.toRemote(kotlinx.serialization.json.Json.encodeToJsonElement(SetLogEntity.serializer(), set("a", 8, 200)) as JsonObject, "user-1")))
        SyncRepository(dao, remote).sync(250, 0)
        assertEquals(15, dao.sets.getValue("a").reps)
    }

    @Test fun deletePropagates() = runTest {
        val dao = MemoryDao().apply { sets["a"] = set("a", 10, 100) }
        val remote = MemoryRemote()
        val repo = SyncRepository(dao, remote)
        repo.sync(0, 0)
        dao.sets["a"] = set("a", 10, 300, deletedAt = 300)
        repo.sync(100, 100)
        assertEquals("300", (remote.tables.getValue("swoll_set_logs").getValue("a")["deleted_at"] as JsonPrimitive).content)
    }

    @Test fun reinstallRestoresCloudInsteadOfOverwritingIt() = runTest {
        // Fresh install: seeded rows carry updatedAt = 0.
        val dao = MemoryDao().apply {
            profile["profile"] = UserProfileEntity(updatedAt = 0)
            programs["starter"] = ProgramEntity(id = "starter", name = "Starter", weeks = 8, isActive = true, source = com.swoll.app.domain.ProgramSource.STARTER, updatedAt = 0)
        }
        val remote = MemoryRemote()
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        remote.upsert("swoll_user_profile", listOf(SyncMappers.toRemote(json.encodeToJsonElement(UserProfileEntity.serializer(), UserProfileEntity(name = "Thai", onboarded = true, updatedAt = 500)) as JsonObject, "user-1")))
        remote.upsert("swoll_programs", listOf(SyncMappers.toRemote(json.encodeToJsonElement(ProgramEntity.serializer(), ProgramEntity(id = "mine", name = "Mine", weeks = 6, isActive = true, source = com.swoll.app.domain.ProgramSource.COACH, updatedAt = 400)) as JsonObject, "user-1")))

        SyncRepository(dao, remote).sync(0, 0)

        assertEquals("Thai", dao.profile.getValue("profile").name)
        assertEquals("Thai", (remote.tables.getValue("swoll_user_profile").getValue("profile")["name"] as JsonPrimitive).content)
        assertEquals(listOf("mine"), dao.activePrograms().map { it.id })
        assertEquals("false", (remote.tables.getValue("swoll_programs").getValue("starter")["is_active"] as JsonPrimitive).content)
    }

    @Test fun savedWarmupRoundTripsAsSnakeCaseColumns() = runTest {
        val drills = listOf(com.swoll.app.domain.WarmupDrill("Rowing", 300, "Easy pace."))
        val dao = MemoryDao().apply { profile["profile"] = UserProfileEntity(gymWarmup = drills, updatedAt = 100) }
        val remote = MemoryRemote()
        SyncRepository(dao, remote).sync(0, 0)
        val row = remote.tables.getValue("swoll_user_profile").getValue("profile")
        assertEquals("Rowing", (row.getValue("gym_warmup").jsonArray[0].jsonObject["name"] as JsonPrimitive).content)
        assertEquals(kotlinx.serialization.json.JsonNull, row["home_warmup"])

        val fresh = MemoryDao().apply { profile["profile"] = UserProfileEntity(updatedAt = 0) }
        SyncRepository(fresh, remote).sync(0, 0)
        assertEquals(drills, fresh.profile.getValue("profile").gymWarmup)
        assertEquals(null, fresh.profile.getValue("profile").homeWarmup)
    }

    @Test fun coachWarmupSetsRoundTripAsAJsonbColumn() = runTest {
        val warmups = listOf(com.swoll.app.domain.WarmupSet(20.0, 10), com.swoll.app.domain.WarmupSet(40.0, 5))
        fun entry(id: String, w: List<com.swoll.app.domain.WarmupSet>?) =
            SessionExerciseEntity(id = id, sessionId = "s1", position = 0, slotId = null, exerciseId = "barbell_back_squat", targetSets = 3, repLow = 5, repHigh = 8, targetWeightKg = 60.0, warmupSets = w, updatedAt = 100)
        val dao = MemoryDao().apply { sessionExercises["a"] = entry("a", warmups); sessionExercises["b"] = entry("b", null) }
        val remote = MemoryRemote()
        SyncRepository(dao, remote).sync(0, 0)
        val rows = remote.tables.getValue("swoll_session_exercises")
        assertEquals(5, (rows.getValue("a").getValue("warmup_sets").jsonArray[1].jsonObject["reps"] as JsonPrimitive).content.toInt())
        assertEquals(kotlinx.serialization.json.JsonNull, rows.getValue("b")["warmup_sets"])

        val fresh = MemoryDao()
        SyncRepository(fresh, remote).sync(0, 0)
        assertEquals(warmups, fresh.sessionExercises.getValue("a").warmupSets)
        assertEquals(null, fresh.sessionExercises.getValue("b").warmupSets)
    }

    private suspend fun remoteEdit(remote: MemoryRemote, id: String, reps: Int, stamp: Long) {
        val row = remote.tables.getValue("swoll_set_logs").getValue(id)
        remote.upsert("swoll_set_logs", listOf(JsonObject(row + mapOf("reps" to JsonPrimitive(reps), "updated_at" to JsonPrimitive(stamp)))))
    }

    /**
     * The phone's clock can run ahead of the server's, and its own rows move the pull cursor. The MCP server
     * stamps each write just above the newest stamp it can see, so a mid-workout edit still arrives.
     */
    @Test fun mcpEditStampedAboveNewestArrivesDespitePhoneClockAhead() = runTest {
        val dao = MemoryDao().apply { sets["a"] = set("a", 10, 1_000) }
        val remote = MemoryRemote()
        val repo = SyncRepository(dao, remote)
        val (_, push1, pull1) = repo.sync(0, 0)
        val (_, push2, pull2) = repo.sync(push1, pull1)
        assertEquals(1_000L, pull2)
        remoteEdit(remote, "a", 12, 1_001)
        repo.sync(push2, pull2)
        assertEquals(12, dao.sets.getValue("a").reps)
    }

    @Test fun secondMcpEditIsNotUndoneByEchoingTheFirst() = runTest {
        val dao = MemoryDao().apply { sets["a"] = set("a", 10, 100) }
        val remote = MemoryRemote()
        val repo = SyncRepository(dao, remote)
        var marks = repo.sync(0, 0).let { it.second to it.third }
        remoteEdit(remote, "a", 12, 200)
        marks = repo.sync(marks.first, marks.second).let { it.second to it.third }
        remoteEdit(remote, "a", 14, 300)
        repo.sync(marks.first, marks.second)
        assertEquals(14, dao.sets.getValue("a").reps)
        assertEquals("14", (remote.tables.getValue("swoll_set_logs").getValue("a")["reps"] as JsonPrimitive).content)
    }

    @Test fun neverUploadsApiKeyOrChat() {
        val tables = SyncRepository(MemoryDao(), MemoryRemote()).tableNames
        assertFalse(tables.any { "chat" in it || "key" in it || "exercises" == it.removePrefix("swoll_") })
        assertTrue(tables.all { it.startsWith("swoll_") })
    }
}

class SyncMappersTest {
    @Test fun roundTripsKeys() {
        assertEquals("session_exercise_id", SyncMappers.toSnake("sessionExerciseId"))
        assertEquals("hrv_rmssd_ms", SyncMappers.toSnake("hrvRmssdMs"))
        assertEquals("hrvRmssdMs", SyncMappers.toCamel("hrv_rmssd_ms"))
        assertEquals("repLow", SyncMappers.toCamel(SyncMappers.toSnake("repLow")))
    }
}
