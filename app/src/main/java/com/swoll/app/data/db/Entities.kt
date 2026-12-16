package com.swoll.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.LoadType
import com.swoll.app.domain.Location
import com.swoll.app.domain.MovementPattern
import com.swoll.app.domain.Muscle
import com.swoll.app.domain.ProgramSource
import com.swoll.app.domain.ReadinessScale
import com.swoll.app.domain.Units
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/**
 * Library row. Seeded from assets, never edited by the user, so it carries no sync columns.
 */
@Serializable
@Entity(tableName = "exercises")
data class ExerciseEntity(
    @PrimaryKey val id: String,
    val name: String,
    val pattern: MovementPattern,
    val primaryMuscles: List<Muscle>,
    val secondaryMuscles: List<Muscle>,
    val equipment: Set<Equipment>,
    val loadType: LoadType,
    val isCompound: Boolean,
    val jointFriendly: Boolean,
    val setup: String,
    val execution: String,
    val breathing: String,
    val mistake1: String,
    val mistake2: String,
    val instructions: List<String> = emptyList(),
    val repRangeLow: Int,
    val repRangeHigh: Int,
    val startWeightKg: Double,
    val imagePaths: List<String> = emptyList(),
    val videoUrl: String? = null,
    val videoAuthor: String? = null,
    val videoLicense: String? = null,
    val sourceId: String? = null,
)

/*
 * Every user-data table below carries a client-generated UUID id plus updatedAt / deletedAt,
 * which is what two-way sync keys on (newer updatedAt wins; deletedAt is a tombstone).
 */

@Serializable
@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: String = PROFILE_ID,
    val name: String = "",
    val goals: String = "",
    val experience: String = "Complete beginner",
    val daysPerWeek: Int = 3,
    val sessionMinutes: Int = 45,
    val injuries: String = "",
    val units: Units = Units.LB,
    val currentLocation: Location = Location.GYM,
    val bodyWeightKg: Double? = null,
    /** Superseded by [birthDate]; kept for profiles saved by 0.4.0 with only an age. */
    val birthYear: Int? = null,
    /** ISO date, e.g. 1990-05-17. */
    val birthDate: String? = null,
    val sex: com.swoll.app.domain.Sex? = null,
    val heightCm: Double? = null,
    val onboarded: Boolean = false,
    /** Saved by Coach or the MCP server; null uses the built-in routine for that location. */
    val gymWarmup: List<com.swoll.app.domain.WarmupDrill>? = null,
    val homeWarmup: List<com.swoll.app.domain.WarmupDrill>? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
) {
    val age: Int? get() = birthDate?.let { runCatching { java.time.Period.between(java.time.LocalDate.parse(it), java.time.LocalDate.now()).years }.getOrNull() }
        ?: birthYear?.let { java.time.Year.now().value - it }

    companion object { const val PROFILE_ID = "profile" }
}

@Serializable
@Entity(tableName = "location_equipment")
data class LocationEquipmentEntity(
    @PrimaryKey val id: String,
    val location: Location,
    val equipment: Set<Equipment>,
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

@Serializable
@Entity(tableName = "programs")
data class ProgramEntity(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val description: String = "",
    val weeks: Int,
    val isActive: Boolean,
    val source: ProgramSource,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

@Serializable
@Entity(tableName = "program_days", indices = [Index("programId")])
data class ProgramDayEntity(
    @PrimaryKey val id: String = newId(),
    val programId: String,
    val dayIndex: Int,
    val name: String,
    val focus: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

@Serializable
@Entity(tableName = "program_slots", indices = [Index("dayId")])
data class ProgramSlotEntity(
    @PrimaryKey val id: String = newId(),
    val dayId: String,
    val position: Int,
    val pattern: MovementPattern,
    val exerciseId: String,
    val sets: Int,
    val repLow: Int,
    val repHigh: Int,
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

@Serializable
@Entity(tableName = "workout_sessions", indices = [Index("startedAt")])
data class WorkoutSessionEntity(
    @PrimaryKey val id: String = newId(),
    val programDayId: String?,
    val name: String,
    val location: Location,
    val startedAt: Long,
    val endedAt: Long? = null,
    val warmupDone: Boolean = false,
    val readiness: ReadinessScale = ReadinessScale.NORMAL,
    val energy: Int? = null,
    val soreness: Int? = null,
    val notes: String = "",
    val activeKcal: Double? = null,
    val totalKcal: Double? = null,
    val healthConnectRecordId: String? = null,
    /** Set for a logged class (yoga, cycling...); null for a strength workout. */
    val activity: com.swoll.app.domain.ActivityType? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

/** One exercise as planned inside a live or finished session. Swaps change exerciseId here. */
@Serializable
@Entity(tableName = "session_exercises", indices = [Index("sessionId")])
data class SessionExerciseEntity(
    @PrimaryKey val id: String = newId(),
    val sessionId: String,
    val position: Int,
    val slotId: String?,
    val exerciseId: String,
    val targetSets: Int,
    val repLow: Int,
    val repHigh: Int,
    val targetWeightKg: Double?,
    /** Null or empty means no warm-up sets: only Coach adds them. */
    val warmupSets: List<com.swoll.app.domain.WarmupSet>? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

/** History is keyed by exerciseId, so swapping a slot never mixes two lifts' numbers. */
@Serializable
@Entity(
    tableName = "set_logs",
    indices = [Index("sessionId"), Index("exerciseId"), Index("sessionExerciseId")],
)
data class SetLogEntity(
    @PrimaryKey val id: String = newId(),
    val sessionId: String,
    val sessionExerciseId: String,
    val exerciseId: String,
    val setIndex: Int,
    val weightKg: Double,
    val reps: Int,
    val rpe: Int? = null,
    val isWarmup: Boolean = false,
    val completedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

@Serializable
@Entity(tableName = "readiness_checkins", indices = [Index("epochDay")])
data class ReadinessCheckInEntity(
    @PrimaryKey val id: String = newId(),
    val epochDay: Long,
    val energy: Int,
    val soreness: Int,
    val scale: ReadinessScale,
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

/** One row per calendar day; id is the ISO date so every device writes the same key. */
@Serializable
@Entity(tableName = "daily_recovery")
data class DailyRecoveryEntity(
    @PrimaryKey val id: String,
    val epochDay: Long,
    val sleepMinutes: Int? = null,
    val restingHeartRate: Double? = null,
    val hrvRmssdMs: Double? = null,
    val avgHeartRate: Double? = null,
    val steps: Long? = null,
    val weightKg: Double? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

/** Everything Health Connect has for one day (see HealthDays); id is the ISO date, like daily_recovery. */
@Serializable
@Entity(tableName = "health_days")
data class HealthDayEntity(
    @PrimaryKey val id: String,
    val epochDay: Long,
    val data: kotlinx.serialization.json.JsonObject,
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
)

/** Local only: never synced. */
@Entity(tableName = "chat_messages", indices = [Index("conversation")])
data class ChatMessageEntity(
    @PrimaryKey val id: String = newId(),
    val conversation: String,
    val role: String,
    /** Display text shown in the chat UI. */
    val text: String,
    /** Raw API content blocks as JSON, replayed to the model unchanged. */
    val apiContentJson: String,
    val createdAt: Long = System.currentTimeMillis(),
)
