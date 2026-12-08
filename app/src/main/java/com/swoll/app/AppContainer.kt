package com.swoll.app

import android.content.Context
import com.swoll.app.coach.CoachClient
import com.swoll.app.data.db.Seeder
import com.swoll.app.data.db.SwollDatabase
import com.swoll.app.data.repo.ApiKeyStore
import com.swoll.app.data.repo.HealthRepository
import com.swoll.app.data.repo.ProfileRepository
import com.swoll.app.data.repo.ProgramRepository
import com.swoll.app.data.repo.WorkoutRepository
import com.swoll.app.domain.ProgramSource
import com.swoll.app.health.HealthConnectManager

/** Manual dependency graph; one instance lives on [SwollApp]. */
class AppContainer(val context: Context) {
    val db: SwollDatabase by lazy { SwollDatabase.build(context) }
    val programs: ProgramRepository by lazy { ProgramRepository(db) }
    val profile: ProfileRepository by lazy { ProfileRepository(db) }
    val healthManager: HealthConnectManager by lazy { HealthConnectManager { HealthConnectManager.clientOrNull(context) } }
    val health: HealthRepository by lazy { HealthRepository(db, healthManager) }
    val workouts: WorkoutRepository by lazy { WorkoutRepository(db, programs, profile, health) }
    val apiKeys: ApiKeyStore by lazy { ApiKeyStore(context) }
    val coachClient: CoachClient by lazy { CoachClient { apiKeys.get() } }

    val coach: com.swoll.app.coach.CoachRepository by lazy { com.swoll.app.coach.CoachRepository(this) }

    val coachExtras: com.swoll.app.coach.CoachExtras by lazy { com.swoll.app.coach.CoachExtras(this) }
    val settings: com.swoll.app.data.repo.SettingsRepository by lazy { com.swoll.app.data.repo.SettingsRepository(context) }
    val sync: com.swoll.app.sync.SyncService by lazy { com.swoll.app.sync.SyncService(settings, db.sync()) }
    val updater: com.swoll.app.update.AppUpdater by lazy { com.swoll.app.update.AppUpdater(context) }

    /** Result of the workout just finished, shown once by the summary screen. */
    @Volatile var lastFinish: com.swoll.app.data.repo.FinishResult? = null

    private val seeded = kotlinx.coroutines.CompletableDeferred<Unit>()

    /** Suspends until the library and starter rows are installed; every screen's first read waits on it. */
    suspend fun ready() = seeded.await()

    suspend fun seed() {
        try {
            Seeder(db, ::readAsset) { programs.save(it, ProgramSource.STARTER, stamp = 0L) }.run()
        } finally {
            seeded.complete(Unit)
        }
    }

    fun readAsset(name: String): String = context.assets.open(name).bufferedReader().use { it.readText() }
}
