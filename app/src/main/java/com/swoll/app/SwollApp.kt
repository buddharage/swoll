package com.swoll.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SwollApp : Application() {
    lateinit var container: AppContainer
        private set

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Completes once the library and starter program are installed; screens await it before reading. */
    lateinit var seeded: Job
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        seeded = appScope.launch {
            container.seed()
            container.sync.syncIfSignedIn()
        }
    }
}
