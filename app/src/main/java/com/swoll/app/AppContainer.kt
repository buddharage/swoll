package com.swoll.app

import android.content.Context
import com.swoll.app.data.db.Seeder
import com.swoll.app.data.db.SwollDatabase
import com.swoll.app.data.repo.ProgramRepository
import com.swoll.app.domain.ProgramSource

/** Manual dependency graph; one instance lives on [SwollApp]. */
class AppContainer(private val context: Context) {
    val db: SwollDatabase by lazy { SwollDatabase.build(context) }
    val programs: ProgramRepository by lazy { ProgramRepository(db) }

    suspend fun seed() {
        Seeder(db, ::readAsset) { programs.save(it, ProgramSource.STARTER) }.run()
    }

    private fun readAsset(name: String): String = context.assets.open(name).bufferedReader().use { it.readText() }
}
