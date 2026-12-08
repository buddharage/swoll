package com.swoll.app.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Consecutive Monday-start weeks with at least one workout. The current week counts once it has one. */
object Streak {
    fun weeks(workoutDates: List<LocalDate>, today: LocalDate): Int {
        val weeks = workoutDates.map { it.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }.toSet()
        var week = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        if (week !in weeks) week = week.minusWeeks(1)
        var count = 0
        while (week in weeks) { count++; week = week.minusWeeks(1) }
        return count
    }
}
