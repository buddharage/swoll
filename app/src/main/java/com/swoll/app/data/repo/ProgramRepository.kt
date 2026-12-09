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

    suspend fun editSlot(slotId: String, exerciseId: String?, sets: Int?, repLow: Int?, repHigh: Int?, notes: String? = null): ProgramSlotEntity {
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
            notes = notes ?: slot.notes,
            updatedAt = System.currentTimeMillis(),
        )
        require(updated.repLow in 1..updated.repHigh) { "Rep range must be 1..high" }
        require(updated.sets in 1..10) { "Sets must be between 1 and 10" }
        db.programs().upsertSlots(listOf(updated))
        return updated
    }

    /** Renames or re-describes the active program, or changes its length. Null keeps the current value. */
    suspend fun editProgram(name: String?, description: String?, weeks: Int?): ProgramEntity {
        val p = requireNotNull(db.programs().active()) { "No active program" }
        val next = p.copy(
            name = name?.takeIf { it.isNotBlank() } ?: p.name, description = description ?: p.description,
            weeks = weeks ?: p.weeks, updatedAt = System.currentTimeMillis(),
        )
        require(next.weeks in 1..52) { "weeks must be 1 to 52" }
        db.programs().upsertProgram(next)
        return next
    }

    suspend fun editDay(dayId: String, name: String?, focus: String?): ProgramDayEntity {
        val d = requireNotNull(db.programs().day(dayId)?.takeIf { it.deletedAt == null }) { "No program day $dayId" }
        val next = d.copy(name = name?.takeIf { it.isNotBlank() } ?: d.name, focus = focus ?: d.focus, updatedAt = System.currentTimeMillis())
        db.programs().upsertDays(listOf(next))
        return next
    }

    /** Inserts a slot at [position] (0-based; null appends) and renumbers the day. */
    suspend fun addSlot(dayId: String, exerciseId: String, sets: Int, repLow: Int, repHigh: Int, notes: String, position: Int?): ProgramSlotEntity {
        requireNotNull(db.programs().day(dayId)?.takeIf { it.deletedAt == null }) { "No program day $dayId" }
        val ex = requireNotNull(db.exercises().byId(exerciseId)) { "Unknown exercise id $exerciseId" }
        require(sets in 1..10) { "Sets must be between 1 and 10" }
        require(repLow in 1..repHigh) { "Rep range must be 1..high" }
        val existing = db.programs().slots(dayId)
        require(existing.size < 12) { "A day holds at most 12 exercises" }
        val now = System.currentTimeMillis()
        val slot = ProgramSlotEntity(
            dayId = dayId, position = 0, pattern = ex.pattern, exerciseId = exerciseId,
            sets = sets, repLow = repLow, repHigh = repHigh, notes = notes, updatedAt = now,
        )
        val ordered = existing.toMutableList().apply { add((position ?: size).coerceIn(0, size), slot) }
        db.programs().upsertSlots(renumber(ordered, now))
        return ordered.indexOf(slot).let { i -> slot.copy(position = i) }
    }

    /** Removes a slot and closes the gap. A day keeps at least one exercise. */
    suspend fun removeSlot(slotId: String): ProgramSlotEntity {
        val slot = requireNotNull(db.programs().slot(slotId)?.takeIf { it.deletedAt == null }) { "No program slot $slotId" }
        val rest = db.programs().slots(slot.dayId).filter { it.id != slotId }
        require(rest.isNotEmpty()) { "That's the day's only exercise; swap it with edit_program_slot instead" }
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.programs().upsertSlots(listOf(slot.copy(deletedAt = now, updatedAt = now)))
            db.programs().upsertSlots(renumber(rest, now))
        }
        return slot
    }

    private fun renumber(slots: List<ProgramSlotEntity>, now: Long) =
        slots.mapIndexed { i, s -> s.copy(position = i, updatedAt = now) }

    /** The next day in rotation: the one after the last finished program session's day. */
    suspend fun nextDay(): ProgramDay? {
        val full = active() ?: return null
        if (full.days.isEmpty()) return null
        val lastDayId = db.sessions().lastFinishedProgramSession()?.programDayId
        val lastIndex = full.days.indexOfFirst { it.day.id == lastDayId }
        return full.days[(lastIndex + 1).mod(full.days.size)]
    }
}
