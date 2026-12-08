package com.swoll.app.data.repo

import androidx.room.withTransaction
import com.swoll.app.data.db.ProgramDayEntity
import com.swoll.app.data.db.ProgramEntity
import com.swoll.app.data.db.ProgramSlotEntity
import com.swoll.app.data.db.ProgramSpec
import com.swoll.app.data.db.SwollDatabase
import com.swoll.app.domain.ProgramSource
import kotlinx.coroutines.flow.Flow

data class ProgramDay(val day: ProgramDayEntity, val slots: List<ProgramSlotEntity>)
data class FullProgram(val program: ProgramEntity, val days: List<ProgramDay>)

class ProgramRepository(private val db: SwollDatabase) {

    fun observeActive(): Flow<ProgramEntity?> = db.programs().observeActive()

    suspend fun active(): FullProgram? {
        val program = db.programs().active() ?: return null
        return FullProgram(program, db.programs().days(program.id).map { ProgramDay(it, db.programs().slots(it.id)) })
    }

    /** Replaces the active program. Unknown exercise ids are rejected before anything is written. */
    /**
     * @param stamp updatedAt for the new rows. Seeded rows use 0 so that after a reinstall the user's
     * synced program always wins over the starter one.
     */
    suspend fun save(spec: ProgramSpec, source: ProgramSource, stamp: Long? = null): ProgramEntity {
        require(spec.days.isNotEmpty()) { "A program needs at least one day" }
        val ids = spec.days.flatMap { d -> d.slots.map { it.exerciseId } }.distinct()
        val exercises = db.exercises().byIds(ids).associateBy { it.id }
        val unknown = ids.filterNot { it in exercises }
        require(unknown.isEmpty()) { "Unknown exercise ids: ${unknown.joinToString()}" }

        val now = stamp ?: System.currentTimeMillis()
        val program = ProgramEntity(
            name = spec.name, description = spec.description, weeks = spec.weeks,
            isActive = true, source = source, createdAt = System.currentTimeMillis(), updatedAt = now,
        )
        db.withTransaction {
            db.programs().deactivateAll(now)
            db.programs().upsertProgram(program)
            spec.days.forEachIndexed { index, d ->
                val day = ProgramDayEntity(programId = program.id, dayIndex = index, name = d.name, focus = d.focus, updatedAt = now)
                db.programs().upsertDays(listOf(day))
                db.programs().upsertSlots(
                    d.slots.mapIndexed { pos, s ->
                        ProgramSlotEntity(
                            dayId = day.id, position = pos, pattern = exercises.getValue(s.exerciseId).pattern,
                            exerciseId = s.exerciseId, sets = s.sets, repLow = s.repLow, repHigh = s.repHigh,
                            notes = s.notes, updatedAt = now,
                        )
                    },
                )
            }
        }
        return program
    }

    suspend fun editSlot(slotId: String, exerciseId: String?, sets: Int?, repLow: Int?, repHigh: Int?): ProgramSlotEntity {
        val slot = requireNotNull(db.programs().slot(slotId)) { "No program slot $slotId" }
        val pattern = if (exerciseId != null) {
            requireNotNull(db.exercises().byId(exerciseId)) { "Unknown exercise id $exerciseId" }.pattern
        } else {
            slot.pattern
        }
        val updated = slot.copy(
            exerciseId = exerciseId ?: slot.exerciseId,
            pattern = pattern,
            sets = sets ?: slot.sets,
            repLow = repLow ?: slot.repLow,
            repHigh = repHigh ?: slot.repHigh,
            updatedAt = System.currentTimeMillis(),
        )
        require(updated.repLow in 1..updated.repHigh) { "Rep range must be 1..high" }
        require(updated.sets in 1..10) { "Sets must be between 1 and 10" }
        db.programs().upsertSlots(listOf(updated))
        return updated
    }

    /** The next day in rotation: the one after the last finished program session's day. */
    suspend fun nextDay(): ProgramDay? {
        val full = active() ?: return null
        if (full.days.isEmpty()) return null
        val lastDayId = db.sessions().lastFinishedProgramSession()?.programDayId
        val lastIndex = full.days.indexOfFirst { it.day.id == lastDayId }
        return full.days[(lastIndex + 1).mod(full.days.size)]
    }
}
