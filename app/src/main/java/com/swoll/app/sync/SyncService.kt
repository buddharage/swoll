package com.swoll.app.sync

import com.swoll.app.data.db.SyncDao
import com.swoll.app.data.repo.SettingsRepository
import com.swoll.app.data.repo.SyncConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Builds the Supabase client from saved settings and runs one sync at a time. */
class SyncService(private val settings: SettingsRepository, private val dao: SyncDao) {
    private val mutex = Mutex()
    private var module: Pair<SyncConfig, SupabaseModule>? = null

    suspend fun supabase(): SupabaseModule? {
        val cfg = settings.config() ?: return null
        module?.let { (c, m) -> if (c == cfg) return m }
        return SupabaseModule(cfg).also { module = cfg to it }
    }

    suspend fun syncNow(): SyncResult = mutex.withLock {
        val sb = requireNotNull(supabase()) { "Add your Supabase URL and anon key first" }
        val (result, push, pull) = SyncRepository(dao, sb).sync(settings.lastPush(), settings.lastPull())
        settings.markSynced(push, pull)
        result
    }

    /** Best-effort background sync; silent when not configured or signed out. */
    suspend fun syncIfSignedIn() {
        runCatching { if (supabase()?.currentEmail() != null) syncNow() }
    }
}
