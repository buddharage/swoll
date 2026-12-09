package com.swoll.app.data.repo

import com.swoll.app.data.db.DailyRecoveryEntity
import com.swoll.app.data.db.HealthDayEntity
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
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

    /**
     * Newest Health Connect weigh-in from the last year, the same one Settings and Progress show.
     * Day summaries only hold weigh-ins from the 30 days before each refresh, so they're the fallback for when Health Connect can't be read.
     */
    suspend fun latestWeightKg(): Double? =
        runCatching { manager.readWeightHistory(365).lastOrNull()?.kg }.getOrNull()
            ?: db.recovery().since(LocalDate.now().toEpochDay() - 90).lastOrNull { it.weightKg != null }?.weightKg

    /** Newest body fat percent, read the same way as [latestWeightKg]. */
    suspend fun latestBodyFatPct(): Double? =
        runCatching { manager.latestBodyFat()?.second }.getOrNull()
            ?: healthDays(90).lastOrNull { "body_fat_pct" in it.data }?.data?.get("body_fat_pct")?.jsonPrimitive?.doubleOrNull

    /**
     * Rereads the last week (a month the first time) so late-syncing watches and scales still land, and writes only
     * days that changed, so each app resume doesn't push a week of identical rows.
     */
    suspend fun refreshDays() {
        val today = LocalDate.now()
        val stored = db.recovery().healthDaysSince(today.toEpochDay() - 30).associateBy { it.id }
        val from = today.minusDays(if (stored.isEmpty()) 30 else 7)
        val read = manager.readDays(from)
        val changed = read.days.mapNotNull { (d, fresh) ->
            val old = stored[d.toString()]?.data
            val data = com.swoll.app.health.HealthDays.merge(fresh, old, read.failedKeys)
            if (old == data) null else HealthDayEntity(d.toString(), d.toEpochDay(), data)
        }
        if (changed.isNotEmpty()) db.recovery().upsertDays(changed)
    }

    suspend fun healthDays(days: Long): List<HealthDayEntity> = db.recovery().healthDaysSince(LocalDate.now().toEpochDay() - days)

    /** Health Connect is the source of truth for weight; the profile value is only a fallback when it has none. */
    suspend fun currentWeightKg(profileKg: Double?): Double? = latestWeightKg() ?: profileKg

    suspend fun recent(days: Long): List<DailyRecoveryEntity> = db.recovery().since(LocalDate.now().toEpochDay() - days)
}

fun DailyRecoveryEntity.toSnapshot() = RecoverySnapshot(sleepMinutes, restingHeartRate, hrvRmssdMs, avgHeartRate, steps, weightKg)
