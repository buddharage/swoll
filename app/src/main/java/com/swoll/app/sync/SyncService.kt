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

    /**
     * Checks the URL and key against the project's auth settings endpoint, which answers any valid key
     * without signing in. Returns null when they work, otherwise what's wrong.
     */
    suspend fun testConnection(url: String, key: String): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val base = url.trim().trimEnd('/')
        if (!base.startsWith("https://")) return@withContext "The project URL should start with https://, like https://abcd.supabase.co"
        runCatching {
            val conn = (java.net.URL("$base/auth/v1/settings").openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = 10_000
                setRequestProperty("apikey", key.trim())
            }
            when (val code = conn.responseCode) {
                in 200..299 -> null
                401, 403 -> "Supabase rejected the key. Copy the publishable (or anon) key again from Settings > API Keys."
                404 -> "No Supabase project at that URL. Check the project ref in the URL."
                else -> "Supabase answered HTTP $code."
            }
        }.getOrElse { "Couldn't reach $base: ${it.message}" }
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
