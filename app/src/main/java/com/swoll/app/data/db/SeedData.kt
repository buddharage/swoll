package com.swoll.app.data.db

import com.swoll.app.domain.EquipmentDefaults
import com.swoll.app.domain.Location
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ProgramSpec(
    val name: String,
    val description: String = "",
    val weeks: Int,
    val days: List<DaySpec>,
)

@Serializable
data class DaySpec(val name: String, val focus: String = "", val slots: List<SlotSpec>)

@Serializable
data class SlotSpec(
    val exerciseId: String,
    val sets: Int,
    val repLow: Int,
    val repHigh: Int,
    val notes: String = "",
)

val seedJson = Json { ignoreUnknownKeys = true }

/** Parses the bundled seed assets. Text is passed in so JVM tests can read the same files. */
object SeedData {
    fun parseExercises(text: String): List<ExerciseEntity> = seedJson.decodeFromString(text)
    fun parseProgram(text: String): ProgramSpec = seedJson.decodeFromString(text)
}

/**
 * Installs the library on every launch (cheap upsert, so library edits ship with app updates)
 * and the profile, location equipment and starter program only when missing.
 */
class Seeder(
    private val db: SwollDatabase,
    private val readAsset: (String) -> String,
    private val programs: suspend (ProgramSpec) -> Unit,
) {
    suspend fun run() {
        db.exercises().upsertAll(SeedData.parseExercises(readAsset("exercises.json")))
        // Seeded rows carry updatedAt = 0 so cloud data restored by sync always replaces them.
        if (db.profile().get() == null) db.profile().upsert(UserProfileEntity(updatedAt = 0))
        if (db.profile().locationEquipment().isEmpty()) {
            db.profile().upsertLocationEquipment(
                Location.entries.map {
                    LocationEquipmentEntity(id = it.name, location = it, equipment = EquipmentDefaults.forLocation(it), updatedAt = 0)
                },
            )
        }
        if (db.programs().active() == null) programs(SeedData.parseProgram(readAsset("starter_program.json")))
    }
}
