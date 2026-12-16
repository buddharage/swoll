package com.swoll.app.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map

@Database(
    entities = [
        ExerciseEntity::class,
        UserProfileEntity::class,
        LocationEquipmentEntity::class,
        ProgramEntity::class,
        ProgramDayEntity::class,
        ProgramSlotEntity::class,
        WorkoutSessionEntity::class,
        SessionExerciseEntity::class,
        SetLogEntity::class,
        ReadinessCheckInEntity::class,
        DailyRecoveryEntity::class,
        HealthDayEntity::class,
        ChatMessageEntity::class,
    ],
    version = 6,
    exportSchema = true,
    // Additive changes only; each new version needs its schema JSON in app/schemas and an entry here.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6)],
)
@TypeConverters(Converters::class)
abstract class SwollDatabase : RoomDatabase() {
    abstract fun exercises(): ExerciseDao
    abstract fun profile(): ProfileDao
    abstract fun programs(): ProgramDao
    abstract fun sessions(): SessionDao
    abstract fun sets(): SetLogDao
    abstract fun recovery(): RecoveryDao
    abstract fun chat(): ChatDao
    abstract fun sync(): SyncDao

    /**
     * Emits after any write to the user's training data, from the app, Coach or a sync pull, so screens that
     * load once can reload. Excludes daily_recovery and readiness_checkins: loading the Today screen writes them.
     */
    @OptIn(FlowPreview::class)
    fun trainingChanges(): Flow<Unit> =
        invalidationTracker.createFlow(
            "user_profile", "location_equipment", "programs", "program_days", "program_slots",
            "workout_sessions", "session_exercises", "set_logs", emitInitialState = false,
        ).debounce(300).map { }

    companion object {
        fun build(context: Context): SwollDatabase =
            Room.databaseBuilder(context, SwollDatabase::class.java, "swoll.db")
                .build()
    }
}
