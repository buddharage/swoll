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
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Remote side of sync, behind an interface so the merge rules can be tested without a server. */
interface SyncRemote {
    suspend fun userId(): String
    suspend fun upsert(table: String, rows: List<JsonObject>)
    suspend fun changedSince(table: String, since: Long): List<JsonObject>
}

data class SyncResult(val pushed: Int, val pulled: Int)

/**
 * Last-writer-wins per row on updatedAt. deletedAt tombstones travel like any other change.
 * The API key and chat history are not in any synced table.
 */
class SyncRepository(private val dao: SyncDao, private val remote: SyncRemote) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = true }

    private inner class Table<T : Any>(
        val name: String,
        val serializer: KSerializer<T>,
        val changed: suspend (Long) -> List<T>,
        val stamp: suspend (String) -> Long?,
        val upsert: suspend (List<T>) -> Unit,
        val id: (T) -> String,
        val updatedAt: (T) -> Long,
    ) {
        suspend fun push(since: Long, userId: String): Int {
            val rows = changed(since)
            if (rows.isNotEmpty()) {
                remote.upsert(name, rows.map { SyncMappers.toRemote(json.encodeToJsonElement(serializer, it).jsonObject, userId) })
            }
            return rows.size
        }

        suspend fun pull(since: Long): Pair<Int, Long> {
            var newest = since
            val incoming = remote.changedSince(name, since).map { json.decodeFromJsonElement(serializer, SyncMappers.toLocal(it)) }
            val newer = incoming.filter { row ->
                newest = maxOf(newest, updatedAt(row))
                val local = stamp(id(row))
                local == null || updatedAt(row) > local
            }
            if (newer.isNotEmpty()) upsert(newer)
            return newer.size to newest
        }
    }

    private val tables: List<Table<*>> = listOf(
        Table("swoll_user_profile", UserProfileEntity.serializer(), dao::profile, dao::profileStamp, dao::upsertProfile, { it.id }, { it.updatedAt }),
        Table("swoll_location_equipment", LocationEquipmentEntity.serializer(), dao::locationEquipment, dao::locationEquipmentStamp, dao::upsertLocationEquipment, { it.id }, { it.updatedAt }),
        Table("swoll_programs", ProgramEntity.serializer(), dao::programs, dao::programStamp, dao::upsertPrograms, { it.id }, { it.updatedAt }),
        Table("swoll_program_days", ProgramDayEntity.serializer(), dao::programDays, dao::programDayStamp, dao::upsertProgramDays, { it.id }, { it.updatedAt }),
        Table("swoll_program_slots", ProgramSlotEntity.serializer(), dao::programSlots, dao::programSlotStamp, dao::upsertProgramSlots, { it.id }, { it.updatedAt }),
        Table("swoll_workout_sessions", WorkoutSessionEntity.serializer(), dao::sessions, dao::sessionStamp, dao::upsertSessions, { it.id }, { it.updatedAt }),
        Table("swoll_session_exercises", SessionExerciseEntity.serializer(), dao::sessionExercises, dao::sessionExerciseStamp, dao::upsertSessionExercises, { it.id }, { it.updatedAt }),
        Table("swoll_set_logs", SetLogEntity.serializer(), dao::setLogs, dao::setLogStamp, dao::upsertSetLogs, { it.id }, { it.updatedAt }),
        Table("swoll_readiness_checkins", ReadinessCheckInEntity.serializer(), dao::checkIns, dao::checkInStamp, dao::upsertCheckIns, { it.id }, { it.updatedAt }),
        Table("swoll_daily_recovery", DailyRecoveryEntity.serializer(), dao::recovery, dao::recoveryStamp, dao::upsertRecovery, { it.id }, { it.updatedAt }),
        Table("swoll_health_days", HealthDayEntity.serializer(), dao::healthDays, dao::healthDayStamp, dao::upsertHealthDays, { it.id }, { it.updatedAt }),
    )

    val tableNames: List<String> get() = tables.map { it.name }

    /** A pull can bring an active program from another device; the most recently changed one wins. */
    private suspend fun keepOneActiveProgram() {
        val active = dao.activePrograms()
        if (active.size <= 1) return
        val keep = active.maxBy { it.updatedAt }
        val now = System.currentTimeMillis()
        dao.upsertPrograms(active.filter { it.id != keep.id }.map { it.copy(isActive = false, updatedAt = now) })
    }

    /**
     * Pushes local changes since [lastPush] and pulls remote changes since [lastPull].
     * Returns the new marks alongside the counts so the caller persists them only on success.
     */
    suspend fun sync(lastPush: Long, lastPull: Long): Triple<SyncResult, Long, Long> {
        val started = System.currentTimeMillis()
        val userId = remote.userId()
        var pulled = 0
        var newestPull = lastPull
        // Pull first so a newer remote edit isn't overwritten by an older local row on push.
        for (t in tables) {
            val (n, newest) = t.pull(lastPull)
            pulled += n
            newestPull = maxOf(newestPull, newest)
        }
        keepOneActiveProgram()
        var pushed = 0
        for (t in tables) pushed += t.push(lastPush, userId)
        return Triple(SyncResult(pushed, pulled), started, newestPull)
    }
}
