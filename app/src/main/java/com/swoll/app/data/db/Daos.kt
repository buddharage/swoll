package com.swoll.app.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseDao {
    @Query("SELECT * FROM exercises ORDER BY name")
    suspend fun all(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises ORDER BY name")
    fun observeAll(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun byId(id: String): ExerciseEntity?

    @Query("SELECT * FROM exercises WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<ExerciseEntity>

    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun count(): Int

    @Upsert
    suspend fun upsertAll(rows: List<ExerciseEntity>)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 'profile'")
    suspend fun get(): UserProfileEntity?

    @Query("SELECT * FROM user_profile WHERE id = 'profile'")
    fun observe(): Flow<UserProfileEntity?>

    @Upsert
    suspend fun upsert(row: UserProfileEntity)

    @Query("SELECT * FROM location_equipment WHERE deletedAt IS NULL")
    suspend fun locationEquipment(): List<LocationEquipmentEntity>

    @Query("SELECT * FROM location_equipment WHERE deletedAt IS NULL")
    fun observeLocationEquipment(): Flow<List<LocationEquipmentEntity>>

    @Upsert
    suspend fun upsertLocationEquipment(rows: List<LocationEquipmentEntity>)
}

@Dao
interface ProgramDao {
    @Query("SELECT * FROM programs WHERE isActive = 1 AND deletedAt IS NULL LIMIT 1")
    suspend fun active(): ProgramEntity?

    @Query("SELECT * FROM programs WHERE isActive = 1 AND deletedAt IS NULL LIMIT 1")
    fun observeActive(): Flow<ProgramEntity?>

    @Query("SELECT * FROM programs WHERE id = :id")
    suspend fun byId(id: String): ProgramEntity?

    @Query("SELECT * FROM program_days WHERE programId = :programId AND deletedAt IS NULL ORDER BY dayIndex")
    suspend fun days(programId: String): List<ProgramDayEntity>

    @Query("SELECT * FROM program_days WHERE id = :id")
    suspend fun day(id: String): ProgramDayEntity?

    @Query("SELECT * FROM program_slots WHERE dayId = :dayId AND deletedAt IS NULL ORDER BY position")
    suspend fun slots(dayId: String): List<ProgramSlotEntity>

    @Query("SELECT * FROM program_slots WHERE id = :id")
    suspend fun slot(id: String): ProgramSlotEntity?

    @Query("UPDATE programs SET isActive = 0, updatedAt = :now WHERE isActive = 1")
    suspend fun deactivateAll(now: Long)

    @Upsert suspend fun upsertProgram(row: ProgramEntity)
    @Upsert suspend fun upsertDays(rows: List<ProgramDayEntity>)
    @Upsert suspend fun upsertSlots(rows: List<ProgramSlotEntity>)
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM workout_sessions WHERE endedAt IS NULL AND deletedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun active(): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_sessions WHERE endedAt IS NULL AND deletedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    fun observeActive(): Flow<WorkoutSessionEntity?>

    @Query("SELECT * FROM workout_sessions WHERE id = :id")
    suspend fun byId(id: String): WorkoutSessionEntity?

    @Query(
        "SELECT * FROM workout_sessions WHERE endedAt IS NOT NULL AND deletedAt IS NULL " +
            "AND startedAt >= :from ORDER BY startedAt DESC",
    )
    suspend fun finishedSince(from: Long): List<WorkoutSessionEntity>

    @Query("SELECT * FROM workout_sessions WHERE endedAt IS NOT NULL AND deletedAt IS NULL ORDER BY startedAt DESC")
    fun observeFinished(): Flow<List<WorkoutSessionEntity>>

    @Query(
        "SELECT * FROM workout_sessions WHERE endedAt IS NOT NULL AND deletedAt IS NULL " +
            "AND programDayId IS NOT NULL ORDER BY startedAt DESC LIMIT 1",
    )
    suspend fun lastFinishedProgramSession(): WorkoutSessionEntity?

    @Upsert suspend fun upsert(row: WorkoutSessionEntity)

    @Query("SELECT * FROM session_exercises WHERE sessionId = :sessionId AND deletedAt IS NULL ORDER BY position")
    suspend fun exercises(sessionId: String): List<SessionExerciseEntity>

    @Query("SELECT * FROM session_exercises WHERE sessionId = :sessionId AND deletedAt IS NULL ORDER BY position")
    fun observeExercises(sessionId: String): Flow<List<SessionExerciseEntity>>

    @Query("SELECT * FROM session_exercises WHERE id = :id")
    suspend fun sessionExercise(id: String): SessionExerciseEntity?

    @Upsert suspend fun upsertExercises(rows: List<SessionExerciseEntity>)

    @Query("UPDATE session_exercises SET deletedAt = :now, updatedAt = :now WHERE sessionId = :sessionId AND deletedAt IS NULL")
    suspend fun tombstoneExercises(sessionId: String, now: Long)
}

@Dao
interface SetLogDao {
    @Upsert suspend fun upsert(row: SetLogEntity)

    @Query("SELECT * FROM set_logs WHERE id = :id")
    suspend fun byId(id: String): SetLogEntity?

    @Query("SELECT * FROM set_logs WHERE sessionId = :sessionId AND deletedAt IS NULL ORDER BY completedAt")
    suspend fun forSession(sessionId: String): List<SetLogEntity>

    @Query("SELECT * FROM set_logs WHERE sessionId = :sessionId AND deletedAt IS NULL ORDER BY completedAt")
    fun observeForSession(sessionId: String): Flow<List<SetLogEntity>>

    /** Sets from the most recent finished session (other than [excludeSessionId]) that included this exercise. */
    @Query(
        """
        SELECT s.* FROM set_logs s
        WHERE s.deletedAt IS NULL AND s.exerciseId = :exerciseId AND s.sessionId = (
            SELECT l.sessionId FROM set_logs l
            JOIN workout_sessions w ON w.id = l.sessionId
            WHERE l.exerciseId = :exerciseId AND l.deletedAt IS NULL
              AND w.endedAt IS NOT NULL AND w.deletedAt IS NULL AND w.id != :excludeSessionId
            ORDER BY w.startedAt DESC LIMIT 1
        )
        ORDER BY s.setIndex
        """,
    )
    suspend fun lastSessionSets(exerciseId: String, excludeSessionId: String = ""): List<SetLogEntity>

    @Query(
        """
        SELECT s.* FROM set_logs s JOIN workout_sessions w ON w.id = s.sessionId
        WHERE s.exerciseId = :exerciseId AND s.deletedAt IS NULL AND w.deletedAt IS NULL
          AND w.endedAt IS NOT NULL
        ORDER BY s.completedAt
        """,
    )
    suspend fun historyForExercise(exerciseId: String): List<SetLogEntity>

    @Query(
        """
        SELECT s.* FROM set_logs s JOIN workout_sessions w ON w.id = s.sessionId
        WHERE s.deletedAt IS NULL AND w.deletedAt IS NULL AND w.endedAt IS NOT NULL
          AND s.completedAt >= :from
        ORDER BY s.completedAt
        """,
    )
    suspend fun finishedSince(from: Long): List<SetLogEntity>

    @Query("SELECT DISTINCT exerciseId FROM set_logs WHERE deletedAt IS NULL")
    suspend fun exercisesWithHistory(): List<String>

    @Query("UPDATE set_logs SET deletedAt = :now, updatedAt = :now WHERE sessionId = :sessionId AND deletedAt IS NULL")
    suspend fun tombstoneForSession(sessionId: String, now: Long)
}

@Dao
interface RecoveryDao {
    @Upsert suspend fun upsert(row: DailyRecoveryEntity)

    @Upsert suspend fun upsertDays(rows: List<HealthDayEntity>)

    @Query("SELECT * FROM health_days WHERE epochDay >= :fromDay AND deletedAt IS NULL ORDER BY epochDay")
    suspend fun healthDaysSince(fromDay: Long): List<HealthDayEntity>

    @Query("SELECT * FROM daily_recovery WHERE epochDay = :epochDay AND deletedAt IS NULL")
    suspend fun forDay(epochDay: Long): DailyRecoveryEntity?

    @Query("SELECT * FROM daily_recovery WHERE deletedAt IS NULL ORDER BY epochDay DESC LIMIT 1")
    fun observeLatest(): Flow<DailyRecoveryEntity?>

    @Query("SELECT * FROM daily_recovery WHERE epochDay >= :fromDay AND deletedAt IS NULL ORDER BY epochDay")
    suspend fun since(fromDay: Long): List<DailyRecoveryEntity>

    @Upsert suspend fun upsertCheckIn(row: ReadinessCheckInEntity)

    @Query("SELECT * FROM readiness_checkins WHERE epochDay = :epochDay AND deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1")
    suspend fun checkInForDay(epochDay: Long): ReadinessCheckInEntity?
}

@Dao
interface ChatDao {
    @Upsert suspend fun upsert(row: ChatMessageEntity)

    @Query("SELECT * FROM chat_messages WHERE conversation = :conversation ORDER BY createdAt")
    suspend fun messages(conversation: String): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages WHERE conversation = :conversation ORDER BY createdAt")
    fun observe(conversation: String): Flow<List<ChatMessageEntity>>

    @Query("DELETE FROM chat_messages WHERE conversation = :conversation")
    suspend fun clear(conversation: String)
}

/** Rows changed since a timestamp, and raw upserts, for two-way sync. Library and chat never sync. */
@Dao
interface SyncDao {
    @Query("SELECT * FROM user_profile WHERE updatedAt > :since") suspend fun profile(since: Long): List<UserProfileEntity>
    @Query("SELECT * FROM location_equipment WHERE updatedAt > :since") suspend fun locationEquipment(since: Long): List<LocationEquipmentEntity>
    @Query("SELECT * FROM programs WHERE updatedAt > :since") suspend fun programs(since: Long): List<ProgramEntity>
    @Query("SELECT * FROM program_days WHERE updatedAt > :since") suspend fun programDays(since: Long): List<ProgramDayEntity>
    @Query("SELECT * FROM program_slots WHERE updatedAt > :since") suspend fun programSlots(since: Long): List<ProgramSlotEntity>
    @Query("SELECT * FROM workout_sessions WHERE updatedAt > :since") suspend fun sessions(since: Long): List<WorkoutSessionEntity>
    @Query("SELECT * FROM session_exercises WHERE updatedAt > :since") suspend fun sessionExercises(since: Long): List<SessionExerciseEntity>
    @Query("SELECT * FROM set_logs WHERE updatedAt > :since") suspend fun setLogs(since: Long): List<SetLogEntity>
    @Query("SELECT * FROM readiness_checkins WHERE updatedAt > :since") suspend fun checkIns(since: Long): List<ReadinessCheckInEntity>
    @Query("SELECT * FROM daily_recovery WHERE updatedAt > :since") suspend fun recovery(since: Long): List<DailyRecoveryEntity>
    @Query("SELECT * FROM health_days WHERE updatedAt > :since") suspend fun healthDays(since: Long): List<HealthDayEntity>

    @Upsert suspend fun upsertProfile(rows: List<UserProfileEntity>)
    @Upsert suspend fun upsertLocationEquipment(rows: List<LocationEquipmentEntity>)
    @Upsert suspend fun upsertPrograms(rows: List<ProgramEntity>)
    @Upsert suspend fun upsertProgramDays(rows: List<ProgramDayEntity>)
    @Upsert suspend fun upsertProgramSlots(rows: List<ProgramSlotEntity>)
    @Upsert suspend fun upsertSessions(rows: List<WorkoutSessionEntity>)
    @Upsert suspend fun upsertSessionExercises(rows: List<SessionExerciseEntity>)
    @Upsert suspend fun upsertSetLogs(rows: List<SetLogEntity>)
    @Upsert suspend fun upsertCheckIns(rows: List<ReadinessCheckInEntity>)
    @Upsert suspend fun upsertRecovery(rows: List<DailyRecoveryEntity>)
    @Upsert suspend fun upsertHealthDays(rows: List<HealthDayEntity>)

    @Query("SELECT * FROM programs WHERE isActive = 1 AND deletedAt IS NULL") suspend fun activePrograms(): List<ProgramEntity>

    @Query("SELECT updatedAt FROM user_profile WHERE id = :id") suspend fun profileStamp(id: String): Long?
    @Query("SELECT updatedAt FROM location_equipment WHERE id = :id") suspend fun locationEquipmentStamp(id: String): Long?
    @Query("SELECT updatedAt FROM programs WHERE id = :id") suspend fun programStamp(id: String): Long?
    @Query("SELECT updatedAt FROM program_days WHERE id = :id") suspend fun programDayStamp(id: String): Long?
    @Query("SELECT updatedAt FROM program_slots WHERE id = :id") suspend fun programSlotStamp(id: String): Long?
    @Query("SELECT updatedAt FROM workout_sessions WHERE id = :id") suspend fun sessionStamp(id: String): Long?
    @Query("SELECT updatedAt FROM session_exercises WHERE id = :id") suspend fun sessionExerciseStamp(id: String): Long?
    @Query("SELECT updatedAt FROM set_logs WHERE id = :id") suspend fun setLogStamp(id: String): Long?
    @Query("SELECT updatedAt FROM readiness_checkins WHERE id = :id") suspend fun checkInStamp(id: String): Long?
    @Query("SELECT updatedAt FROM daily_recovery WHERE id = :id") suspend fun recoveryStamp(id: String): Long?
    @Query("SELECT updatedAt FROM health_days WHERE id = :id") suspend fun healthDayStamp(id: String): Long?
}
