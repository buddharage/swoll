package com.swoll.app.data.repo

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("settings")

data class SyncConfig(val url: String, val anonKey: String)

/** Device-local settings that never sync. */
class SettingsRepository(private val context: Context) {
    private val url = stringPreferencesKey("supabase_url")
    private val anon = stringPreferencesKey("supabase_anon_key")
    private val pushed = longPreferencesKey("sync_last_push")
    private val pulled = longPreferencesKey("sync_last_pull")
    private val syncedAt = longPreferencesKey("sync_last_success")

    val syncConfig: Flow<SyncConfig?> = context.store.data.map { p ->
        val u = p[url]; val k = p[anon]
        if (u.isNullOrBlank() || k.isNullOrBlank()) null else SyncConfig(u, k)
    }
    val lastSync: Flow<Long?> = context.store.data.map { it[syncedAt] }

    suspend fun config(): SyncConfig? = syncConfig.first()
    suspend fun setConfig(u: String, k: String) = context.store.edit { it[url] = u.trim().trimEnd('/'); it[anon] = k.trim() }

    suspend fun lastPush(): Long = context.store.data.first()[pushed] ?: 0L
    suspend fun lastPull(): Long = context.store.data.first()[pulled] ?: 0L
    suspend fun markSynced(push: Long, pull: Long) = context.store.edit {
        it[pushed] = push; it[pulled] = pull; it[syncedAt] = System.currentTimeMillis()
    }
    suspend fun resetSyncMarks() = context.store.edit { it.remove(pushed); it.remove(pulled) }
}
