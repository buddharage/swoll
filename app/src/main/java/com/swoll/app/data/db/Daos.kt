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
}

@Dao
interface RecoveryDao {
    @Upsert suspend fun upsert(row: DailyRecoveryEntity)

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
