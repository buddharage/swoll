package com.swoll.app.health

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.testing.FakeHealthConnectClient
import androidx.health.connect.client.testing.FakePermissionController
import androidx.health.connect.client.time.TimeRangeFilter
import com.swoll.app.domain.Location
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class HealthConnectManagerTest {
    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2026-12-08T09:00:00Z")

    private fun manager(grant: Set<String>): Pair<HealthConnectManager, FakeHealthConnectClient> {
        val controller = FakePermissionController(false).apply { grantPermissions(grant) }
        val client = FakeHealthConnectClient(permissionController = controller)
        return HealthConnectManager { client } to client
    }

    @Test fun readRecoveryReturnsNullsWhenNoData() = runTest {
        val (m, _) = manager(HealthConnectManager.PERMISSIONS)
        val r = m.readRecovery(now, zone)
        assertTrue(r.isEmpty)
    }

    @Test fun readRecoveryReturnsNullsWhenPermissionDenied() = runTest {
        val (m, client) = manager(emptySet())
        client.insertRecords(listOf(sleep(Instant.parse("2026-12-07T23:00:00Z"), Duration.ofHours(7))))
        assertNull(m.readRecovery(now, zone).sleepMinutes)
    }

    @Test fun readRecoverySummarizesSleepAndHrv() = runTest {
        val reads = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
        )
        val (m, client) = manager(reads)
        client.insertRecords(
            listOf(
                sleep(Instant.parse("2026-12-07T23:00:00Z"), Duration.ofMinutes(400)),
                HeartRateVariabilityRmssdRecord(Instant.parse("2026-12-08T06:00:00Z"), ZoneOffset.UTC, 48.0, Metadata.manualEntry()),
            ),
        )
        val r = m.readRecovery(now, zone)
        assertEquals(400, r.sleepMinutes)
        assertEquals(48.0, r.hrvRmssdMs!!, 0.0)
        assertNull(r.restingHeartRate)
    }

    @Test fun writeWorkoutInsertsSessionAndBothCalorieRecords() = runTest {
        val (m, client) = manager(HealthConnectManager.PERMISSIONS)
        val id = m.writeWorkout(workout())
        assertTrue(id != null)
        val range = TimeRangeFilter.between(now.minus(Duration.ofHours(2)), now.plus(Duration.ofHours(2)))
        assertEquals(1, client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, range)).records.size)
        assertEquals(1, client.readRecords(ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, range)).records.size)
        assertEquals(1, client.readRecords(ReadRecordsRequest(TotalCaloriesBurnedRecord::class, range)).records.size)
    }

    @Test fun writeWorkoutIsIdempotent() = runTest {
        val (m, client) = manager(HealthConnectManager.PERMISSIONS)
        m.writeWorkout(workout())
        m.writeWorkout(workout())
        val range = TimeRangeFilter.between(now.minus(Duration.ofHours(2)), now.plus(Duration.ofHours(2)))
        assertEquals(1, client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, range)).records.size)
    }

    @Test fun writeWorkoutSkippedWithoutPermission() = runTest {
        val (m, _) = manager(emptySet())
        assertNull(m.writeWorkout(workout()))
    }

    @Test fun warmupOnlySessionMapsToStretching() {
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING, HealthConnectManager.exerciseType(Location.GYM, warmupOnly = true))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS, HealthConnectManager.exerciseType(Location.BODYWEIGHT, warmupOnly = false))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, HealthConnectManager.exerciseType(Location.HOME, warmupOnly = false))
    }

    private fun sleep(start: Instant, length: Duration) =
        SleepSessionRecord(start, ZoneOffset.UTC, start.plus(length), ZoneOffset.UTC, Metadata.manualEntry())

    @Test fun deleteWorkoutRemovesSessionAndBothCalorieRecords() = runTest {
        val (m, client) = manager(HealthConnectManager.PERMISSIONS)
        m.writeWorkout(workout())
        assertTrue(m.deleteWorkout("abc"))
        val range = TimeRangeFilter.between(now.minus(Duration.ofHours(2)), now.plus(Duration.ofHours(2)))
        assertEquals(0, client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, range)).records.size)
        assertEquals(0, client.readRecords(ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, range)).records.size)
        assertEquals(0, client.readRecords(ReadRecordsRequest(TotalCaloriesBurnedRecord::class, range)).records.size)
    }

    @Test fun classIsWrittenWithItsExerciseType() = runTest {
        val (m, client) = manager(HealthConnectManager.PERMISSIONS)
        m.writeWorkout(workout().copy(activity = com.swoll.app.domain.ActivityType.YOGA))
        val range = TimeRangeFilter.between(now.minus(Duration.ofHours(2)), now.plus(Duration.ofHours(2)))
        val session = client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, range)).records.single()
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_YOGA, session.exerciseType)
    }

    @Test fun deleteWorkoutSkippedWithoutPermission() = runTest {
        val (m, _) = manager(emptySet())
        assertEquals(false, m.deleteWorkout("abc"))
    }

    private fun workout() = WorkoutForHealth(
        "abc", "Swoll: Day A", Location.GYM, false, now.minus(Duration.ofMinutes(50)), now, 200.0, 260.0,
    )
}
