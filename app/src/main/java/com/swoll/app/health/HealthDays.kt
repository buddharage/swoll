package com.swoll.app.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.MindfulnessSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Power
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.TemperatureDelta
import androidx.health.connect.client.units.Velocity
import androidx.health.connect.client.units.Volume
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.reflect.KClass

/**
 * One summary per day of every Health Connect type Coach and the MCP server may see, keyed by snake_case metric
 * name with the unit in the key. Reproductive and sexual-health types are left out on purpose.
 */
@OptIn(androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi::class)
object HealthDays {

    private class Metric(val key: String, val metric: AggregateMetric<*>, val value: (Any) -> Double)
    private class Agg(val type: KClass<out Record>, vararg val metrics: Metric)

    private fun kcal(key: String, m: AggregateMetric<Energy>) = Metric(key, m) { (it as Energy).inKilocalories }
    private fun meters(key: String, m: AggregateMetric<Length>) = Metric(key, m) { (it as Length).inMeters }
    private fun grams(key: String, m: AggregateMetric<Mass>) = Metric(key, m) { (it as Mass).inGrams }
    private fun minutes(key: String, m: AggregateMetric<Duration>) = Metric(key, m) { (it as Duration).toMinutes().toDouble() }
    private fun number(key: String, m: AggregateMetric<out Number>) = Metric(key, m) { (it as Number).toDouble() }

    private val AGGREGATES = listOf(
        Agg(StepsRecord::class, number("steps", StepsRecord.COUNT_TOTAL)),
        Agg(ActiveCaloriesBurnedRecord::class, kcal("active_kcal", ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)),
        Agg(TotalCaloriesBurnedRecord::class, kcal("total_kcal", TotalCaloriesBurnedRecord.ENERGY_TOTAL)),
        Agg(BasalMetabolicRateRecord::class, kcal("basal_kcal", BasalMetabolicRateRecord.BASAL_CALORIES_TOTAL)),
        Agg(DistanceRecord::class, meters("distance_m", DistanceRecord.DISTANCE_TOTAL)),
        Agg(ElevationGainedRecord::class, meters("elevation_gained_m", ElevationGainedRecord.ELEVATION_GAINED_TOTAL)),
        Agg(FloorsClimbedRecord::class, number("floors", FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL)),
        Agg(WheelchairPushesRecord::class, number("wheelchair_pushes", WheelchairPushesRecord.COUNT_TOTAL)),
        Agg(HydrationRecord::class, Metric("water_l", HydrationRecord.VOLUME_TOTAL) { (it as Volume).inLiters }),
        Agg(
            NutritionRecord::class,
            kcal("food_kcal", NutritionRecord.ENERGY_TOTAL),
            grams("protein_g", NutritionRecord.PROTEIN_TOTAL),
            grams("carbs_g", NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL),
            grams("fat_g", NutritionRecord.TOTAL_FAT_TOTAL),
            grams("fiber_g", NutritionRecord.DIETARY_FIBER_TOTAL),
            grams("sugar_g", NutritionRecord.SUGAR_TOTAL),
            Metric("sodium_mg", NutritionRecord.SODIUM_TOTAL) { (it as Mass).inMilligrams },
            Metric("caffeine_mg", NutritionRecord.CAFFEINE_TOTAL) { (it as Mass).inMilligrams },
        ),
        Agg(
            HeartRateRecord::class,
            number("heart_rate_avg", HeartRateRecord.BPM_AVG),
            number("heart_rate_min", HeartRateRecord.BPM_MIN),
            number("heart_rate_max", HeartRateRecord.BPM_MAX),
        ),
        Agg(RestingHeartRateRecord::class, number("resting_hr", RestingHeartRateRecord.BPM_AVG)),
        Agg(WeightRecord::class, Metric("weight_kg", WeightRecord.WEIGHT_AVG) { (it as Mass).inKilograms }),
        Agg(HeightRecord::class, meters("height_m", HeightRecord.HEIGHT_AVG)),
        Agg(
            BloodPressureRecord::class,
            Metric("blood_pressure_systolic", BloodPressureRecord.SYSTOLIC_AVG) { (it as Pressure).inMillimetersOfMercury },
            Metric("blood_pressure_diastolic", BloodPressureRecord.DIASTOLIC_AVG) { (it as Pressure).inMillimetersOfMercury },
        ),
        Agg(PowerRecord::class, Metric("power_avg_w", PowerRecord.POWER_AVG) { (it as Power).inWatts }),
        Agg(SpeedRecord::class, Metric("speed_avg_mps", SpeedRecord.SPEED_AVG) { (it as Velocity).inMetersPerSecond }),
        Agg(StepsCadenceRecord::class, number("steps_cadence_avg", StepsCadenceRecord.RATE_AVG)),
        Agg(CyclingPedalingCadenceRecord::class, number("cycling_cadence_avg_rpm", CyclingPedalingCadenceRecord.RPM_AVG)),
        Agg(ExerciseSessionRecord::class, minutes("exercise_min", ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)),
        Agg(MindfulnessSessionRecord::class, minutes("mindfulness_min", MindfulnessSessionRecord.MINDFULNESS_DURATION_TOTAL)),
        Agg(SkinTemperatureRecord::class, Metric("skin_temp_delta_c", SkinTemperatureRecord.TEMPERATURE_DELTA_AVG) { (it as TemperatureDelta).inCelsius }),
    )

    /** A type with no aggregate: each day gets the average of its readings, or the newest when [latest]. */
    private class Reading<T : Record>(val type: KClass<T>, val key: String, val latest: Boolean, val time: (T) -> Instant, val value: (T) -> Double)

    private val READINGS: List<Reading<*>> = listOf(
        Reading(HeartRateVariabilityRmssdRecord::class, "hrv_ms", false, { it.time }, { it.heartRateVariabilityMillis }),
        Reading(OxygenSaturationRecord::class, "spo2_pct", false, { it.time }, { it.percentage.value }),
        Reading(RespiratoryRateRecord::class, "respiratory_rate", false, { it.time }, { it.rate }),
        Reading(BloodGlucoseRecord::class, "blood_glucose_mmol_l", false, { it.time }, { it.level.inMillimolesPerLiter }),
        Reading(BodyTemperatureRecord::class, "body_temp_c", false, { it.time }, { it.temperature.inCelsius }),
        Reading(BodyFatRecord::class, "body_fat_pct", true, { it.time }, { it.percentage.value }),
        Reading(LeanBodyMassRecord::class, "lean_mass_kg", true, { it.time }, { it.mass.inKilograms }),
        Reading(BoneMassRecord::class, "bone_mass_kg", true, { it.time }, { it.mass.inKilograms }),
        Reading(BodyWaterMassRecord::class, "body_water_kg", true, { it.time }, { it.mass.inKilograms }),
        Reading(Vo2MaxRecord::class, "vo2max_ml_kg_min", true, { it.time }, { it.vo2MillilitersPerMinuteKilogram }),
    )

    /** Types that only exist on newer Health Connect versions; asking for them elsewhere fails. */
    val FEATURES: Map<KClass<out Record>, Int> = mapOf(
        MindfulnessSessionRecord::class to HealthConnectFeatures.FEATURE_MINDFULNESS_SESSION,
        SkinTemperatureRecord::class to HealthConnectFeatures.FEATURE_SKIN_TEMPERATURE,
    )

    val READ_TYPES: List<KClass<out Record>> =
        (AGGREGATES.map { it.type } + READINGS.map { it.type } + SleepSessionRecord::class + ExerciseSessionRecord::class).distinct()

    /** [failedKeys] are metrics whose read threw, so the caller keeps what it stored for them rather than dropping it. */
    class Result(val days: Map<LocalDate, JsonObject>, val failedKeys: Set<String>)

    /** Days from [from] to today. A type that is denied or unsupported is skipped, never zeroed. */
    suspend fun read(c: HealthConnectClient, from: LocalDate, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Result {
        val granted = c.permissionController.getGrantedPermissions()
        val supported = FEATURES.filterValues { runCatching { c.features.getFeatureStatus(it) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE }.getOrDefault(false) }.keys
        fun can(type: KClass<out Record>) = HealthPermission.getReadPermission(type) in granted && (type !in FEATURES || type in supported)

        val days = sortedMapOf<LocalDate, MutableMap<String, Any>>()
        val failed = mutableSetOf<String>()
        fun day(d: LocalDate) = days.getOrPut(d) { linkedMapOf() }
        val start = from.atStartOfDay(zone).toInstant()
        val range = TimeRangeFilter.between(start, now)

        for (agg in AGGREGATES.filter { can(it.type) }) runCatching {
            c.aggregateGroupByPeriod(
                AggregateGroupByPeriodRequest(agg.metrics.map { it.metric }.toSet(),
                    TimeRangeFilter.between(from.atStartOfDay(), now.atZone(zone).toLocalDateTime()), Period.ofDays(1)),
            ).forEach { slice ->
                agg.metrics.forEach { m -> slice.result[m.metric]?.let { day(slice.startTime.toLocalDate())[m.key] = round1(m.value(it)) } }
            }
        }.onFailure { failed += agg.metrics.map { it.key } }

        for (r in READINGS.filter { can(it.type) }) runCatching { summarize(c, r, range, zone).forEach { (d, v) -> day(d)[r.key] = v } }
            .onFailure { failed += r.key }

        // Per session, credited to the morning it ends, like the readiness summary; day slices would split a night at midnight.
        if (can(SleepSessionRecord::class)) runCatching {
            readAll(c, SleepSessionRecord::class, TimeRangeFilter.between(start.minus(Duration.ofHours(12)), now))
                .groupBy { it.endTime.atZone(zone).toLocalDate() }.filterKeys { !it.isBefore(from) }
                .forEach { (d, s) -> day(d)["sleep_min"] = s.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }.toDouble() }
        }.onFailure { failed += "sleep_min" }

        if (can(ExerciseSessionRecord::class)) runCatching {
            readAll(c, ExerciseSessionRecord::class, range).groupBy { it.startTime.atZone(zone).toLocalDate() }.forEach { (d, sessions) ->
                day(d)["exercise_sessions"] = sessions.sortedBy { it.startTime }.map { s ->
                    buildJsonObject {
                        put("type", ExerciseSessionRecord.EXERCISE_TYPE_INT_TO_STRING_MAP[s.exerciseType] ?: "other")
                        s.title?.let { put("title", it) }
                        put("start", s.startTime.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm")))
                        put("minutes", Duration.between(s.startTime, s.endTime).toMinutes())
                        put("app", s.metadata.dataOrigin.packageName)
                    }
                }
            }
        }.onFailure { failed += "exercise_sessions" }

        return Result(days.mapValues { (_, m) -> toJson(m) }, failed)
    }

    /** Fresh values win; a metric that failed to read keeps its stored value instead of vanishing from the day. */
    fun merge(fresh: JsonObject, stored: JsonObject?, failedKeys: Set<String>): JsonObject =
        if (stored == null) fresh else JsonObject(stored.filterKeys { it in failedKeys && it !in fresh } + fresh)

    private suspend fun <T : Record> summarize(c: HealthConnectClient, r: Reading<T>, range: TimeRangeFilter, zone: ZoneId): Map<LocalDate, Double> =
        readAll(c, r.type, range).groupBy { r.time(it).atZone(zone).toLocalDate() }.mapValues { (_, rs) ->
            round1(if (r.latest) r.value(rs.maxBy { r.time(it) }) else rs.map(r.value).average())
        }

    private suspend fun <T : Record> readAll(c: HealthConnectClient, type: KClass<T>, range: TimeRangeFilter): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        do {
            val page = c.readRecords(ReadRecordsRequest(type, range, pageToken = token))
            out += page.records
            token = page.pageToken
        } while (token != null)
        return out
    }

    internal fun round1(v: Double) = Math.round(v * 10) / 10.0

    @Suppress("UNCHECKED_CAST")
    internal fun toJson(m: Map<String, Any>): JsonObject = JsonObject(m.mapValues { (_, v) ->
        when (v) {
            is Double -> JsonPrimitive(v)
            is List<*> -> buildJsonArray { (v as List<JsonObject>).forEach { add(it) } }
            else -> JsonPrimitive(v.toString())
        }
    })
}
