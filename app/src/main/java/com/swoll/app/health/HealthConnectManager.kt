package com.swoll.app.health

import android.content.Context
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import com.swoll.app.domain.Location
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.reflect.KClass

/** Recovery inputs for one day. A missing or denied metric is null, never zero. */
data class RecoverySnapshot(
    val sleepMinutes: Int? = null,
    val restingHeartRate: Double? = null,
    val hrvRmssdMs: Double? = null,
    val avgHeartRate: Double? = null,
    val steps: Long? = null,
    val weightKg: Double? = null,
) {
    val isEmpty: Boolean
        get() = listOf(sleepMinutes, restingHeartRate, hrvRmssdMs, avgHeartRate, steps, weightKg).all { it == null }
}

data class WorkoutForHealth(
    val sessionId: String,
    val title: String,
    val location: Location,
    val warmupOnly: Boolean,
    val start: Instant,
    val end: Instant,
    val activeKcal: Double,
    val totalKcal: Double,
    val activity: com.swoll.app.domain.ActivityType? = null,
)

data class WeightPoint(val time: Instant, val kg: Double)

class HealthConnectManager(private val clientProvider: () -> HealthConnectClient?) {

    private val client: HealthConnectClient? get() = clientProvider()

    val available: Boolean get() = client != null

    suspend fun grantedPermissions(): Set<String> = client?.permissionController?.getGrantedPermissions() ?: emptySet()

    /** True when at least one recovery read is granted; reads handle the rest being denied. */
    suspend fun connected(): Boolean = grantedPermissions().any { it in READ_PERMISSIONS }

    /** Everything to request. History reads are a feature not every Health Connect version has. */
    suspend fun requestablePermissions(): Set<String> {
        val c = client ?: return emptySet()
        val history = runCatching {
            c.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)
        val unsupported = HealthDays.FEATURES.filterValues {
            runCatching { c.features.getFeatureStatus(it) != HealthConnectFeatures.FEATURE_STATUS_AVAILABLE }.getOrDefault(true)
        }.keys.map { HealthPermission.getReadPermission(it) }.toSet()
        return (if (history) PERMISSIONS else PERMISSIONS - HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY) - unsupported
    }

    /** Every Coach-visible metric per day from [from] to today; empty without Health Connect. */
    suspend fun readDays(from: java.time.LocalDate): HealthDays.Result =
        client?.let { HealthDays.read(it, from) } ?: HealthDays.Result(emptyMap(), emptySet())

    suspend fun readRecovery(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): RecoverySnapshot {
        val c = client ?: return RecoverySnapshot()
        val granted = grantedPermissions()
        fun can(type: KClass<out Record>) = HealthPermission.getReadPermission(type) in granted

        val dayStart = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
        // Sleep that ended since 6pm yesterday counts as last night.
        val sleepWindow = TimeRangeFilter.between(dayStart.minus(Duration.ofHours(6)), now)
        val last24h = TimeRangeFilter.between(now.minus(Duration.ofHours(24)), now)
        val lastWeek = TimeRangeFilter.between(now.minus(Duration.ofDays(7)), now)
        val lastMonth = TimeRangeFilter.between(now.minus(Duration.ofDays(30)), now)

        val sleep = if (can(SleepSessionRecord::class)) {
            c.readRecords(ReadRecordsRequest(SleepSessionRecord::class, sleepWindow)).records
                .filter { !it.endTime.isBefore(dayStart.minus(Duration.ofHours(6))) }
                .sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                .takeIf { it > 0 }?.toInt()
        } else null

        val resting = if (can(RestingHeartRateRecord::class)) {
            c.readRecords(ReadRecordsRequest(RestingHeartRateRecord::class, lastWeek)).records
                .maxByOrNull { it.time }?.beatsPerMinute?.toDouble()
        } else null

        val hrv = if (can(HeartRateVariabilityRmssdRecord::class)) {
            c.readRecords(ReadRecordsRequest(HeartRateVariabilityRmssdRecord::class, lastWeek)).records
                .maxByOrNull { it.time }?.heartRateVariabilityMillis
        } else null

        val avgHr = if (can(HeartRateRecord::class)) {
            aggregateOrNull(c, HeartRateRecord.BPM_AVG, last24h)?.toDouble()
        } else null

        val steps = if (can(StepsRecord::class)) {
            aggregateOrNull(c, StepsRecord.COUNT_TOTAL, TimeRangeFilter.between(dayStart, now))
        } else null

        val weight = if (can(WeightRecord::class)) {
            c.readRecords(ReadRecordsRequest(WeightRecord::class, lastMonth)).records
                .maxByOrNull { it.time }?.weight?.inKilograms
        } else null

        return RecoverySnapshot(sleep, resting, hrv, avgHr, steps, weight)
    }

    /** Aggregation can fail on rate limits; a missing number is better than no recovery card. */
    private suspend fun <T : Any> aggregateOrNull(c: HealthConnectClient, metric: AggregateMetric<T>, range: TimeRangeFilter): T? =
        runCatching { c.aggregate(AggregateRequest(setOf(metric), range))[metric] }.getOrNull()

    /** Newest body fat reading from the last year as (time, percent); null without permission or readings. */
    suspend fun latestBodyFat(days: Long = 365, now: Instant = Instant.now()): Pair<Instant, Double>? {
        val c = client ?: return null
        if (HealthPermission.getReadPermission(BodyFatRecord::class) !in grantedPermissions()) return null
        return c.readRecords(ReadRecordsRequest(BodyFatRecord::class, TimeRangeFilter.between(now.minus(Duration.ofDays(days)), now)))
            .records.maxByOrNull { it.time }?.let { it.time to it.percentage.value }
    }

    suspend fun readWeightHistory(days: Long, now: Instant = Instant.now()): List<WeightPoint> {
        val c = client ?: return emptyList()
        if (HealthPermission.getReadPermission(WeightRecord::class) !in grantedPermissions()) return emptyList()
        return c.readRecords(ReadRecordsRequest(WeightRecord::class, TimeRangeFilter.between(now.minus(Duration.ofDays(days)), now)))
            .records.map { WeightPoint(it.time, it.weight.inKilograms) }.sortedBy { it.time }
    }

    /**
     * Writes the session and both calorie records. clientRecordId is derived from the session id,
     * so retrying after a failure replaces the earlier write instead of duplicating it.
     * Returns the Health Connect id of the exercise session, or null if writing isn't permitted.
     */
    suspend fun writeWorkout(w: WorkoutForHealth): String? {
        val c = client ?: return null
        if (!grantedPermissions().containsAll(WRITE_PERMISSIONS)) return null
        val startOffset = offsetAt(w.start)
        val endOffset = offsetAt(w.end)
        val records = listOf(
            ExerciseSessionRecord(
                startTime = w.start, startZoneOffset = startOffset, endTime = w.end, endZoneOffset = endOffset,
                exerciseType = w.activity?.let(::activityType) ?: exerciseType(w.location, w.warmupOnly), title = w.title,
                metadata = Metadata.manualEntry(device = DEVICE, clientRecordId = "session-${w.sessionId}", clientRecordVersion = 1),
            ),
            ActiveCaloriesBurnedRecord(
                startTime = w.start, startZoneOffset = startOffset, endTime = w.end, endZoneOffset = endOffset,
                energy = Energy.kilocalories(w.activeKcal),
                metadata = Metadata.manualEntry(device = DEVICE, clientRecordId = "active-${w.sessionId}", clientRecordVersion = 1),
            ),
            TotalCaloriesBurnedRecord(
                startTime = w.start, startZoneOffset = startOffset, endTime = w.end, endZoneOffset = endOffset,
                energy = Energy.kilocalories(w.totalKcal),
                metadata = Metadata.manualEntry(device = DEVICE, clientRecordId = "total-${w.sessionId}", clientRecordVersion = 1),
            ),
        )
        return c.insertRecords(records).recordIdsList.firstOrNull()
    }

    /** Removes the three records [writeWorkout] made for this session. Returns false without write permission. */
    suspend fun deleteWorkout(sessionId: String): Boolean {
        val c = client ?: return false
        if (!grantedPermissions().containsAll(WRITE_PERMISSIONS)) return false
        c.deleteRecords(ExerciseSessionRecord::class, emptyList(), listOf("session-$sessionId"))
        c.deleteRecords(ActiveCaloriesBurnedRecord::class, emptyList(), listOf("active-$sessionId"))
        c.deleteRecords(TotalCaloriesBurnedRecord::class, emptyList(), listOf("total-$sessionId"))
        return true
    }

    private fun offsetAt(t: Instant): ZoneOffset = ZoneId.systemDefault().rules.getOffset(t)

    companion object {
        private val DEVICE = Device(type = Device.TYPE_PHONE)

        val READ_TYPES: List<KClass<out Record>> = listOf(
            SleepSessionRecord::class, RestingHeartRateRecord::class, HeartRateVariabilityRmssdRecord::class,
            HeartRateRecord::class, StepsRecord::class, WeightRecord::class, BodyFatRecord::class,
        ).let { (it + HealthDays.READ_TYPES).distinct() }
        val WRITE_TYPES: List<KClass<out Record>> = listOf(
            ExerciseSessionRecord::class, ActiveCaloriesBurnedRecord::class, TotalCaloriesBurnedRecord::class,
        )
        val READ_PERMISSIONS: Set<String> = READ_TYPES.map { HealthPermission.getReadPermission(it) }.toSet()
        val WRITE_PERMISSIONS: Set<String> = WRITE_TYPES.map { HealthPermission.getWritePermission(it) }.toSet()
        val PERMISSIONS: Set<String> = READ_TYPES.map { HealthPermission.getReadPermission(it) }.toSet() +
            WRITE_PERMISSIONS + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

        fun exerciseType(location: Location, warmupOnly: Boolean): Int = when {
            warmupOnly -> ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING
            location == Location.BODYWEIGHT -> ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS
            else -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
        }

        fun activityType(a: com.swoll.app.domain.ActivityType): Int = when (a) {
            com.swoll.app.domain.ActivityType.YOGA -> ExerciseSessionRecord.EXERCISE_TYPE_YOGA
            com.swoll.app.domain.ActivityType.CYCLING -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
            com.swoll.app.domain.ActivityType.PILATES -> ExerciseSessionRecord.EXERCISE_TYPE_PILATES
            com.swoll.app.domain.ActivityType.HIIT -> ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING
            com.swoll.app.domain.ActivityType.RUNNING -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            com.swoll.app.domain.ActivityType.WALKING -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            com.swoll.app.domain.ActivityType.SWIMMING -> ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL
            com.swoll.app.domain.ActivityType.DANCE -> ExerciseSessionRecord.EXERCISE_TYPE_DANCING
            com.swoll.app.domain.ActivityType.BOXING -> ExerciseSessionRecord.EXERCISE_TYPE_BOXING
            com.swoll.app.domain.ActivityType.OTHER -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }

        /**
         * Health Connect's own permission screen for Swoll, where access can be turned off and on again.
         * The request contract can't do this: it returns without showing anything once everything is granted.
         */
        fun managePermissionsIntent(context: Context): android.content.Intent =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                android.content.Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS")
                    .putExtra(android.content.Intent.EXTRA_PACKAGE_NAME, context.packageName)
            } else HealthConnectClient.getHealthConnectManageDataIntent(context)

        fun requestContract(): ActivityResultContract<Set<String>, Set<String>> =
            PermissionController.createRequestPermissionResultContract()

        fun clientOrNull(context: Context): HealthConnectClient? =
            if (HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE) {
                HealthConnectClient.getOrCreate(context)
            } else null
    }
}
