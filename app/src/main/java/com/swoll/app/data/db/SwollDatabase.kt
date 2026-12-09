package com.swoll.app.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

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
        ChatMessageEntity::class,
    ],
    version = 3,
    exportSchema = true,
    // Additive changes only; each new version needs its schema JSON in app/schemas and an entry here.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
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

    companion object {
        fun build(context: Context): SwollDatabase =
            Room.databaseBuilder(context, SwollDatabase::class.java, "swoll.db")
                .build()
    }
}
