package com.swoll.app.data.repo

import com.swoll.app.data.db.DailyRecoveryEntity
import com.swoll.app.data.db.SwollDatabase
import com.swoll.app.health.HealthConnectManager
import com.swoll.app.health.RecoverySnapshot
import java.time.LocalDate

data class Baseline(val restingHr: Double?, val hrv: Double?)

class HealthRepository(private val db: SwollDatabase, val manager: HealthConnectManager) {

    /** Reads today's metrics from Health Connect and stores the daily summary row. */
    suspend fun refreshToday(): RecoverySnapshot {
        val snapshot = runCatching { manager.readRecovery() }.getOrElse { RecoverySnapshot() }
        if (!snapshot.isEmpty) {
            val today = LocalDate.now()
            db.recovery().upsert(
                DailyRecoveryEntity(
                    id = today.toString(), epochDay = today.toEpochDay(),
                    sleepMinutes = snapshot.sleepMinutes, restingHeartRate = snapshot.restingHeartRate,
                    hrvRmssdMs = snapshot.hrvRmssdMs, avgHeartRate = snapshot.avgHeartRate,
                    steps = snapshot.steps, weightKg = snapshot.weightKg,
                ),
            )
        }
        return snapshot
    }

    suspend fun today(): RecoverySnapshot =
        db.recovery().forDay(LocalDate.now().toEpochDay())?.toSnapshot() ?: RecoverySnapshot()

    /** 14-day averages excluding today, used to judge whether today's numbers are unusual. */
    suspend fun baseline(): Baseline {
        val today = LocalDate.now().toEpochDay()
        val rows = db.recovery().since(today - 14).filter { it.epochDay < today }
        return Baseline(
            rows.mapNotNull { it.restingHeartRate }.takeIf { it.isNotEmpty() }?.average(),
            rows.mapNotNull { it.hrvRmssdMs }.takeIf { it.isNotEmpty() }?.average(),
        )
    }

    /** Latest body weight from Health Connect summaries, without touching the synced profile. */
    suspend fun latestWeightKg(): Double? = db.recovery().since(LocalDate.now().toEpochDay() - 90).lastOrNull { it.weightKg != null }?.weightKg

    /** Health Connect is the source of truth for weight; the profile value is only a fallback when it has none. */
    suspend fun currentWeightKg(profileKg: Double?): Double? = latestWeightKg() ?: profileKg

    suspend fun recent(days: Long): List<DailyRecoveryEntity> = db.recovery().since(LocalDate.now().toEpochDay() - days)
}

fun DailyRecoveryEntity.toSnapshot() = RecoverySnapshot(sleepMinutes, restingHeartRate, hrvRmssdMs, avgHeartRate, steps, weightKg)
